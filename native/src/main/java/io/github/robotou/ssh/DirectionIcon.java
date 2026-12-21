package io.github.robotou.ssh;

import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.util.StateSet;

/** The compact pad and its expanded keys share the same clockwise orientation. */
final class DirectionIcon extends Drawable {
    private static final int[] PRESSED={android.R.attr.state_pressed},FOCUSED={android.R.attr.state_focused};
    private final Paint ink=new Paint(Paint.ANTI_ALIAS_FLAG),light=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path arrow=new Path();
    private final int key;
    private int direction=-1;
    private boolean pressed,focused;
    DirectionIcon(){this(-1);}
    DirectionIcon(int key){
        this.key=key;
        light.setShader(new RadialGradient(0,0,18,(NativeActivity.palette.highlight&0xffffff)|0x98000000,NativeActivity.palette.highlight&0xffffff,Shader.TileMode.CLAMP));
        ink.setStrokeCap(Paint.Cap.ROUND);
        ink.setStrokeJoin(Paint.Join.ROUND);
        if(key<0){
            arrow.moveTo(-3.5f,-10);arrow.lineTo(0,-13.5f);arrow.lineTo(3.5f,-10);
        }else{
            arrow.moveTo(-8,-1);arrow.lineTo(0,-9);arrow.lineTo(8,-1);
            arrow.moveTo(0,-9);arrow.lineTo(0,9);
        }
    }
    void point(int index){
        if(direction==index)return;
        direction=index;invalidateSelf();
    }
    @Override public boolean isStateful(){return true;}
    @Override protected boolean onStateChange(int[] state){
        boolean down=StateSet.stateSetMatches(PRESSED,state),focus=StateSet.stateSetMatches(FOCUSED,state);
        if(pressed==down && focused==focus)return false;
        pressed=down;focused=focus;invalidateSelf();return true;
    }
    @Override public void draw(Canvas c){
        Rect b=getBounds();
        float scale=Math.min(b.width(),b.height())/48f;
        c.save();c.translate(b.exactCenterX(),b.exactCenterY());c.scale(scale,scale);
        ink.setStyle(Paint.Style.FILL);ink.setColor(focused?NativeActivity.palette.grid:NativeActivity.palette.special);
        c.drawRoundRect(-20,-20,20,20,13,13,ink);
        int active=key<0?direction:key;
        if(pressed){
            c.save();
            if(active>=0){c.rotate(active*90);c.translate(0,-10);}
            c.drawCircle(0,0,18,light);
            c.restore();
        }
        if(key<0){
            ink.setColor(NativeActivity.palette.highlight);c.drawCircle(0,0,pressed?4:3.2f,ink);
        }
        ink.setStyle(Paint.Style.STROKE);ink.setStrokeWidth(2.1f);
        for(int i=0;i<4;i++){
            if(key<0||key==i){
                ink.setColor(!pressed||active<0?NativeActivity.palette.ink:active==i?NativeActivity.palette.highlight:NativeActivity.palette.mute);
                c.drawPath(arrow,ink);
            }
            c.rotate(90);
        }
        c.restore();
    }
    @Override public void setAlpha(int alpha){ink.setAlpha(alpha);}
    @Override public void setColorFilter(ColorFilter filter){ink.setColorFilter(filter);}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
}
