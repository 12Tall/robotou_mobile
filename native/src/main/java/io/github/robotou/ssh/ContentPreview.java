package io.github.robotou.ssh;

import android.app.AlertDialog;
import android.graphics.*;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.*;
import android.os.ParcelFileDescriptor;
import static io.github.robotou.ssh.PreviewContent.Kind;
import java.io.*;

import static android.view.ViewGroup.LayoutParams.*;
import static io.github.robotou.ssh.NativeActivity.*;

/** File reads are user initiated and tied to the current authenticated connection. */
final class ContentPreview {
    private final NativeActivity a;
    private final Tab tab;
    private final SshConnection ssh;
    private final String target;
    private final Kind kind;
    private FilePlayer player;
    private OfflineDocument document;
    private Button images;
    private TextView loading;
    private final FrameLayout frame;
    private final AlertDialog dialog;
    private final Handler main=new Handler(Looper.getMainLooper());
    private volatile RemoteFiles files;
    private volatile RemoteImage remote;
    private Thread worker;
    private boolean stopped;
    private final Runnable timeout=this::timedOut;
    private void timedOut(){
        stop();
        display(details(a.getString(R.string.preview_failed)));
    }

    ContentPreview(NativeActivity activity,Tab tab,String target,SshConnection ssh){
        a=activity;this.tab=tab;this.target=target;this.ssh=ssh;
        kind=PreviewContent.kind(target);
        frame=new FrameLayout(a);
        frame.setPadding(a.dp(12),a.dp(4),a.dp(12),0);
        dialog=new HandedDialog(a).setTitle(address(tab.host)+" · "+target.substring(target.lastIndexOf('/')+1))
                .setView(frame).setPositiveButton(R.string.load_images,null).setNegativeButton(android.R.string.cancel,null)
                .setNeutralButton(R.string.copy,(d,i)->a.copyPreview(target)).create();
        dialog.setOnDismissListener(d->{stop();frame.removeAllViews();a.previewClosed(this);});
    }
    void show(){
        loading=a.text(a.getString(R.string.loading),16,palette.mute);
        display(loading);
        dialog.show();
        images=dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        images.setVisibility(View.GONE);
        frame.post(this::load);
    }
    private View details(String message){
        TextView text=a.text(message+"\n"+target,15,palette.ink);
        text.setTextIsSelectable(true);
        return text;
    }
    private int percent=-1;
    private long lastProgress;
    private void progress(long bytes,long total){
        int next=(int)(bytes*100/Math.max(total,1));
        long now=android.os.SystemClock.elapsedRealtime();
        if(next==percent&&now-lastProgress<1000)return;
        lastProgress=now;
        percent=next;
        main.post(()->{
            if(stopped)return;
            loading.setText(a.getString(R.string.preview_percent,a.getString(R.string.loading),next));
            main.removeCallbacks(timeout);
            main.postDelayed(timeout,30000);
        });
    }
    // Keep a seekable descriptor for platform decoders, unlink before receiving any data.
    private void spool(RemoteFiles files)throws Exception{
        File file=File.createTempFile("preview-", ".tmp",a.getCacheDir());
        ParcelFileDescriptor fd=ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY);
        boolean handedOff=false;
        try{
            try(FileOutputStream out=new FileOutputStream(file)){
                if(!file.delete())throw new IOException();
                int limit=kind==Kind.PDF?PreviewContent.DOCUMENT_LIMIT:PreviewContent.MEDIA_LIMIT;
                files.download(target,out,this::progress,limit);
            }
            handedOff=main.post(()->{
                if(!active()){FilePlayer.discard(fd);return;}
                player=new FilePlayer(a,this::failed);
                display(player);
                player.open(fd,kind);
            });
        }finally{
            if(!handedOff)FilePlayer.discard(fd);
        }
    }
    private void display(View view){
        frame.removeAllViews();
        frame.addView(view,MATCH_PARENT,view instanceof PreviewImage||view instanceof FilePlayer||view instanceof OfflineDocument
                ?a.dp(Math.min(520,a.getResources().getConfiguration().screenHeightDp*2/3)):WRAP_CONTENT);
    }
    private void load(){
        if(worker!=null||stopped||!dialog.isShowing())return;
        if(!active())return;
        int width=frame.getWidth()>0?frame.getWidth():a.getResources().getDisplayMetrics().widthPixels;
        int height=a.dp(Math.min(520,a.getResources().getConfiguration().screenHeightDp*2/3));
        main.postDelayed(timeout,25000);
        worker=new Thread(()->{
            try{
                byte[] data;
                try(RemoteFiles f=new RemoteFiles(ssh.onlineSession())){
                    files=f;
                    if(Thread.currentThread().isInterrupted())return;
                    f.connect();
                    if(kind==Kind.PDF||kind==Kind.AUDIO||kind==Kind.VIDEO){spool(f);return;}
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
                PreviewImage.Source image=decode(data);
                if(image!=null)finish(()->new PreviewImage(a,image,target));
                else{
                    String source=PreviewContent.text(data);
                    if(kind==Kind.MARKDOWN||kind==Kind.HTML){
                        PreviewPage page=PreviewPage.parse(kind,source,target);
                        String html=page.html(),fallback=page.fallback();
                        finish(()->{
                            document=new OfflineDocument(a,page,html,fallback,path->{
                                if(!stopped&&dialog.isShowing()&&a.matches(tab,ssh))a.showPreview(tab,path);
                            });
                            if(document.available()&&page.hasImages()){
                                images.setVisibility(View.VISIBLE);
                                images.setOnClickListener(v->loadImages(page));
                            }
                            return document;
                        });
                    }else finish(()->{
                        ScrollView scroll=new ScrollView(a);
                        TextView text=a.text("",14,palette.ink);
                        text.setText(source);
                        text.setTypeface(Typeface.MONOSPACE);
                        text.setTextIsSelectable(true);
                        scroll.addView(text);
                        return scroll;
                    });
                }
            }catch(Exception failure){main.post(()->failed(failure));}
        },"terminal-preview");
        worker.start();
    }
    private void loadImages(PreviewPage page){
        if(!active()||!images.isEnabled())return;
        images.setEnabled(false);
        images.setText(R.string.loading);
        main.postDelayed(timeout,30000);
        worker=new Thread(()->{
            try(RemoteFiles f=new RemoteFiles(ssh.onlineSession())){
                files=f;
                if(Thread.currentThread().isInterrupted())return;
                f.connect();
                page.loadImages(new InlineImages(f,page.folder));
                String html=page.html();
                main.post(()->{
                    if(!active())return;
                    images.setVisibility(View.GONE);
                    document.display(html);
                });
            }catch(Exception unavailable){
                main.post(()->{
                    if(!active())return;
                    images.setEnabled(true);
                    images.setText(R.string.load_images);
                    a.toast(a.getString(R.string.preview_failed));
                });
            }finally{files=null;}
        },"document-images");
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
    private boolean active(){
        main.removeCallbacks(timeout);
        if(stopped||!dialog.isShowing())return false;
        if(!a.matches(tab,ssh)){close();return false;}
        return true;
    }
    private void finish(java.util.function.Supplier<View> content){
        main.post(()->{if(active())display(content.get());});
    }
    private void failed(Exception failure){
        if(stopped||!dialog.isShowing())return;
        if(!a.matches(tab,ssh)){close();return;}
        stop();
        display(details(a.getString(failure instanceof RemoteImage.Changed?R.string.image_changed:
                failure instanceof PreviewContent.TooLarge?R.string.preview_large:R.string.preview_failed)));
    }
    void close(){stop();dialog.dismiss();}
    private void stop(){
        if(stopped)return;
        stopped=true;
        main.removeCallbacks(timeout);
        if(worker!=null)worker.interrupt();
        if(player!=null)player.close();
        if(document!=null)document.close();
        if(images!=null)images.setVisibility(View.GONE);
        RemoteFiles channel=files;
        RemoteImage tiles=remote;
        if(channel!=null||tiles!=null)new Thread(()->{
            if(tiles!=null)tiles.close();
            if(channel!=null)channel.close();
        },"close-preview").start();
    }
}
