package io.github.robotou.ssh;

import android.app.*;
import android.content.*;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.hardware.usb.*;
import android.os.*;
import android.text.InputFilter;
import android.view.*;
import android.widget.*;
import com.hoho.android.usbserial.driver.*;
import io.github.robotou.remote.*;
import java.util.*;
import static io.github.robotou.ssh.NativeActivity.*;

/** A foreground-only serial console. OTG never opens the network picker. */
public final class SerialActivity extends Activity {
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final String[] endings={"\r\n","\n","\r",""};
    private UsbManager manager;
    private PairDialog picker;
    private AlertDialog dialog;
    private UsbSerialPort pending;
    private UsbSerialSession local;
    private InputLink remote;
    private Button connect,send,otg,pc;
    private EditText command;
    private TextView status,output;
    private CheckBox echo,hex;
    private Spinner baud,ending;
    private ScrollView scroll;
    private boolean computer,busy,online;
    private int generation;
    private String permission;
    private final BroadcastReceiver usb=new BroadcastReceiver(){
        @Override public void onReceive(Context context,Intent intent){
            if(UsbManager.ACTION_USB_DEVICE_DETACHED.equals(intent.getAction())){
                UsbSerialPort port=local!=null?local.port:pending;
                if(port!=null&&!manager.getDeviceList().containsKey(port.getDriver().getDevice().getDeviceName()))
                    stop(R.string.disconnected);
            }else if(permission.equals(intent.getAction())&&pending!=null&&intent.getIntExtra("request",-1)==generation){
                UsbSerialPort selected=pending;pending=null;
                if(manager.hasPermission(selected.getDriver().getDevice()))open(selected);
                else stop(R.string.serial_denied);
            }
        }
    };
    private int dp(int value){return Math.round(value*getResources().getDisplayMetrics().density);}
    private Button button(String label,Runnable action){
        Button b=new Button(this,null,android.R.attr.borderlessButtonStyle);b.setAllCaps(false);b.setText(label);b.setSingleLine();
        b.setAutoSizeTextTypeUniformWithConfiguration(10,15,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        b.setPadding(dp(2),0,dp(2),0);b.setTextColor(palette.highlight);
        android.graphics.drawable.GradientDrawable bg=new android.graphics.drawable.GradientDrawable();
        bg.setColor(palette.card);bg.setCornerRadius(dp(9));b.setBackground(bg);
        b.setOnClickListener(v->action.run());return b;
    }
    private Spinner options(String... values){
        Spinner s=new Spinner(this);
        ArrayAdapter<String> adapter=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,values){
            @Override public View getView(int index,View recycled,ViewGroup parent){
                TextView text=(TextView)super.getView(index,recycled,parent);
                text.setPadding(0,0,0,0);text.setSingleLine();
                text.setAutoSizeTextTypeUniformWithConfiguration(10,15,1,android.util.TypedValue.COMPLEX_UNIT_SP);
                text.setTextColor(palette.ink);
                return text;
            }
        };
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        s.setAdapter(adapter);
        return s;
    }
    private void row(LinearLayout body,View... views){
        LinearLayout line=new HandedRow(this);line.setGravity(Gravity.CENTER_VERTICAL);
        for(View v:views){
            float weight=v==command?3:v==baud?1.4f:v==hex?.86f:v==ending?1.26f:v==otg?.88f:1;
            LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(0,dp(48),weight);
            if(v instanceof Button&&!(v instanceof CheckBox))params.setMargins(dp(2),dp(3),dp(2),dp(3));
            line.addView(v,params);
        }
        body.addView(line);
    }
    @Override protected void attachBaseContext(Context base){
        super.attachBaseContext(Appearance.localized(base));
    }
    @Override protected void onCreate(Bundle saved){
        setTheme(palette.style);
        super.onCreate(saved);
        palette.window(this);
        if(!NativeActivity.experiments(this)){finish();return;}
        int orientation=getResources().getConfiguration().smallestScreenWidthDp<600
                ?ActivityInfo.SCREEN_ORIENTATION_PORTRAIT:ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED;
        if(getRequestedOrientation()!=orientation)setRequestedOrientation(orientation);
        manager=getSystemService(UsbManager.class);
        permission=getPackageName()+".USB."+UUID.randomUUID();
        IntentFilter filter=new IntentFilter(permission);filter.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);
        if(Build.VERSION.SDK_INT>=33)registerReceiver(usb,filter,RECEIVER_NOT_EXPORTED);
        else registerReceiver(usb,filter);
        picker=new PairDialog(this,R.string.serial_pc,this::pair);
        LinearLayout body=new LinearLayout(this);body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(10),0,dp(10),0);
        if(Build.VERSION.SDK_INT>=30){
            getWindow().setDecorFitsSystemWindows(false);
            body.setOnApplyWindowInsetsListener((v,insets)->{
                android.graphics.Insets b=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
                v.setPadding(b.left+dp(10),b.top,b.right+dp(10),b.bottom);
                return WindowInsets.CONSUMED;
            });
        }
        Button back=button("‹  "+getString(R.string.serial_title),this::finish);
        otg=button("USB OTG",()->mode(false));pc=button(getString(R.string.serial_pc),()->mode(true));
        boolean host=manager!=null&&getPackageManager().hasSystemFeature(PackageManager.FEATURE_USB_HOST);
        if(host)row(body,back,otg,pc);
        else row(body,back,pc);
        baud=options("115200","9600","19200","38400","57600","230400");
        TextView format=new TextView(this);format.setText(R.string.serial_8n1);format.setGravity(Gravity.CENTER);
        connect=button("",()->{
            if(busy)stop(R.string.disconnected);
            else if(computer)picker.choose();
            else devices();
        });
        row(body,baud,format,connect);
        status=new TextView(this);status.setTextColor(palette.mute);status.setTextSize(13);
        status.setMinHeight(dp(42));status.setGravity(Gravity.CENTER_VERTICAL);body.addView(status);
        scroll=new ScrollView(this);scroll.setBackgroundColor(palette.card);
        output=new TextView(this);output.setTextSize(14);output.setTextColor(palette.highlight);output.setTypeface(Typeface.MONOSPACE);
        output.setPadding(dp(10),dp(8),dp(10),dp(8));output.setTextIsSelectable(true);scroll.addView(output);
        body.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        echo=new CheckBox(this);echo.setText(R.string.serial_echo);echo.setChecked(true);echo.setTextSize(13);
        hex=new CheckBox(this);hex.setText(R.string.serial_hex);hex.setTextSize(13);
        ending=options("CRLF","LF","CR",getString(R.string.serial_none));
        hex.setOnCheckedChangeListener((v,on)->ending.setEnabled(!on));
        row(body,echo,hex,ending,button(getString(R.string.serial_clear),()->output.setText("")));
        command=new EditText(this);command.setSingleLine();command.setHint(R.string.serial_hint);
        command.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        command.setFilters(new InputFilter[]{new InputFilter.LengthFilter(4096)});
        send=button(getString(R.string.serial_send),this::sendCommand);
        row(body,command,send);
        setContentView(body);mode(!host);
    }
    private void mode(boolean pcMode){
        computer=pcMode;
        otg.setTextColor(computer?palette.mute:palette.accent);pc.setTextColor(computer?palette.accent:palette.mute);
        output.setText("");command.setText("");
        stop(computer?R.string.serial_pc_help:R.string.serial_otg_help);
    }
    private void state(boolean active,boolean ready,int message){
        busy=active;online=ready;
        otg.setEnabled(!active);pc.setEnabled(!active);baud.setEnabled(!active);
        connect.setText(active?R.string.disconnect:R.string.connect);
        send.setEnabled(ready);send.setAlpha(ready?1f:.5f);status.setText(message);
    }
    private int speed(){return Integer.parseInt((String)baud.getSelectedItem());}
    private void devices(){
        List<UsbSerialPort> ports=new ArrayList<>();
        List<String> labels=new ArrayList<>();
        if(manager!=null)for(UsbSerialDriver driver:UsbSerialProber.getDefaultProber().findAllDrivers(manager)){
            UsbDevice dev=driver.getDevice();
            for(UsbSerialPort port:driver.getPorts()){
                ports.add(port);
                labels.add(String.format(Locale.ROOT,"%s · %04X:%04X · #%d · %d",
                        dev.getProductName(),dev.getVendorId(),dev.getProductId(),dev.getDeviceId(),port.getPortNumber()+1));
            }
        }
        if(ports.isEmpty()){status.setText(R.string.serial_missing);return;}
        dialog=new HandedDialog(this).setTitle("USB OTG").setItems(labels.toArray(new String[0]),(d,index)->{
            state(true,false,R.string.bt_wait);
            UsbSerialPort port=ports.get(index);
            UsbDevice dev=port.getDriver().getDevice();
            try{
                if(manager.hasPermission(dev))open(port);
                else{
                    pending=port;
                    Intent response=new Intent(permission).setPackage(getPackageName()).putExtra("request",++generation);
                    manager.requestPermission(dev,PendingIntent.getBroadcast(this,generation,response,
                            PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_ONE_SHOT));
                }
            }catch(RuntimeException denied){stop(R.string.serial_denied);}
        }).setNegativeButton(android.R.string.cancel,null).show();
    }
    private void open(UsbSerialPort port){
        local=new UsbSerialSession(manager,port,speed(),new Session(++generation));
        new Thread(local,"usb-serial").start();
    }
    private void pair(Pairing target){
        state(true,false,R.string.bt_wait);
        remote=new InputLink(target,speed(),new Session(++generation));
        remote.start();
    }
    private final class Session implements UsbSerialSession.Listener,InputLink.Events {
        private final int id;
        private final SerialCodec rx=new SerialCodec(),tx=new SerialCodec();
        Session(int id){this.id=id;}
        private void show(Runnable task){ui.post(()->{if(generation==id)task.run();});}
        public void pairing(int code){
            show(()->dialog=new HandedDialog(SerialActivity.this).setTitle(String.valueOf(code))
                    .setMessage(R.string.serial_confirm)
                    .setNegativeButton(android.R.string.cancel,(d,i)->stop(R.string.disconnected))
                    .setOnCancelListener(d->stop(R.string.disconnected)).show());
        }
        public void connected(){
            show(()->{
                if(dialog!=null)dialog.dismiss();
                state(true,true,R.string.connected);
                status.append("  ·  "+(computer?getString(R.string.serial_pc):"USB OTG")+"  ·  "+speed()+" 8N1");
            });
        }
        public void ended(){show(()->stop(online?R.string.disconnected:R.string.serial_error));}
        public void latency(long millis,boolean caps){}
        public void frame(byte[] jpeg,int x,int y) throws java.io.IOException {throw new java.io.IOException();}
        public void serial(byte[] bytes,boolean sent){data(bytes,sent);}
        private final StringBuilder log=new StringBuilder();
        private boolean scheduled;
        private void render(){
            scheduled=false;
            if(id!=generation)return;
            boolean follow=!scroll.canScrollVertically(1);
            output.append(log.toString());log.setLength(0);
            int length=output.length();
            if(length>32768)output.setText(output.getText().subSequence(length-24576,length).toString());
            if(follow)scroll.post(()->scroll.scrollTo(0,output.getHeight()));
        }
        public void data(byte[] bytes,boolean sent){
            show(()->{
                if(sent&&!echo.isChecked())return;
                String text=(sent?tx:rx).decode(bytes,hex.isChecked());
                if(text.isEmpty())return;
                log.append(sent?"TX › ":"RX ‹ ").append(text);
                if(!text.endsWith("\n"))log.append('\n');
                if(log.length()>32768)log.delete(0,log.length()-24576);
                if(!scheduled){scheduled=true;ui.postDelayed(this::render,50);}
            });
        }
    }
    private void sendCommand(){
        if(!online)return;
        try{
            byte[] data=SerialCodec.encode(command.getText().toString(),hex.isChecked(),endings[ending.getSelectedItemPosition()]);
            if(data.length==0||data.length>Pairing.MAX_SERIAL)throw new IllegalArgumentException();
            if(computer?remote.sendSerial(data):local.send(data))command.setText("");
            else command.setError(getString(R.string.serial_busy));
        }catch(IllegalArgumentException bad){command.setError(getString(R.string.serial_invalid));}
    }
    private void stop(int message){
        generation++;pending=null;
        if(dialog!=null){dialog.dismiss();dialog=null;}
        picker.close();
        if(local!=null){local.close();local=null;}
        if(remote!=null){remote.close();remote=null;}
        state(false,false,message);
    }
    @Override public void onRequestPermissionsResult(int code,String[] names,int[] results){
        super.onRequestPermissionsResult(code,names,results);
        if(code==PairDialog.CAMERA&&computer)picker.permission(results.length>0&&results[0]==PackageManager.PERMISSION_GRANTED);
    }
    @Override public void onUserInteraction(){super.onUserInteraction();ScreenAwake.interaction(this);}
    @Override protected void onStop(){if(picker!=null)stop(R.string.disconnected);super.onStop();}
    @Override protected void onDestroy(){if(picker!=null)unregisterReceiver(usb);super.onDestroy();}
}
