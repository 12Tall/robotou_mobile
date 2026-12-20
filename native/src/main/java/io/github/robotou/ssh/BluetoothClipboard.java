package io.github.robotou.ssh;

import android.app.AlertDialog;
import android.bluetooth.*;
import android.content.Intent;
import android.net.Uri;
import android.os.*;
import java.io.*;
import java.util.UUID;
import java.util.function.*;
import static io.github.robotou.ssh.ClipDialog.*;

final class BluetoothClipboard {
    private static final UUID SERVICE=UUID.fromString("cf6e01b5-9b9e-4e18-a3dc-d16a1662b19b");
    private final BluetoothInputActivity a;
    private final BluetoothAdapter adapter;
    private final Supplier<BluetoothDevice> target;
    private final BiConsumer<Integer,byte[]> send;
    private final IntSupplier leds;
    private final Handler main=new Handler(Looper.getMainLooper());
    private AlertDialog dialog;
    private Transfer pending;
    private Runnable typing;
    BluetoothClipboard(BluetoothInputActivity a,BluetoothAdapter adapter,Supplier<BluetoothDevice> target,
            BiConsumer<Integer,byte[]> send,IntSupplier leds){
        this.a=a;this.adapter=adapter;this.target=target;this.send=send;this.leds=leds;
    }
    void offer(BluetoothDevice device){
        var prefs=a.getSharedPreferences("library",0);
        String key="clipOffer."+UUID.nameUUIDFromBytes(device.getAddress().getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        if(prefs.getBoolean(key,false))return;
        prefs.edit().putBoolean(key,true).apply();
        offerGuide(device);
    }
    private void offerGuide(BluetoothDevice device){
        dialog=new HandedDialog(a).setTitle(a.deviceName(device)).setMessage(R.string.clip_offer)
            .setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(R.string.clip_guide,(d,i)->guide()).show();
    }
    private void guide(){
        String base="https://raw.githubusercontent.com/12Tall/robotou_mobile/android-v"
                +BuildConfig.VERSION_NAME+"/tools/install-clipboard.";
        String body="Windows · PowerShell\nirm "+base+"ps1 | iex\n\n"
                +"macOS / Linux\ncurl -fsSL "+base+"sh | sh\n\n"+a.getString(R.string.clip_wait);
        dialog=new HandedDialog(a).setTitle(R.string.clip_guide).setMessage(body)
            .setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton("GitHub",(d,i)->{
                try{a.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(
                    "https://github.com/12Tall/robotou_mobile/blob/main/docs/clipboard.md")));}
                catch(android.content.ActivityNotFoundException error){message(a,R.string.clip_error);}
            }).show();
        android.widget.TextView text=dialog.findViewById(android.R.id.message);
        if(text!=null)text.setTextIsSelectable(true);
    }
    void menu(BluetoothDevice device){
        if(device==null){message(a,R.string.connect_first);return;}
        String name=a.deviceName(device);
        dialog=new HandedDialog(a).setTitle(name)
            .setItems(new String[]{a.getString(R.string.clip_type),a.getString(R.string.clip_service),
                    a.getString(R.string.clip_guide)},(d,i)->{
                if(!device.equals(target.get()))return;
                if(i==2)guide();
                else if(i==1)dialog=choose(a,name,review->dialog=review,bytes->{
                    if(!device.equals(target.get())||a.isFinishing())return;
                    pending=new Transfer(device,bytes);pending.begin();
                });
                else{
                    String value=read(a);
                    if(value==null)return;
                    if(value.length()>512||!value.chars().allMatch(c->c>=32&&c<=126)){
                        message(a,R.string.clip_ascii);return;
                    }
                    dialog=review(a,name,value,R.string.clip_type,()->type(device,value));
                }
            }).show();
    }
    private void type(BluetoothDevice device,String value){
        if(!device.equals(target.get()))return;
        dialog=new HandedDialog(a).setTitle(a.deviceName(device)).setMessage(R.string.clip_type)
            .setNegativeButton(android.R.string.cancel,(d,i)->cancelTyping()).setOnCancelListener(d->cancelTyping()).show();
        typing=new Runnable(){
            int step;
            @Override public void run(){
                if(typing!=this||!device.equals(target.get()))return;
                if(step>=value.length()*2){cancelTyping();return;}
                char ch=value.charAt(step/2);
                int key=HidKeyboard.encode(ch);
                int mods=key>=HidKeyboard.SHIFTED?2:0;
                if(Character.isLetter(ch)&&(leds.getAsInt()&HidKeyboard.CAPS_LED)!=0)mods^=2;
                send.accept(HidReports.KEYBOARD,(step++&1)==0?HidReports.key(mods,key):new byte[8]);
                main.postDelayed(this,20);
            }
        };
        main.post(typing);
    }
    void cancelTyping(){
        if(typing==null)return;
        main.removeCallbacks(typing);typing=null;
        send.accept(HidReports.KEYBOARD,new byte[8]);
        dialog.dismiss();
    }
    void close(){
        cancelTyping();
        if(pending!=null)pending.cancel();
        if(dialog!=null)dialog.dismiss();
        dialog=null;
    }
    private final class Transfer extends Thread {
        final BluetoothDevice device;
        final byte[] outbound;
        volatile BluetoothServerSocket listener;
        volatile BluetoothSocket socket;
        volatile boolean cancelled;
        final Runnable timeout=()->finish(null,false);
        Transfer(BluetoothDevice device,byte[] bytes){this.device=device;outbound=bytes;}
        void begin(){
            dialog=new HandedDialog(a).setTitle(a.deviceName(device)).setMessage(R.string.clip_wait)
                    .setNegativeButton(android.R.string.cancel,(d,i)->cancel()).setOnCancelListener(d->cancel()).show();
            main.postDelayed(timeout,90000);
            start();
        }
        void cancel(){
            cancelled=true;main.removeCallbacks(timeout);
            if(pending==this)pending=null;
            try{if(listener!=null)listener.close();}catch(IOException ignored){}
            try{if(socket!=null)socket.close();}catch(IOException ignored){}
        }
        void finish(String value,boolean ok){
            if(pending!=this)return;
            cancel();dialog.dismiss();
            if(!device.equals(target.get()))return;
            if(!ok)message(a,R.string.clip_error);
            else if(value==null)message(a,R.string.done);
            else dialog=received(a,a.deviceName(device),value);
        }
        @Override public void run(){
            try(BluetoothServerSocket server=adapter.listenUsingRfcommWithServiceRecord("robotou Clipboard",SERVICE)){
                listener=server;
                if(cancelled)return;
                try(BluetoothSocket client=server.accept(85000)){
                    socket=client;
                    if(cancelled)return;
                    if(!device.equals(client.getRemoteDevice())||device.getBondState()!=BluetoothDevice.BOND_BONDED)
                        throw new IOException();
                    String text=ClipboardText.exchange(client.getInputStream(),client.getOutputStream(),outbound);
                    main.post(()->finish(text,true));
                }
            }catch(IOException|SecurityException error){main.post(()->finish(null,false));}
        }
    }
}
