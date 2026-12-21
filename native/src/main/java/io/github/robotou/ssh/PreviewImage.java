package io.github.robotou.ssh;

import android.content.Context;
import android.graphics.*;
import android.view.*;
import java.io.IOException;

/** Show a bounded overview while a worker decodes the visible source rectangle. */
@android.annotation.SuppressLint("ViewConstructor")
final class PreviewImage extends View {
    record Source(Bitmap overview,byte[] encoded,int width,int height,int sample) {
        // Android 9 needs the legacy byte-array constructor. Never retain a native decoder.
        @SuppressWarnings("deprecation")
        Bitmap region(ImageViewport.Region area) throws IOException {
            BitmapRegionDecoder decoder=BitmapRegionDecoder.newInstance(encoded,0,encoded.length,false);
            if(decoder==null)throw new IOException();
            try{
                BitmapFactory.Options options=new BitmapFactory.Options();
                options.inSampleSize=area.sample();
                return decoder.decodeRegion(rect(area),options);
            }finally{decoder.recycle();}
        }
    }
    private static Rect rect(ImageViewport.Region r){
        return new Rect(r.x(),r.y(),r.right(),r.bottom());
    }

    private final Source source;
    private final RemoteImage remote;
    private final java.util.function.Consumer<Exception> failed;
    private RemoteImage.Frame base;
    private final ImageViewport viewport;
    private final Rect original;
    private Rect detailBounds;
    private final Paint paint=new Paint(Paint.FILTER_BITMAP_FLAG);
    private final ScaleGestureDetector pinch;
    private final GestureDetector drag;
    private final android.os.Handler ui=new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable update=this::requestDetail;
    private ImageViewport.Region detailArea;
    private Bitmap detail;
    private boolean busy,unsupported;
    private int generation;

    PreviewImage(Context context,Source image,String label){
        this(context,image,label,null,null);
    }
    PreviewImage(Context context,Source image,String label,RemoteImage remote,java.util.function.Consumer<Exception> failed){
        super(context);
        this.remote=remote;this.failed=failed;
        source=image;
        viewport=new ImageViewport(image.width(),image.height());
        original=new Rect(0,0,image.width(),image.height());
        setContentDescription(label);
        setBackgroundColor(Color.BLACK);
        setOnClickListener(v->toggle(getWidth()/2f,getHeight()/2f));
        pinch=new ScaleGestureDetector(context,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
            @Override public boolean onScale(ScaleGestureDetector d){
                viewport.zoom(viewport.scale*d.getScaleFactor(),d.getFocusX(),d.getFocusY());
                changed();return true;
            }
        });
        pinch.setQuickScaleEnabled(false);
        drag=new GestureDetector(context,new GestureDetector.SimpleOnGestureListener(){
            @Override public boolean onDown(MotionEvent e){return true;}
            @Override public boolean onDoubleTap(MotionEvent e){
                toggle(e.getX(),e.getY());return true;
            }
            @Override public boolean onScroll(MotionEvent e,MotionEvent next,float dx,float dy){
                if(!pinch.isInProgress()){viewport.move(-dx,-dy);changed();}
                return true;
            }
        });
    }
    private void toggle(float x,float y){viewport.toggle(x,y);changed();}
    private void changed(){
        invalidate();
        ui.removeCallbacks(update);
        if(!unsupported&&(remote!=null||source.sample()>1)&&isAttachedToWindow())ui.postDelayed(update,70);
    }
    private void requestDetail(){
        if(busy||unsupported||!isAttachedToWindow())return;
        ImageViewport.Region area=viewport.region();
        if(area==null||(remote==null?area.sample()>=source.sample():viewport.scale<=viewport.fit)){
            base=null;
            detailArea=null;detail=null;invalidate();return;
        }
        if(area.equals(detailArea))return;
        int token=generation;
        busy=true;
        if(remote!=null){
            RemoteImage.Frame old=base;
            new Thread(()->{
                try{
                    RemoteImage.Frame result=remote.read(ImageTiles.View.detail(area),old);
                    ui.post(()->{
                        busy=false;
                        if(token!=generation||!isAttachedToWindow()){result.bitmap().recycle();return;}
                        if(!area.equals(viewport.region())||viewport.scale<=viewport.fit){
                            result.bitmap().recycle();changed();return;
                        }
                        ImageTiles.Box crop=result.shape().crop();
                        base=result;
                        detailArea=area;
                        detailBounds=new Rect(crop.x(),crop.y(),crop.right(),crop.bottom());
                        detail=result.bitmap();
                        invalidate();
                    });
                }catch(Exception error){
                    ui.post(()->{
                        busy=false;
                        if(token==generation&&isAttachedToWindow())failed.accept(error);
                    });
                }
            },"remote-image-region").start();
            return;
        }
        new Thread(()->{
            Bitmap decoded=null;
            try{decoded=source.region(area);}
            catch(IOException|RuntimeException ignored){ /* Unsupported format keeps its overview. */ }
            Bitmap result=decoded;
            ui.post(()->{
                busy=false;
                if(token!=generation||!isAttachedToWindow()){
                    if(result!=null)result.recycle();
                    if(isAttachedToWindow())changed();
                    return;
                }
                if(result==null){unsupported=true;return;}
                if(!area.equals(viewport.region())){result.recycle();changed();return;}
                detailArea=area;
                detailBounds=rect(area);
                detail=result;
                invalidate();
            });
        },"image-region").start();
    }
    @Override protected void onAttachedToWindow(){super.onAttachedToWindow();changed();}
    @Override protected void onDetachedFromWindow(){
        generation++;ui.removeCallbacks(update);
        base=null;detail=null;detailArea=null;
        super.onDetachedFromWindow();
    }
    @Override protected void onSizeChanged(int w,int h,int oldW,int oldH){
        viewport.resize(w,h);changed();
    }
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    @Override public boolean onTouchEvent(MotionEvent event){
        pinch.onTouchEvent(event);drag.onTouchEvent(event);return true;
    }
    @Override public boolean performClick(){return super.performClick();}
    @Override protected void onDraw(Canvas canvas){
        canvas.translate(viewport.left,viewport.top);
        canvas.scale(viewport.scale,viewport.scale);
        paint.setFilterBitmap(viewport.scale<1);
        // Transparent pixels in a detail tile must not reveal the blurred overview.
        int saved=canvas.save();
        if(detail!=null)canvas.clipOutRect(detailBounds);
        canvas.drawBitmap(source.overview(),null,original,paint);
        canvas.restoreToCount(saved);
        if(detail!=null)canvas.drawBitmap(detail,null,detailBounds,paint);
    }
}
