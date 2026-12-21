package io.github.robotou.ssh;

import android.Manifest;
import android.app.AlertDialog;
import android.content.pm.PackageManager;
import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.text.InputFilter;
import android.text.InputType;
import android.view.View;
import android.widget.*;
import io.github.robotou.remote.Pairing;
import java.io.IOException;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Consumer;

/** Discovery and QR entry only. The caller chooses exactly one capability before pairing. */
final class PairDialog {
    static final int CAMERA=8;
    private final Activity page;
    private final int title;
    private final Consumer<Pairing> submit;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private AlertDialog dialog;
    private volatile DatagramSocket discoverySocket;
    private String address;
    PairDialog(Activity page,int title,Consumer<Pairing> submit){
        this.page=page;this.title=title;this.submit=submit;
    }
    private void connect(Pairing target){
        address=target.address.getHostAddress();
        submit.accept(target);
    }
    void close(){
        if(dialog!=null){dialog.dismiss();dialog=null;}
        stopDiscovery();
    }
    private void stopDiscovery(){
        DatagramSocket socket=discoverySocket;
        if(socket!=null)socket.close();
    }
    private void scan(){
        if(page.checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){
            page.requestPermissions(new String[]{Manifest.permission.CAMERA},CAMERA);
            return;
        }
        dialog=QrCamera.open(page,Pairing::parse,this::connect,()->{
            Toast.makeText(page,R.string.net_invalid,Toast.LENGTH_SHORT).show();
            choose();
        });
    }
    void permission(boolean allowed){
        if(allowed)scan();else choose();
    }
    static boolean canScan(Activity page){
        return page.getPackageManager().hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY);
    }
    void choose(){

        if(dialog!=null)dialog.dismiss();
        stopDiscovery();

        LinearLayout body=new LinearLayout(page);
        body.setOrientation(LinearLayout.VERTICAL);
        int pad=Math.round(18*page.getResources().getDisplayMetrics().density);
        body.setPadding(pad,0,pad,0);
        ScrollView scroll=new ScrollView(page);
        scroll.addView(body);
        TextView hint=new TextView(page);
        hint.setText(R.string.net_help);hint.setTextSize(14);body.addView(hint);
        EditText ip=new EditText(page);
        ip.setHint("192.168.1.10");
        ip.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL);
        ip.setKeyListener(android.text.method.DigitsKeyListener.getInstance("0123456789."));
        ip.setFilters(new InputFilter[]{new InputFilter.LengthFilter(15)});
        if(address!=null)ip.setText(address);
        body.addView(ip);
        EditText pin=new EditText(page);
        pin.setHint("ABCD 1234 EF56 7890");
        pin.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        pin.setSingleLine();
        pin.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        pin.setFilters(new InputFilter[]{new InputFilter.LengthFilter(24),new InputFilter.AllCaps()});
        body.addView(pin);
        HorizontalScrollView strip=new HorizontalScrollView(page);
        LinearLayout nearby=new LinearLayout(page);
        strip.addView(nearby);body.addView(strip,1);
        HandedDialog builder=new HandedDialog(page);
        if(canScan(page))builder.setNeutralButton(R.string.net_scan,(d,i)->scan());
        else hint.setText(R.string.net_manual);
        AlertDialog picker=builder.setTitle(title).setView(scroll)
                .setNegativeButton(android.R.string.cancel,null)
                .setPositiveButton(R.string.connect,null).create();
        dialog=picker;
        picker.show();
        picker.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            try{
                Pairing pairing=new Pairing(ip.getText().toString().trim(),pin.getText().toString().trim());
                picker.dismiss();connect(pairing);
            }catch(IllegalArgumentException bad){pin.setError(page.getString(R.string.net_invalid));}
        });
        // Passive advertisements are hints only. A discovered IP never supplies a certificate pin.
        Thread discovery=new Thread(()->{
            try(DatagramSocket socket=new DatagramSocket(Pairing.PORT)){
                discoverySocket=socket;
                socket.setSoTimeout(1000);
                byte[] buf=new byte[64];
                Set<String> seen=new HashSet<>();
                long end=android.os.SystemClock.elapsedRealtime()+60000;
                while(android.os.SystemClock.elapsedRealtime()<end&&seen.size()<12&&!Thread.currentThread().isInterrupted()){
                    DatagramPacket packet=new DatagramPacket(buf,buf.length);
                    try{socket.receive(packet);}catch(SocketTimeoutException timeout){continue;}
                    if(!Pairing.BEACON.equals(new String(buf,0,packet.getLength(),StandardCharsets.US_ASCII)))continue;
                    InetAddress sender=packet.getAddress();
                    if(!(sender instanceof Inet4Address)||!(sender.isSiteLocalAddress()||sender.isLinkLocalAddress()))continue;
                    String host=sender.getHostAddress();
                    if(!seen.add(host))continue;
                    ui.post(()->{
                        if(dialog!=picker||!picker.isShowing())return;
                        Button b=new Button(page);b.setText(host);
                        b.setOnClickListener(v->{ip.setText(host);pin.requestFocus();});
                        nearby.addView(b);
                    });
                }
            }catch(IOException|SecurityException ignored){/* Manual pairing is available on networks that block broadcast. */}
        },"input-discovery");
        picker.setOnDismissListener(d->{
            discovery.interrupt();
            if(dialog==picker)stopDiscovery();
        });
        discovery.start();
    }
}
