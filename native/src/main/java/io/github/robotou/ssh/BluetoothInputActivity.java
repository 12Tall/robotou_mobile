package io.github.robotou.ssh;

import android.Manifest;
import android.app.Activity;
import android.bluetooth.*;
import android.content.*;
import android.content.pm.ActivityInfo;
import android.graphics.Insets;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import static android.bluetooth.BluetoothHidDevice.*;
import static android.bluetooth.BluetoothProfile.*;
import static android.content.pm.PackageManager.PERMISSION_GRANTED;
import static android.view.ViewGroup.LayoutParams.*;
import static io.github.robotou.ssh.NativeActivity.*;

/** Foreground input deck. A session uses either Bluetooth HID or a paired LAN helper. */
public final class BluetoothInputActivity extends Activity {
    private static final int PERMISSIONS=1, ENABLE=2, PAIR=3, ADVERTISE=4;
    private final Handler main=new Handler(Looper.getMainLooper());
    private NetworkInput network;
    private BluetoothAdapter adapter;
    private Link link;
    private TextView status;
    private Button action;
    private InputDeck deck;
    private GamepadView game;
    private Button letters,symbols,controller,stop;
    private static final String KEY_VIBRATION="btKeyVibration";
    private boolean active,started,keyVibration;
    private BluetoothClipboard clipboard;
    private BluetoothDevice selected;
    private void resetInput(){
        clipboard.cancelTyping();
        deck.reset();game.reset();
    }
    private void mode(int index){
        resetInput();
        deck.setVisibility(index==2?View.GONE:View.VISIBLE);
        game.setVisibility(index==2?View.VISIBLE:View.GONE);
        deck.symbols(index==1);
        letters.setTextColor(index==0?GREEN:MUTE);
        symbols.setTextColor(index==1?GREEN:MUTE);
        controller.setTextColor(index==2?GREEN:MUTE);
    }
    private long visibleUntil;
    private final Runnable tick=this::refresh;
    private final BroadcastReceiver radio=new BroadcastReceiver(){
        @Override public void onReceive(Context context,Intent intent){
            if(BluetoothAdapter.ACTION_STATE_CHANGED.equals(intent.getAction()))startLink();
        }
    };

    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        if(getResources().getConfiguration().smallestScreenWidthDp<600)
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        boolean lan=getIntent().getBooleanExtra("network",false);
        if(!lan){
            BluetoothManager manager=getSystemService(BluetoothManager.class);
            adapter=manager==null?null:manager.getAdapter();
        }
        LinearLayout body=new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setBackgroundColor(BG);
        if(Build.VERSION.SDK_INT>=30){
            getWindow().setDecorFitsSystemWindows(false);
            body.setOnApplyWindowInsetsListener((v,insets)->{
                Insets b=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
                v.setPadding(b.left,b.top,b.right,b.bottom);
                return WindowInsets.CONSUMED;
            });
        }
        LinearLayout bar=new HandedRow(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        Button back=control("‹",this::finish);
        back.setTextSize(28);back.setContentDescription(getString(R.string.hosts));
        bar.addView(back,dp(44),MATCH_PARENT);
        status=new TextView(this);
        status.setMinWidth(0);status.setMaxLines(2);status.setTextSize(13);
        status.setEllipsize(android.text.TextUtils.TruncateAt.END);
        bar.addView(status,new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));
        action=control("",this::manage);
        bar.addView(action);
        stop=control("■",()->{started=false;closeLink();refresh();});
        stop.setContentDescription(getString(R.string.bt_stop));
        bar.addView(stop,dp(38),MATCH_PARENT);
        letters=control("ABC",()->mode(0));letters.setContentDescription(getString(R.string.bt_keys));
        symbols=control("#+=",()->mode(1));symbols.setContentDescription(getString(R.string.bt_symbols));
        controller=control(getString(R.string.bt_game),()->mode(2));
        bar.addView(letters);bar.addView(symbols);bar.addView(controller);
        Button clip=control(getString(R.string.bt_clip),()->{resetInput();clipboard.menu(selected);});
        bar.addView(clip);
        Button help=control("?",this::showHelp);
        help.setContentDescription(getString(R.string.help));
        bar.addView(help,dp(42),MATCH_PARENT);
        body.addView(bar,MATCH_PARENT,dp(46));
        keyVibration=getSharedPreferences("library",MODE_PRIVATE).getBoolean(KEY_VIBRATION,false);
        Runnable feedback=()->keyFeedback(body);
        deck=new InputDeck(this,this::send,feedback);
        body.addView(deck,new LinearLayout.LayoutParams(MATCH_PARENT,0,1));
        game=new GamepadView(this,this::send,feedback);
        body.addView(game,new LinearLayout.LayoutParams(MATCH_PARENT,0,1));
        clipboard=new BluetoothClipboard(this,adapter,()->selected,this::send,
                ()->link==null||selected==null?0:link.hosts.leds(selected));
        if(lan){
            controller.setVisibility(View.GONE);clip.setVisibility(View.GONE);
            network=new NetworkInput(this,status,action,stop,deck,body,bar);
            if(Build.VERSION.SDK_INT>=33)getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,this::onBackPressed);
        }
        mode(!lan&&getIntent().getBooleanExtra("game",false)?2:0);
        setContentView(body);
    }
    @Override public void onBackPressed(){
        if(network==null||!network.collapse())super.onBackPressed();
    }
    void keyFeedback(View source){
        if(keyVibration)source.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
    }
    private void showHelp(){
        HandedDialog dialog=new HandedDialog(this);
        Context context=dialog.getContext();
        ScrollView scroll=new ScrollView(context);
        LinearLayout body=new LinearLayout(context);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(20),0,dp(20),dp(8));
        scroll.addView(body);
        CheckBox vibration=new CheckBox(context);
        vibration.setText(R.string.bt_key_vibration);
        vibration.setMinHeight(dp(48));
        vibration.setChecked(keyVibration);
        vibration.setOnCheckedChangeListener((button,checked)->{
            keyVibration=checked;
            getSharedPreferences("library",MODE_PRIVATE).edit().putBoolean(KEY_VIBRATION,checked).apply();
            keyFeedback(button);
        });
        body.addView(vibration,MATCH_PARENT,WRAP_CONTENT);
        TextView instructions=new TextView(context);
        instructions.setTextSize(16);
        instructions.setText(network!=null?R.string.net_help:R.string.bt_help);
        body.addView(instructions);
        dialog.setTitle(network!=null?R.string.net_title:R.string.bt_title).setView(scroll)
                .setNegativeButton(R.string.screen_awake,(d,i)->awake.show())
                .setNeutralButton(HandedRow.label(this),(d,i)->{resetInput();HandedRow.toggle(this);})
                .setPositiveButton(android.R.string.ok,null).show();
    }
    int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private Button control(String title,Runnable press){
        Button b=new Button(this,null,android.R.attr.borderlessButtonStyle);
        b.setText(title);b.setAllCaps(false);b.setTextColor(GOLD);b.setTextSize(13);b.setSingleLine();
        b.setMinWidth(0);b.setMinimumWidth(0);b.setPadding(dp(6),0,dp(6),0);
        b.setOnClickListener(v->press.run());
        return b;
    }
    private boolean granted(){
        return Build.VERSION.SDK_INT<31 || checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)==PERMISSION_GRANTED;
    }
    private boolean enabled(){
        try{return adapter!=null&&granted()&&adapter.isEnabled();}
        catch(SecurityException denied){return false;}
    }
    private final ScreenAwake awake=new ScreenAwake(this);
    @Override protected void onResume(){
        super.onResume();
        awake.resume();
    }
    @Override public void onUserInteraction(){
        super.onUserInteraction();
        awake.interaction();
    }
    @Override public void onWindowFocusChanged(boolean focused){
        super.onWindowFocusChanged(focused);
        if(focused)awake.interaction();
    }
    @Override protected void onStart(){
        super.onStart();
        active=true;
        if(network!=null){network.choose();return;}
        IntentFilter filter=new IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED);
        if(Build.VERSION.SDK_INT>=33)registerReceiver(radio,filter,RECEIVER_EXPORTED);
        else registerReceiver(radio,filter);
        startLink();
    }
    @Override protected void onPause(){
        awake.pause();
        resetInput();
        super.onPause();
    }
    @Override protected void onStop(){
        active=false;started=false;
        if(network!=null)network.close();else unregisterReceiver(radio);
        closeLink();
        main.removeCallbacksAndMessages(null);
        super.onStop();
    }
    private void startLink(){
        if(!active)return;
        if(!started||!enabled())closeLink();
        else if(link==null){
            link=new Link();
            link.start();
        }
        refresh();
    }
    private void closeLink(){
        if(link!=null){
            releaseTarget();
            link.close();
            link=null;
        }
    }
    private void releaseTarget(){
        clipboard.close();
        deck.online(false);game.online(false);
        selected=null;
        if(link!=null)for(int i=1;i<link.reports.length;i++)link.reports[i]=new byte[link.reports[i].length];
    }
    private void refresh(){
        if(!active)return;
        main.removeCallbacks(tick);
        BluetoothDevice current=link!=null&&link.registered&&enabled()?link.hosts.target():null;
        if(!Objects.equals(selected,current)){
            releaseTarget();selected=current;
            if(current!=null)clipboard.offer(current);
        }
        boolean connected=selected!=null;
        deck.online(connected);game.online(connected);
        if(connected)deck.leds(link.hosts.leds(selected));
        stop.setVisibility(started?View.VISIBLE:View.GONE);
        status.setTextColor(connected?GREEN:MUTE);
        action.setEnabled(true);
        action.setText(R.string.reconnect);
        if(adapter==null){
            status.setText(R.string.bt_unavailable);action.setEnabled(false);
        }else if(!started){
            status.setText(R.string.bt_idle);action.setText(R.string.bt_enable);
        }else if(!granted()){
            status.setText(R.string.bt_permission);action.setText(R.string.bt_enable);
        }else if(!enabled()){
            status.setText(R.string.bt_title);action.setText(R.string.bt_enable);
        }else if(link==null||link.failed)status.setText(R.string.bt_unavailable);
        else if(!link.registered||link.pending!=null){
            status.setText(R.string.bt_wait);action.setEnabled(false);
        }else if(connected){
            String label="●  "+deviceName(selected)+(link.hosts.size()>1?" · "+link.hosts.size():"");
            status.setText(label);
            action.setText(R.string.bt_devices);
        }else{
            long seconds=(visibleUntil-SystemClock.elapsedRealtime()+999)/1000;
            String name;
            try{name=adapter.getName();}catch(SecurityException denied){name=null;}
            String label=seconds>0
                    ?getString(R.string.bt_ready,name==null?"Android":name)+" · "+seconds+"s"
                    :getString(R.string.bt_devices)+" → "+getString(R.string.bt_pair);
            status.setText(label);
            if(seconds>0)main.postDelayed(tick,1000);
            action.setText(R.string.bt_devices);
        }
    }
    String deviceName(BluetoothDevice device){
        try{
            String name=device.getName();
            return name==null?device.getAddress():name;
        }catch(SecurityException denied){return getString(R.string.connected);}
    }
    private void manage(){
        if(!started){
            new HandedDialog(this).setTitle(R.string.bt_enable).setMessage(R.string.bt_role)
                .setNegativeButton(android.R.string.cancel,null)
                .setPositiveButton(R.string.bt_enable,(d,i)->{started=true;manage();}).show();
            return;
        }
        try{
            if(!granted())requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT},PERMISSIONS);
            else if(!enabled())startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE),ENABLE);
            else if(link==null||link.failed){closeLink();startLink();}
            else{
                resetInput();
                Link current=link;
                List<BluetoothDevice> devices=new ArrayList<>(adapter.getBondedDevices());
                devices.sort(Comparator.comparing((BluetoothDevice d)->!current.hosts.connected(d))
                        .thenComparing(this::deviceName));
                List<String> labels=new ArrayList<>();
                List<Runnable> actions=new ArrayList<>();
                labels.add(getString(R.string.bt_pair));actions.add(this::discover);
                for(BluetoothDevice device:devices){
                    boolean online=current.hosts.connected(device);
                    String name=deviceName(device)+" · "+device.getAddress().substring(12);
                    labels.add((device.equals(selected)?"✓ ":online?"● ":"")+name);
                    actions.add(()->{
                        if(current.hosts.connected(device))current.select(device);
                        else current.connect(device);
                    });
                    if(online){
                        labels.add("    "+getString(R.string.disconnect)+" · "+name);
                        actions.add(()->current.disconnect(device));
                    }
                }
                new HandedDialog(this).setTitle(R.string.bt_devices).setItems(labels.toArray(new String[0]),(d,i)->{
                    if(link==current&&current.registered&&current.pending==null)actions.get(i).run();
                }).show();
            }
        }catch(SecurityException|ActivityNotFoundException error){unavailable();}
    }
    private void discover(){
        try{
            if(Build.VERSION.SDK_INT>=31&&checkSelfPermission(Manifest.permission.BLUETOOTH_ADVERTISE)!=PERMISSION_GRANTED){
                requestPermissions(new String[]{Manifest.permission.BLUETOOTH_ADVERTISE},ADVERTISE);
                return;
            }
            startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE)
                    .putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION,120),PAIR);
        }catch(SecurityException|ActivityNotFoundException error){unavailable();}
    }
    private void unavailable(){Toast.makeText(this,R.string.bt_unavailable,Toast.LENGTH_LONG).show();}
    @Override public void onRequestPermissionsResult(int code,String[] names,int[] results){
        super.onRequestPermissionsResult(code,names,results);
        if(code==PairDialog.CAMERA&&network!=null){
            network.permission(results.length>0&&results[0]==PERMISSION_GRANTED);return;
        }
        if(code==ADVERTISE){
            if(started&&results.length>0&&results[0]==PERMISSION_GRANTED)discover();
            return;
        }
        if(code!=PERMISSIONS)return;
        if(granted())manage();
        else new HandedDialog(this).setMessage(R.string.bt_permission)
                .setNegativeButton(android.R.string.cancel,null)
                .setPositiveButton(R.string.settings,(d,i)->startActivity(new Intent(
                        android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.parse("package:"+getPackageName())))).show();
    }
    @Override protected void onActivityResult(int code,int result,Intent data){
        super.onActivityResult(code,result,data);
        if(code==PAIR&&result>0)visibleUntil=SystemClock.elapsedRealtime()+result*1000L;
        if(code==ENABLE)started=result==RESULT_OK;
        if(code==PAIR||code==ENABLE)startLink();
    }
    private void send(int id,byte[] report){
        if(network!=null)network.send(id,report);
        else if(link!=null&&selected!=null)link.send(selected,id,report);
    }

    /** A new callback instance per profile acquisition prevents stale callbacks on return. */
    private final class Link extends BluetoothHidDevice.Callback implements BluetoothProfile.ServiceListener {
        BluetoothHidDevice hid;
        HidHosts<BluetoothDevice> hosts=new HidHosts<>();
        BluetoothDevice pending;
        boolean registered,failed,requested;
        final byte[][] reports={null,new byte[8],new byte[4],new byte[6]};
        final Runnable timeout=()->{
            if(link!=this)return;
            if(!registered)failed=true;
            if(pending!=null){pending=null;connectionFailed();}
            refresh();
        };
        void start(){
            try{
                if(adapter.getProfileProxy(BluetoothInputActivity.this,this,HID_DEVICE))
                    main.postDelayed(timeout,10000);
                else failed=true;
            }catch(SecurityException|IllegalStateException error){failed=true;}
        }
        @Override public void onServiceConnected(int profile,BluetoothProfile proxy){
            if(link!=this||!active){adapter.closeProfileProxy(profile,proxy);return;}
            hid=(BluetoothHidDevice)proxy;
            try{
                var sdp=new BluetoothHidDeviceAppSdpSettings("robotou","Keyboard, Mouse & Gamepad","12Tall",
                        SUBCLASS1_COMBO,HidReports.DESCRIPTOR);
                requested=hid.registerApp(sdp,null,null,getMainExecutor(),this);
                failed=!requested;
            }catch(SecurityException|IllegalStateException error){failed=true;}
            refresh();
        }
        @Override public void onServiceDisconnected(int profile){
            if(link!=this)return;
            pending=null;registered=false;failed=true;refresh();
        }
        @Override public void onAppStatusChanged(BluetoothDevice plugged,boolean ok){
            if(link!=this)return;
            main.removeCallbacks(timeout);
            registered=ok;failed=!ok;
            hosts=new HidHosts<>();
            if(!ok)pending=null;
            else try{
                List<BluetoothDevice> connected=hid.getConnectedDevices();
                for(BluetoothDevice device:connected)hosts.join(device);
            }catch(SecurityException denied){failed=true;}
            refresh();
        }
        @Override public void onConnectionStateChanged(BluetoothDevice device,int state){
            if(link!=this||!registered)return;
            if(state==STATE_CONNECTED){
                hosts.join(device);
                if(device.equals(pending)){
                    pending=null;main.removeCallbacks(timeout);
                    select(device);
                }
                visibleUntil=0;
            }else if(state==STATE_DISCONNECTED){
                hosts.leave(device);
                if(device.equals(pending)){pending=null;main.removeCallbacks(timeout);connectionFailed();}
            }
            refresh();
        }
        @Override public void onVirtualCableUnplug(BluetoothDevice device){
            onConnectionStateChanged(device,STATE_DISCONNECTED);
        }
        void connect(BluetoothDevice device){
            try{
                if(hid.connect(device)){pending=device;main.postDelayed(timeout,15000);refresh();return;}
            }catch(SecurityException ignored){}
            connectionFailed();
        }
        void connectionFailed(){
            Toast.makeText(BluetoothInputActivity.this,hosts.size()>0?R.string.bt_single:R.string.bt_unavailable,
                    Toast.LENGTH_LONG).show();
        }
        void select(BluetoothDevice device){
            if(!hosts.connected(device)||device.equals(selected))return;
            releaseTarget();
            hosts.select(device);refresh();
        }
        void disconnect(BluetoothDevice device){
            if(device.equals(selected))resetInput();
            try{if(hid.disconnect(device))return;}catch(SecurityException ignored){}
            unavailable();
        }
        void send(BluetoothDevice device,int id,byte[] data){
            if(!registered||!hosts.connected(device))return;
            try{
                if(hid.sendReport(device,id,data)){
                    reports[id]=id==HidReports.MOUSE?HidReports.mouse(data[0],0,0,0):data;
                    return;
                }
            }catch(SecurityException ignored){}
            main.post(()->{
                if(link==this&&device.equals(selected)){
                    hosts.leave(device);refresh();unavailable();
                }
            });
        }
        @Override public void onGetReport(BluetoothDevice device,byte type,byte id,int size){
            if(link!=this||!hosts.connected(device))return;
            byte[] report=null;
            if(type==REPORT_TYPE_INPUT&&id>0&&id<reports.length)
                report=device.equals(selected)?reports[id]:new byte[reports[id].length];
            if(type==REPORT_TYPE_OUTPUT&&id==1)report=new byte[]{hosts.leds(device)};
            try{
                if(report==null)hid.reportError(device,ERROR_RSP_INVALID_RPT_ID);
                else hid.replyReport(device,type,id,report);
            }catch(SecurityException ignored){}
        }
        private void updateLeds(BluetoothDevice device,byte value){
            hosts.leds(device,value);
            if(device.equals(selected))deck.leds(value);
        }
        @Override public void onSetReport(BluetoothDevice device,byte type,byte id,byte[] data){
            if(link!=this||!hosts.connected(device))return;
            boolean ok=type==REPORT_TYPE_OUTPUT&&id==1&&data.length==1;
            if(ok)updateLeds(device,data[0]);
            try{hid.reportError(device,ok?ERROR_RSP_SUCCESS:ERROR_RSP_UNSUPPORTED_REQ);}
            catch(SecurityException ignored){}
        }
        @Override public void onInterruptData(BluetoothDevice device,byte id,byte[] data){
            if(link==this&&id==1&&data.length==1)updateLeds(device,data[0]);
        }
        void close(){
            main.removeCallbacks(timeout);
            if(hid==null)return;
            try{
                if(requested)hid.unregisterApp();
            }catch(SecurityException ignored){}
            adapter.closeProfileProxy(HID_DEVICE,hid);
            pending=null;
        }
    }
}
