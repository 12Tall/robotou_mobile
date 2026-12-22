package io.github.robotou.ssh;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.pdf.PdfRenderer;
import android.media.MediaPlayer;
import android.os.ParcelFileDescriptor;
import android.view.Gravity;
import android.view.SurfaceView;
import android.widget.*;
import java.io.IOException;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import static io.github.robotou.ssh.NativeActivity.palette;

/** Owns one seekable, unlinked file. PDF operations are serialized off the UI thread. */
@android.annotation.SuppressLint("ViewConstructor")
final class FilePlayer extends LinearLayout {
    private final NativeActivity a;
    private final Consumer<Exception> error;
    private final FrameLayout body;
    private final LinearLayout controls;
    private final TextView status;
    private final ExecutorService pages=Executors.newSingleThreadExecutor();
    private PdfRenderer pdf;
    private volatile boolean closed;
    private int page;
    private Button previous,next,play;
    private MediaPlayer media;
    private SeekBar seek;
    private boolean seeking;

    FilePlayer(NativeActivity a,Consumer<Exception> error){
        super(a);
        this.a=a;
        this.error=error;
        setOrientation(VERTICAL);
        body=new FrameLayout(a);
        body.setBackgroundColor(Color.BLACK);
        a.expand(this,body);
        status=a.text(a.getString(R.string.loading),14,palette.ink);
        status.setGravity(Gravity.CENTER);
        controls=a.box(true);
        addView(controls);
    }
    static void discard(ParcelFileDescriptor file){
        try{file.close();}catch(IOException ignored){}
    }
    void open(ParcelFileDescriptor file,PreviewContent.Kind kind){
        if(kind==PreviewContent.Kind.PDF){
            previous=a.button("‹",()->render(page-1));
            next=a.button("›",()->render(page+1));
            previous.setContentDescription(a.getString(R.string.page_previous));
            next.setContentDescription(a.getString(R.string.page_next));
            controls.addView(previous);a.expand(controls,status);controls.addView(next);
            pages.execute(()->{
                try{pdf=new PdfRenderer(file);}
                catch(Exception failure){discard(file);post(()->error.accept(failure));}
            });
            render(0);
        }else{
            try{prepare(file,kind==PreviewContent.Kind.VIDEO);}
            catch(Exception failure){error.accept(failure);}
            finally{discard(file);}
        }
    }
    private void render(int index){
        if(closed)return;
        previous.setEnabled(false);next.setEnabled(false);
        status.setText(R.string.loading);
        pages.execute(()->{
            if(closed||pdf==null)return;
            try(PdfRenderer.Page sheet=pdf.openPage(index)){
                int w=sheet.getWidth(),h=sheet.getHeight();
                if(w<=0||h<=0)throw new IOException();
                double scale=Math.min(2560d/Math.max(w,h),Math.sqrt(3_000_000d/w/h));
                int width=Math.max(1,(int)(w*scale)),height=Math.max(1,(int)(h*scale));
                Bitmap bitmap=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);
                bitmap.eraseColor(Color.WHITE);
                sheet.render(bitmap,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                int count=pdf.getPageCount();
                post(()->{
                    if(closed){bitmap.recycle();return;}
                    page=index;
                    status.setText(a.getString(R.string.preview_position,Integer.toString(index+1),Integer.toString(count)));
                    body.removeAllViews();
                    body.addView(new PreviewImage(a,new PreviewImage.Source(bitmap,null,width,height,1),
                            status.getText().toString()));
                    previous.setEnabled(index>0);
                    next.setEnabled(index+1<count);
                });
            }catch(Exception failure){post(()->error.accept(failure));}
        });
    }
    private void prepare(ParcelFileDescriptor file,boolean video)throws IOException{
        media=new MediaPlayer();
        if(video){
            SurfaceView screen=new SurfaceView(a);
            body.addView(screen);
            screen.getHolder().addCallback(new android.view.SurfaceHolder.Callback(){
                public void surfaceChanged(android.view.SurfaceHolder holder,int format,int width,int height){}
                public void surfaceCreated(android.view.SurfaceHolder holder){if(!closed)media.setDisplay(holder);}
                public void surfaceDestroyed(android.view.SurfaceHolder holder){if(!closed)media.setDisplay(null);}
            });
            body.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->resize(screen));
            media.setOnVideoSizeChangedListener((mp,w,h)->resize(screen));
        }else{
            TextView music=a.text("♫",54,palette.highlight);
            music.setGravity(Gravity.CENTER);
            body.addView(music);
        }
        play=a.button("▶",()->{
            if(media.isPlaying())media.pause();else media.start();
            update();
        });
        play.setEnabled(false);
        seek=new SeekBar(a);
        seek.setEnabled(false);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar bar){seeking=true;}
            public void onStopTrackingTouch(SeekBar bar){seeking=false;}
            public void onProgressChanged(SeekBar bar,int ms,boolean user){
                if(user&&!closed)media.seekTo(ms);
            }
        });
        controls.addView(play);a.expand(controls,seek);controls.addView(status);
        media.setOnErrorListener((mp,what,extra)->{
            if(!closed)error.accept(new IOException("media "+what));
            return true;
        });
        media.setOnPreparedListener(mp->{
            if(closed)return;
            play.setEnabled(true);
            seek.setMax(Math.max(0,mp.getDuration()));
            seek.setEnabled(mp.getDuration()>0);
            update();
        });
        media.setOnCompletionListener(mp->{if(!closed)update();});
        media.setDataSource(file.getFileDescriptor());
        media.prepareAsync();
    }
    private void resize(SurfaceView view){
        if(closed||body.getWidth()==0||body.getHeight()==0)return;
        int w=media.getVideoWidth(),h=media.getVideoHeight();
        if(w<=0||h<=0)return;
        float ratio=Math.min((float)body.getWidth()/w,(float)body.getHeight()/h);
        view.setLayoutParams(new FrameLayout.LayoutParams(Math.round(w*ratio),Math.round(h*ratio),Gravity.CENTER));
    }
    private static String time(int ms){
        return String.format(Locale.ROOT,"%d:%02d",ms/60000,ms/1000%60);
    }
    private final Runnable tick=this::update;
    private void update(){
        removeCallbacks(tick);
        if(closed)return;
        boolean playing=media.isPlaying();
        play.setText(playing?"Ⅱ":"▶");
        play.setContentDescription(a.getString(playing?R.string.media_pause:R.string.media_play));
        if(!seeking)seek.setProgress(media.getCurrentPosition());
        status.setText(a.getString(R.string.preview_position,time(seek.getProgress()),time(seek.getMax())));
        if(playing)postDelayed(tick,400);
    }
    void close(){
        if(closed)return;
        closed=true;
        removeCallbacks(tick);
        if(media!=null)media.release();
        pages.execute(()->{if(pdf!=null)pdf.close();});
        pages.shutdown();
    }
}
