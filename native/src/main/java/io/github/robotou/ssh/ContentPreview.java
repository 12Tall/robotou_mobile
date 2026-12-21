package io.github.robotou.ssh;

import android.app.AlertDialog;
import android.graphics.*;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.*;
import com.termux.view.PreviewTarget;
import java.io.*;
import java.net.*;
import static android.view.ViewGroup.LayoutParams.*;
import static io.github.robotou.ssh.NativeActivity.*;

/** One opt-in read per dialog. Never feed remote output to a WebView or a shell. */
final class ContentPreview {
    private final NativeActivity a;
    private final Tab tab;
    private final SshConnection ssh;
    private final String target;
    private final URI uri;
    private final FrameLayout frame;
    private final AlertDialog dialog;
    private final Handler main=new Handler(Looper.getMainLooper());
    private volatile RemoteFiles files;
    private volatile RemoteImage remote;
    private volatile HttpURLConnection http;
    private Thread worker;
    private boolean stopped;
    private final Runnable timeout=this::timedOut;
    private void timedOut(){
        stop();
        display(details(a.getString(R.string.preview_failed)));
    }

    ContentPreview(NativeActivity activity,Tab tab,String target,SshConnection ssh){
        a=activity;this.tab=tab;this.target=target;this.ssh=ssh;
        uri=PreviewTarget.web(target)?URI.create(target):null;
        frame=new FrameLayout(a);
        frame.setPadding(a.dp(12),a.dp(4),a.dp(12),0);
        AlertDialog.Builder builder=new HandedDialog(a)
                .setTitle(uri==null?address(tab.host):uri.getHost()).setView(frame)
                .setNegativeButton(android.R.string.cancel,null)
                .setNeutralButton(R.string.copy,(d,i)->a.copyPreview(target));
        if(uri==null||"https".equalsIgnoreCase(uri.getScheme()))
            builder.setPositiveButton(R.string.preview,null);
        dialog=builder.create();
        dialog.setOnDismissListener(d->{stop();frame.removeAllViews();a.previewClosed(this);});
    }
    void show(boolean fromFileMenu){
        display(details(null));
        dialog.show();
        Button preview=dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        if(preview!=null)preview.setOnClickListener(v->load());
        if(fromFileMenu&&uri==null)frame.post(this::load);
    }
    private View details(String message){return details(message,null);}
    private View details(String message,String next){
        ScrollView scroll=new ScrollView(a);
        LinearLayout body=a.box(false);scroll.addView(body);
        if(message!=null)body.addView(a.text(message,16,palette.ink));
        TextView path=a.text(target,15,palette.highlight);
        path.setTextIsSelectable(true);
        path.setTextDirection(View.TEXT_DIRECTION_LTR);
        body.addView(path);
        if(next!=null)body.addView(a.button("→ "+next,()->a.showPreview(tab,next,false)));
        if(uri!=null)body.addView(a.button(a.getString(R.string.preview_external),()->{
            dialog.dismiss();a.openLink(target);
        }));
        return scroll;
    }
    private void display(View view){
        frame.removeAllViews();
        frame.addView(view,MATCH_PARENT,view instanceof PreviewImage
                ?a.dp(Math.min(520,a.getResources().getConfiguration().screenHeightDp*2/3)):WRAP_CONTENT);
    }
    private void load(){
        if(worker!=null||stopped||!dialog.isShowing())return;
        if(uri==null&&!a.matches(tab,ssh)){a.toast(a.getString(R.string.connect_first));return;}
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setVisibility(View.GONE);
        display(a.text(a.getString(R.string.loading),16,palette.mute));
        int width=frame.getWidth()>0?frame.getWidth():a.getResources().getDisplayMetrics().widthPixels;
        int height=a.dp(Math.min(520,a.getResources().getConfiguration().screenHeightDp*2/3));
        main.postDelayed(timeout,25000);
        worker=new Thread(()->{
            try{
                byte[] data;
                if(uri==null){
                    try(RemoteFiles f=new RemoteFiles(ssh.onlineSession())){
                        files=f;
                        if(Thread.currentThread().isInterrupted())return;
                        f.connect();
                        try{data=f.preview(target);}
                        catch(PreviewContent.TooLarge large){
                            if(!ROBOTOU.equals(tab.mode)||!target.toLowerCase(java.util.Locale.ROOT)
                                    .matches(".*\\.(?:png|jpe?g|gif)"))throw large;
                            String full=f.expand(target),home=f.home();
                            RemoteImage tiles=new RemoteImage(ssh.onlineSession(),home,full);
                            remote=tiles;
                            if(Thread.currentThread().isInterrupted()){tiles.close();return;}
                            RemoteImage.Frame first=tiles.read(ImageTiles.View.fit(width,height),null);
                            ImageTiles.Box source=first.shape().crop();
                            PreviewImage.Source overview=new PreviewImage.Source(first.bitmap(),null,
                                    source.width(),source.height(),1);
                            finish(()->new PreviewImage(a,overview,target,tiles,this::failed));
                            return;
                        }
                    }finally{files=null;}
                }else{
                    HttpURLConnection conn=(HttpURLConnection)uri.toURL().openConnection();
                    http=conn;
                    try{
                        if(Thread.currentThread().isInterrupted())return;
                        PreviewContent response=PreviewContent.fetch(conn);
                        if(response.title!=null){
                            finish(()->details(response.title));return;
                        }
                        data=response.bytes;
                    }finally{conn.disconnect();http=null;}
                }
                PreviewImage.Source image=decode(data);
                if(image!=null)finish(()->new PreviewImage(a,image,target));
                else{
                    String value=PreviewContent.text(data);
                    finish(()->{
                        ScrollView scroll=new ScrollView(a);
                        TextView text=a.text(value,14,palette.ink);
                        text.setTypeface(Typeface.MONOSPACE);text.setTextIsSelectable(true);
                        scroll.addView(text);
                        return scroll;
                    });
                }
            }catch(PreviewContent.Redirect redirect){
                // A different destination requires another explicit preview.
                finish(()->details(null,redirect.target));
            }catch(PreviewContent.TooLarge large){finish(()->details(a.getString(R.string.preview_large)));}
            catch(Exception failure){finish(()->details(a.getString(R.string.preview_failed)));}
        },"terminal-preview");
        worker.start();
    }
    static PreviewImage.Source decode(byte[] bytes) throws IOException {
        BitmapFactory.Options options=new BitmapFactory.Options();
        options.inJustDecodeBounds=true;
        BitmapFactory.decodeByteArray(bytes,0,bytes.length,options);
        int w=options.outWidth,h=options.outHeight;
        if(w<=0||h<=0)return null;
        if(w>32768||h>32768||(long)w*h>64_000_000L)throw new PreviewContent.TooLarge();
        options.inJustDecodeBounds=false;
        int sample=1;
        while((long)((w+sample-1)/sample)*((h+sample-1)/sample)>2_000_000||Math.max(w,h)>4096*sample)sample*=2;
        options.inSampleSize=sample;
        Bitmap bitmap=BitmapFactory.decodeByteArray(bytes,0,bytes.length,options);
        if(bitmap==null)throw new IOException();
        return new PreviewImage.Source(bitmap,sample>1?bytes:null,w,h,sample);
    }
    private void finish(java.util.function.Supplier<View> content){
        main.post(()->{
            main.removeCallbacks(timeout);
            if(stopped||!dialog.isShowing())return;
            if(tab!=a.current||(uri==null&&!a.matches(tab,ssh))){close();return;}
            display(content.get());
        });
    }
    private void failed(Exception failure){
        if(stopped||!dialog.isShowing())return;
        if(!a.matches(tab,ssh)){close();return;}
        stop();
        display(details(a.getString(failure instanceof RemoteImage.Changed?R.string.image_changed:R.string.preview_failed)));
    }
    void close(){stop();dialog.dismiss();}
    private void stop(){
        if(stopped)return;
        stopped=true;
        main.removeCallbacks(timeout);
        if(worker!=null)worker.interrupt();
        HttpURLConnection conn=http;
        RemoteFiles channel=files;
        RemoteImage tiles=remote;
        if(conn!=null||channel!=null||tiles!=null)new Thread(()->{
            if(tiles!=null)tiles.close();
            if(conn!=null)conn.disconnect();
            if(channel!=null)channel.close();
        },"close-preview").start();
    }
}
