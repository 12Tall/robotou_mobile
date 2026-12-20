package io.github.robotou.ssh;

import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.Button;
import java.util.function.IntConsumer;

/** Keep directional drags on the pad until the gesture ends. */
final class DirectionPad implements View.OnTouchListener {
    static final String[] LABELS={"←","↑","↓","→"};
    static final int[] CODES={KeyEvent.KEYCODE_DPAD_LEFT,KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,KeyEvent.KEYCODE_DPAD_RIGHT};
    private final IntConsumer send;
    static final int BOTTOM_SPACE_DP=24;
    private static final int REPEAT_MS=90;
    private final int step,slop;
    private long nextStep;
    private float x,y;
    private boolean active,moved;

    DirectionPad(NativeActivity a,IntConsumer send){
        step=a.dp(32);
        slop=ViewConfiguration.get(a).getScaledTouchSlop();
        this.send=send;
    }

    @Override public boolean onTouch(View view,MotionEvent event){
        Button button=(Button)view;
        if(event.getActionMasked()==MotionEvent.ACTION_DOWN && view.getParent()!=null)
            view.getParent().requestDisallowInterceptTouchEvent(true);
        switch(event.getActionMasked()){
            case MotionEvent.ACTION_DOWN -> {
                x=event.getX();y=event.getY();
                active=true;moved=false;nextStep=0;
                button.setPressed(true);
            }
            case MotionEvent.ACTION_MOVE,MotionEvent.ACTION_UP -> {
                if(!active)return true;
                float dx=event.getX()-x,dy=event.getY()-y;
                boolean horizontal=Math.abs(dx)>Math.abs(dy);
                float distance=Math.max(Math.abs(dx),Math.abs(dy));
                if(distance>slop)moved=true;
                if(distance>=step){
                    // Drop excess distance rather than replaying a fast swipe on release.
                    moved=true;x=event.getX();y=event.getY();
                    if(event.getEventTime()>=nextStep){
                        int i=horizontal?(dx<0?0:3):(dy<0?1:2);
                        nextStep=event.getEventTime()+REPEAT_MS;
                        if(button.getBackground() instanceof DirectionIcon icon)icon.point(i);
                        send.accept(CODES[i]);
                    }
                }
                if(event.getActionMasked()==MotionEvent.ACTION_UP){
                    reset(button);
                    if(!moved)button.performClick();
                }
            }
            case MotionEvent.ACTION_CANCEL,MotionEvent.ACTION_POINTER_DOWN -> reset(button);
        }
        return true;
    }
    private void reset(Button button){
        active=false;
        button.setPressed(false);
        if(button.getBackground() instanceof DirectionIcon icon)icon.point(-1);
    }
}
