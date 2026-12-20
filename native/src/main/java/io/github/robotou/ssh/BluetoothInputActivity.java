package io.github.robotou.ssh;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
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

/** A foreground-only classic Bluetooth HID peripheral, independent of terminal input. */
public final class BluetoothInputActivity extends Activity {
    private static final int PERMISSIONS=1, ENABLE=2, PAIR=3;
    private final Handler main=new Handler(Looper.getMainLooper());
    private BluetoothAdapter adapter;
    private Link link;
    private TextView status;
    private Button action;
    private InputDeck deck;
    private boolean active;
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
        BluetoothManager manager=getSystemService(BluetoothManager.class);
        adapter=manager==null?null:manager.getAdapter();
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
        status.setMaxLines(2);status.setTextSize(13);
        status.setEllipsize(android.text.TextUtils.TruncateAt.END);
        bar.addView(status,new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));
        action=control("",this::manage);
        bar.addView(action);
        Button help=control("?",()->new AlertDialog.Builder(this).setTitle(R.string.bt_title)
                .setMessage(R.string.bt_help)
                .setNegativeButton(R.string.screen_awake,(d,i)->awake.show())
                .setNeutralButton(HandedRow.label(this),(d,i)->{deck.reset();HandedRow.toggle(this);})
                .setPositiveButton(android.R.string.ok,null).show());
        help.setContentDescription(getString(R.string.help));
        bar.addView(help,dp(42),MATCH_PARENT);
        Button mode=control(getString(R.string.bt_pad),()->{});
        mode.setOnClickListener(v->mode.setText(deck.toggle()?R.string.bt_keys:R.string.bt_pad));
        bar.addView(mode);
        body.addView(bar,MATCH_PARENT,dp(46));
        deck=new InputDeck(this,this::send);
        body.addView(deck,new LinearLayout.LayoutParams(MATCH_PARENT,0,1));
        setContentView(body);
    }
    int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private Button control(String title,Runnable press){
        Button b=new Button(this,null,android.R.attr.borderlessButtonStyle);
        b.setText(title);b.setAllCaps(false);b.setTextColor(GOLD);b.setTextSize(14);
        b.setMinWidth(0);b.setMinimumWidth(0);b.setPadding(dp(9),0,dp(9),0);
        b.setOnClickListener(v->press.run());
        return b;
    }
    private boolean granted(){
        return Build.VERSION.SDK_INT<31 || (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)==PERMISSION_GRANTED
                &&checkSelfPermission(Manifest.permission.BLUETOOTH_ADVERTISE)==PERMISSION_GRANTED);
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
        IntentFilter filter=new IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED);
        if(Build.VERSION.SDK_INT>=33)registerReceiver(radio,filter,RECEIVER_EXPORTED);
        else registerReceiver(radio,filter);
        startLink();
    }
    @Override protected void onPause(){
        awake.pause();
        deck.reset();
        super.onPause();
    }
    @Override protected void onStop(){
        active=false;
        unregisterReceiver(radio);
        closeLink();
        main.removeCallbacksAndMessages(null);
        super.onStop();
    }
    private void startLink(){
        if(!active)return;
        if(!enabled())closeLink();
        else if(link==null){
            link=new Link();
            link.start();
        }
        refresh();
    }
    private void closeLink(){
        if(link!=null){
            deck.reset();
            link.close();
            link=null;
        }
    }
    private void refresh(){
        if(!active)return;
        main.removeCallbacks(tick);
        boolean connected=link!=null&&link.host!=null&&enabled();
        deck.online(connected);
        status.setTextColor(connected?GREEN:MUTE);
        action.setEnabled(true);
        action.setText(R.string.reconnect);
        if(adapter==null){
            status.setText(R.string.bt_unavailable);action.setEnabled(false);
        }else if(!granted()){
            status.setText(R.string.bt_permission);action.setText(R.string.bt_enable);
        }else if(!enabled()){
            status.setText(R.string.bt_title);action.setText(R.string.bt_enable);
        }else if(link==null||link.failed)status.setText(R.string.bt_unavailable);
        else if(!link.registered||link.pending!=null){
            status.setText(R.string.bt_wait);action.setEnabled(false);
        }else if(connected){
            String label="●  "+deviceName(link.host);
            status.setText(label);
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
        try{
            if(!granted()){
                requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT,
                        Manifest.permission.BLUETOOTH_ADVERTISE},PERMISSIONS);
            }else if(!enabled())startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE),ENABLE);
            else if(link==null||link.failed){closeLink();startLink();}
            else if(link.host!=null){deck.reset();link.disconnect();}
            else{
                Link current=link;
                List<BluetoothDevice> devices=new ArrayList<>(adapter.getBondedDevices());
                devices.sort(Comparator.comparing(this::deviceName));
                String[] items=new String[devices.size()+1];
                items[0]=getString(R.string.bt_pair);
                for(int i=0;i<devices.size();i++)items[i+1]=deviceName(devices.get(i));
                new AlertDialog.Builder(this).setTitle(R.string.bt_devices).setItems(items,(d,i)->{
                    if(link!=current||!current.registered||current.host!=null)return;
                    if(i==0)discover();
                    else current.connect(devices.get(i-1));
                }).show();
            }
        }catch(SecurityException|ActivityNotFoundException error){unavailable();}
    }
    private void discover(){
        try{
            startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE)
                    .putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION,120),PAIR);
        }catch(SecurityException|ActivityNotFoundException error){unavailable();}
    }
    private void unavailable(){Toast.makeText(this,R.string.bt_unavailable,Toast.LENGTH_LONG).show();}
    @Override public void onRequestPermissionsResult(int code,String[] names,int[] results){
        super.onRequestPermissionsResult(code,names,results);
        if(code!=PERMISSIONS)return;
        if(granted())startLink();
        else new AlertDialog.Builder(this).setMessage(R.string.bt_permission)
                .setNegativeButton(android.R.string.cancel,null)
                .setPositiveButton(R.string.settings,(d,i)->startActivity(new Intent(
                        android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.parse("package:"+getPackageName())))).show();
    }
    @Override protected void onActivityResult(int code,int result,Intent data){
        super.onActivityResult(code,result,data);
        if(code==PAIR&&result>0)visibleUntil=SystemClock.elapsedRealtime()+result*1000L;
        if(code==PAIR||code==ENABLE)startLink();
    }
    private void send(int id,byte[] report){
        if(link!=null)link.send(id,report);
    }

    /** A new callback instance per profile acquisition prevents stale callbacks on return. */
    private final class Link extends BluetoothHidDevice.Callback implements BluetoothProfile.ServiceListener {
        BluetoothHidDevice hid;
        BluetoothDevice host,pending;
        boolean registered,failed,requested;
        byte[] keys=new byte[8],mouse=new byte[4];
        byte leds;
        final Runnable timeout=()->{
            if(link!=this)return;
            if(!registered)failed=true;
            if(pending!=null){pending=null;unavailable();}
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
            host=pending=null;registered=false;failed=true;refresh();
        }
        @Override public void onAppStatusChanged(BluetoothDevice plugged,boolean ok){
            if(link!=this)return;
            main.removeCallbacks(timeout);
            registered=ok;failed=!ok;
            if(!ok)host=pending=null;
            else try{
                List<BluetoothDevice> connected=hid.getConnectedDevices();
                if(!connected.isEmpty())host=connected.get(0);
            }catch(SecurityException denied){failed=true;}
            refresh();
        }
        @Override public void onConnectionStateChanged(BluetoothDevice device,int state){
            if(link!=this||!registered)return;
            if(state==STATE_CONNECTED){
                if(host!=null&&!device.equals(host)){
                    try{hid.disconnect(device);}catch(SecurityException ignored){}
                    return;
                }
                host=device;pending=null;main.removeCallbacks(timeout);visibleUntil=0;
                keys=new byte[8];mouse=new byte[4];
            }else if(state==STATE_DISCONNECTED){
                if(device.equals(host))host=null;
                if(device.equals(pending)){pending=null;main.removeCallbacks(timeout);}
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
            unavailable();
        }
        void disconnect(){
            try{if(hid.disconnect(host))return;}catch(SecurityException ignored){}
            closeLink();startLink();
        }
        void send(int id,byte[] data){
            if(!registered||host==null)return;
            try{
                if(hid.sendReport(host,id,data)){
                    if(id==HidReports.KEYBOARD)keys=data;
                    else mouse=HidReports.mouse(data[0],0,0,0);
                    return;
                }
            }catch(SecurityException ignored){}
            main.post(()->{if(link==this&&host!=null){closeLink();startLink();unavailable();}});
        }
        @Override public void onGetReport(BluetoothDevice device,byte type,byte id,int size){
            if(link!=this||!device.equals(host))return;
            byte[] report=null;
            if(type==REPORT_TYPE_INPUT)report=id==1?keys:id==2?mouse:null;
            if(type==REPORT_TYPE_OUTPUT&&id==1)report=new byte[]{leds};
            try{
                if(report==null)hid.reportError(device,ERROR_RSP_INVALID_RPT_ID);
                else hid.replyReport(device,type,id,report);
            }catch(SecurityException ignored){}
        }
        @Override public void onSetReport(BluetoothDevice device,byte type,byte id,byte[] data){
            if(link!=this||!device.equals(host))return;
            boolean ok=type==REPORT_TYPE_OUTPUT&&id==1&&data.length==1;
            if(ok)leds=data[0];
            try{hid.reportError(device,ok?ERROR_RSP_SUCCESS:ERROR_RSP_UNSUPPORTED_REQ);}
            catch(SecurityException ignored){}
        }
        void close(){
            main.removeCallbacks(timeout);
            if(hid==null)return;
            try{
                if(host!=null)hid.disconnect(host);
                if(requested)hid.unregisterApp();
            }catch(SecurityException ignored){}
            adapter.closeProfileProxy(HID_DEVICE,hid);
            host=pending=null;
        }
    }
}
