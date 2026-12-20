package io.github.robotou.ssh;

import android.content.Context;
import android.graphics.*;
import android.view.*;

/** Fits a sampled bitmap on screen. Pinch about the fingers, then pan within bounds. */
@android.annotation.SuppressLint("ViewConstructor")
final class PreviewImage extends View {
    private final Bitmap image;
    private final Paint paint=new Paint(Paint.FILTER_BITMAP_FLAG);
    private final ScaleGestureDetector pinch;
    private final GestureDetector drag;
    private float scale=1,x,y;
    PreviewImage(Context context,Bitmap bitmap,String label){
        super(context);
        image=bitmap;
        setContentDescription(label);
        setBackgroundColor(Color.BLACK);
        setOnClickListener(v->zoom(scale==1?2.5f:1,getWidth()/2f,getHeight()/2f));
        pinch=new ScaleGestureDetector(context,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
            @Override public boolean onScale(ScaleGestureDetector d){
                zoom(scale*d.getScaleFactor(),d.getFocusX(),d.getFocusY());return true;
            }
        });
        pinch.setQuickScaleEnabled(false);
        drag=new GestureDetector(context,new GestureDetector.SimpleOnGestureListener(){
            @Override public boolean onDown(MotionEvent e){return true;}
            @Override public boolean onDoubleTap(MotionEvent e){
                zoom(scale==1?2.5f:1,e.getX(),e.getY());return true;
            }
            @Override public boolean onScroll(MotionEvent e,MotionEvent next,float dx,float dy){
                if(!pinch.isInProgress()){x-=dx;y-=dy;invalidate();}
                return true;
            }
        });
    }
    private void zoom(float amount,float cx,float cy){
        float next=Math.max(1,Math.min(8,amount));
        float ratio=next/scale;
        x=x*ratio+(cx-getWidth()/2f)*(1-ratio);
        y=y*ratio+(cy-getHeight()/2f)*(1-ratio);
        scale=next;invalidate();
    }
    // Touch uses double-tap at the contact point. Accessibility click zooms about the center.
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    @Override public boolean onTouchEvent(MotionEvent event){
        pinch.onTouchEvent(event);drag.onTouchEvent(event);return true;
    }
    @Override public boolean performClick(){return super.performClick();}
    @Override protected void onDraw(Canvas canvas){
        float w=getWidth(),h=getHeight();
        float factor=scale*Math.min(w/image.getWidth(),h/image.getHeight());
        float width=image.getWidth()*factor,height=image.getHeight()*factor;
        float boundX=Math.max(0,(width-w)/2),boundY=Math.max(0,(height-h)/2);
        x=Math.max(-boundX,Math.min(boundX,x));
        y=Math.max(-boundY,Math.min(boundY,y));
        canvas.translate((w-width)/2+x,(h-height)/2+y);
        canvas.scale(factor,factor);
        canvas.drawBitmap(image,0,0,paint);
    }
}
