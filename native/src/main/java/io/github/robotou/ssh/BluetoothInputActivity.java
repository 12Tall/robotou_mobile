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
    private Button letters,symbols,stop;
    private static final String KEY_VIBRATION="btKeyVibration";
    private boolean active,started,keyVibration;
    private void resetInput(){deck.reset();}
    private void mode(boolean showSymbols){
        resetInput();
        deck.symbols(showSymbols);
        letters.setTextColor(showSymbols?MUTE:GREEN);
        symbols.setTextColor(showSymbols?GREEN:MUTE);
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
        letters=control("ABC",()->mode(false));letters.setContentDescription(getString(R.string.bt_keys));
        symbols=control("#+=",()->mode(true));symbols.setContentDescription(getString(R.string.bt_symbols));
        bar.addView(letters);bar.addView(symbols);
        Button help=control("?",this::showHelp);
        help.setContentDescription(getString(R.string.help));
        bar.addView(help,dp(42),MATCH_PARENT);
        body.addView(bar,MATCH_PARENT,dp(46));
        keyVibration=getSharedPreferences("library",MODE_PRIVATE).getBoolean(KEY_VIBRATION,false);
        Runnable feedback=()->keyFeedback(body);
        deck=new InputDeck(this,this::send,feedback);
        body.addView(deck,new LinearLayout.LayoutParams(MATCH_PARENT,0,1));
        if(lan){
            network=new NetworkInput(this,status,action,stop,deck,body,bar);
            if(Build.VERSION.SDK_INT>=33)getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,this::onBackPressed);
        }
        mode(false);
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
            deck.online(false);
            link.close();
            link=null;
        }
    }
    private void refresh(){
        if(!active)return;
        main.removeCallbacks(tick);
        BluetoothDevice selected=link!=null&&link.registered&&!link.failed&&enabled()?link.session.target():null;
        boolean connected=selected!=null;
        deck.online(connected);
        if(connected)deck.leds(link.session.leds());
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
            status.setText(getString(R.string.bt_active,deviceName(selected)));
            action.setText(R.string.disconnect);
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
    private String deviceName(BluetoothDevice device){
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
                if(current.session.target()!=null){
                    current.disconnect();
                    return;
                }
                List<BluetoothDevice> devices=new ArrayList<>(adapter.getBondedDevices());
                devices.sort(Comparator.comparing(this::deviceName));
                List<String> labels=new ArrayList<>();
                labels.add(getString(R.string.bt_pair));
                for(BluetoothDevice device:devices)
                    labels.add(deviceName(device)+" · "+device.getAddress().substring(12));
                new HandedDialog(this).setTitle(R.string.bt_devices).setItems(labels.toArray(new String[0]),(d,i)->{
                    if(link!=current||!current.registered||current.pending!=null||current.session.target()!=null)return;
                    if(i==0)discover();else current.connect(devices.get(i-1));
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
        if(code==PAIR&&result>0){
            started=true;
            visibleUntil=SystemClock.elapsedRealtime()+result*1000L;
        }
        if(code==ENABLE)started=result==RESULT_OK;
        if(code==PAIR||code==ENABLE)startLink();
    }
    private void send(int id,byte[] report){
        if(network!=null)network.send(id,report);
        else if(link!=null)link.send(id,report);
    }

    /** A new callback instance per profile acquisition prevents stale callbacks on return. */
    private final class Link extends BluetoothHidDevice.Callback implements BluetoothProfile.ServiceListener {
        BluetoothHidDevice hid;
        final HidSession<BluetoothDevice> session=new HidSession<>();
        BluetoothDevice pending;
        boolean registered,failed,requested;
        final Runnable timeout=()->{
            if(link!=this)return;
            if(!registered)failed=true;
            if(pending!=null){
                session.leave(pending);pending=null;failed=true;unavailable();
            }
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
                var sdp=new BluetoothHidDeviceAppSdpSettings("robotou","Keyboard & Mouse","12Tall",
                        SUBCLASS1_COMBO,HidReports.DESCRIPTOR);
                requested=hid.registerApp(sdp,null,null,getMainExecutor(),this);
                failed=!requested;
            }catch(SecurityException|IllegalStateException error){failed=true;}
            refresh();
        }
        @Override public void onServiceDisconnected(int profile){
            if(link!=this)return;
            main.removeCallbacks(timeout);
            pending=null;registered=false;failed=true;refresh();
        }
        @Override public void onAppStatusChanged(BluetoothDevice plugged,boolean ok){
            if(link!=this)return;
            main.removeCallbacks(timeout);
            registered=ok;failed=!ok;pending=null;
            if(!ok){session.clear();refresh();return;}
            try{
                for(BluetoothDevice device:hid.getConnectedDevices())connected(device);
            }catch(SecurityException|IllegalStateException denied){failed=true;}
            refresh();
        }
        private void connected(BluetoothDevice device){
            if(!session.join(device)){
                // Do not redirect keystrokes if another paired computer reconnects.
                try{hid.disconnect(device);}catch(SecurityException|IllegalStateException ignored){}
                return;
            }
            main.removeCallbacks(timeout);pending=null;visibleUntil=0;
        }
        @Override public void onConnectionStateChanged(BluetoothDevice device,int state){
            if(link!=this||device==null)return;
            if(state==STATE_CONNECTED&&registered)connected(device);
            else if(state==STATE_DISCONNECTED){
                session.leave(device);
                if(device.equals(pending)){pending=null;main.removeCallbacks(timeout);unavailable();}
            }
            refresh();
        }
        @Override public void onVirtualCableUnplug(BluetoothDevice device){
            onConnectionStateChanged(device,STATE_DISCONNECTED);
        }
        void connect(BluetoothDevice device){
            if(!session.begin(device))return;
            try{
                if(hid.connect(device)){pending=device;main.postDelayed(timeout,15000);refresh();return;}
            }catch(SecurityException|IllegalStateException ignored){}
            session.leave(device);unavailable();
        }
        void disconnect(){
            BluetoothDevice device=session.target();
            if(device==null)return;
            try{
                if(hid.disconnect(device)){
                    session.leave(device);refresh();return;
                }
            }catch(SecurityException|IllegalStateException ignored){}
            unavailable();
        }
        void send(int id,byte[] data){
            BluetoothDevice device=session.target();
            if(device==null||!registered||failed)return;
            try{
                if(hid.sendReport(device,id,session.packet(id,data))){
                    session.sent(id,data);return;
                }
            }catch(SecurityException|IllegalStateException ignored){}
            failed=true;
            main.post(()->{
                if(link!=this)return;
                refresh();
                status.setText(R.string.bt_send_failed);
                Toast.makeText(BluetoothInputActivity.this,R.string.bt_send_failed,Toast.LENGTH_LONG).show();
            });
        }
        @Override public void onSetProtocol(BluetoothDevice device,byte protocol){
            if(link!=this||!session.accepts(device))return;
            if(protocol!=PROTOCOL_BOOT_MODE&&protocol!=PROTOCOL_REPORT_MODE)return;
            session.protocol(device,protocol==PROTOCOL_BOOT_MODE);
            resetInput();
        }
        @Override public void onGetReport(BluetoothDevice device,byte type,byte id,int size){
            if(link!=this||!session.accepts(device))return;
            byte[] report=type==REPORT_TYPE_INPUT?session.input(id):null;
            if(type==REPORT_TYPE_OUTPUT&&id==HidReports.KEYBOARD)report=new byte[]{session.leds()};
            try{
                if(report==null)hid.reportError(device,ERROR_RSP_INVALID_RPT_ID);
                else hid.replyReport(device,type,id,size>0&&size<report.length?Arrays.copyOf(report,size):report);
            }catch(SecurityException|IllegalStateException ignored){}
        }
        @Override public void onSetReport(BluetoothDevice device,byte type,byte id,byte[] data){
            if(link!=this||!session.accepts(device))return;
            boolean ok=type==REPORT_TYPE_OUTPUT&&session.updateLeds(device,id,data);
            if(ok)deck.leds(session.leds());
            try{hid.reportError(device,ok?ERROR_RSP_SUCCESS:ERROR_RSP_UNSUPPORTED_REQ);}
            catch(SecurityException|IllegalStateException ignored){}
        }
        @Override public void onInterruptData(BluetoothDevice device,byte id,byte[] data){
            if(link==this&&session.updateLeds(device,id,data))deck.leds(session.leds());
        }
        void close(){
            main.removeCallbacks(timeout);
            if(hid==null)return;
            try{
                if(requested)hid.unregisterApp();
            }catch(SecurityException|IllegalStateException ignored){}
            adapter.closeProfileProxy(HID_DEVICE,hid);
            pending=null;
        }
    }
}
