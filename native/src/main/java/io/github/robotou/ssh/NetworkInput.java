package io.github.robotou.ssh;

import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.*;
import io.github.robotou.remote.InputLink;
import io.github.robotou.remote.Pairing;
import java.io.IOException;
import static io.github.robotou.ssh.NativeActivity.*;

/** UI for the network-only activity path. No Bluetooth permission or profile is needed. */
final class NetworkInput {
    private final PairDialog picker;
    private final BluetoothInputActivity page;
    private final TextView status;
    private final Button action,stop;
    private final InputDeck deck;
    private final MirrorPanel panel;
    private final boolean mirror;
    boolean collapse(){return panel.collapse();}
    private final Handler ui=new Handler(Looper.getMainLooper());
    private AlertDialog dialog;
    private InputLink link;
    private boolean connected;
    private String address;
    private int generation;

    NetworkInput(BluetoothInputActivity page,TextView status,Button action,Button stop,InputDeck deck,LinearLayout body,View bar){
        this.page=page;this.status=status;this.action=action;this.stop=stop;this.deck=deck;
        mirror=experiments(page)&&page.getIntent().getBooleanExtra("mirror",false);
        picker=new PairDialog(page,mirror?R.string.mirror_title:R.string.net_keys,this::connect);
        panel=new MirrorPanel(page,deck,bar,this::close);
        body.addView(panel,body.indexOfChild(deck),new LinearLayout.LayoutParams(-1,0,1));
        action.setOnClickListener(v->choose());
        stop.setOnClickListener(v->close());
        stop.setContentDescription(page.getString(R.string.disconnect));
        close();
    }
    void send(int id,byte[] report){
        if(link!=null&&connected&&id!=HidReports.GAMEPAD)link.send(id,report);
    }
    void close(){
        generation++;
        if(dialog!=null){dialog.dismiss();dialog=null;}
        picker.close();
        connected=false;
        if(link!=null){link.close();link=null;}
        panel.stop();
        deck.online(false);
        status.setTextColor(MUTE);status.setText(mirror?R.string.tool_mirror:R.string.net_keys);
        action.setText(R.string.bt_devices);
        stop.setVisibility(View.GONE);
    }
    void permission(boolean granted){picker.permission(granted);}
    void choose(){
        if(!connected&&link!=null)close();
        deck.reset();picker.choose();
    }
    private void connect(Pairing target){
        close();
        int id=generation;
        address=target.address.getHostAddress();
        stop.setVisibility(View.VISIBLE);
        status.setText(R.string.bt_wait);
        boolean sharing=mirror;
        link=new InputLink(target,sharing,new InputLink.Events(){
            private void show(Runnable work){ui.post(()->{if(generation==id)work.run();});}
            @Override public void pairing(int number){
                show(()->{
                    dialog=new HandedDialog(page).setTitle(String.valueOf(number))
                            .setMessage(page.getString(R.string.net_confirm,address))
                            .setNegativeButton(android.R.string.cancel,(d,i)->close())
                            .setOnCancelListener(d->close()).show();
                });
            }
            @Override public void connected(){
                show(()->{
                    if(dialog!=null){dialog.dismiss();dialog=null;}
                    connected=true;deck.online(true);
                    if(sharing){
                        panel.start();
                        link.requestFrame();
                    }
                    status.setTextColor(GREEN);status.setText(page.getString(R.string.net_peer,address));
                });
            }
            @Override public void frame(byte[] jpeg,int x,int y) throws IOException {
                BitmapFactory.Options options=new BitmapFactory.Options();
                options.inJustDecodeBounds=true;
                BitmapFactory.decodeByteArray(jpeg,0,jpeg.length,options);
                if(!"image/jpeg".equals(options.outMimeType)||options.outWidth<=0||options.outHeight<=0||
                        options.outWidth>Pairing.MAX_WIDTH||options.outHeight>Pairing.MAX_HEIGHT||
                        x>=options.outWidth||y>=options.outHeight)throw new IOException("Invalid screen frame");
                options.inJustDecodeBounds=false;
                Bitmap bitmap=BitmapFactory.decodeByteArray(jpeg,0,jpeg.length,options);
                if(bitmap==null)throw new IOException("Invalid screen frame");
                show(()->{
                    panel.present(bitmap,x,y);
                    panel.postOnAnimation(()->{if(generation==id&&connected)link.requestFrame();});
                });
            }
            @Override public void latency(long millis,boolean caps){
                show(()->{
                    status.setText(page.getString(R.string.net_latency,address,millis));
                    deck.leds(caps?HidKeyboard.CAPS_LED:0);
                });
            }
            @Override public void ended(){
                show(()->{
                    boolean wasConnected=connected;
                    close();
                    status.setText(wasConnected?R.string.disconnected:R.string.net_error);
                });
            }
        });
        link.start();
    }
}
