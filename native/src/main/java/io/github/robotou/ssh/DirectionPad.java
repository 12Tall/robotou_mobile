package io.github.robotou.ssh;

import android.app.AlertDialog;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.Button;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import java.util.function.IntConsumer;

/** Keep directional drags on the pad until the gesture ends. */
final class DirectionPad implements View.OnTouchListener {
    private static final int[] CODES={KeyEvent.KEYCODE_DPAD_UP,KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_DOWN,KeyEvent.KEYCODE_DPAD_LEFT};
    private static final int[] LABELS={R.string.pad_up,R.string.pad_right,R.string.pad_down,R.string.pad_left};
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

    static void show(NativeActivity a,IntConsumer send){
        LinearLayout panel=new LinearLayout(a);
        panel.setGravity(Gravity.CENTER);
        int gap=a.dp(12);
        panel.setPadding(0,gap,0,gap);
        GridLayout grid=new GridLayout(a);
        // Physical directions stay the same in left-handed and RTL layouts.
        grid.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        panel.addView(grid);
        AlertDialog dialog=new HandedDialog(a).setView(panel).create();
        place(grid,a.button("×",dialog::dismiss),1,1,a.dp(64),a.getString(android.R.string.cancel));
        int[][] cells={{0,1},{1,2},{2,1},{1,0}};
        for(int i=0;i<CODES.length;i++){
            int code=CODES[i];
            Button key=a.button("",()->{dialog.dismiss();send.accept(code);});
            key.setBackground(new DirectionIcon(i));
            place(grid,key,cells[i][0],cells[i][1],a.dp(64),a.getString(LABELS[i]));
        }
        dialog.show();
    }
    private static void place(GridLayout grid,Button key,int row,int col,int size,String label){
        GridLayout.LayoutParams p=new GridLayout.LayoutParams(GridLayout.spec(row),GridLayout.spec(col));
        p.width=p.height=size;
        key.setContentDescription(label);
        grid.addView(key,p);
    }
    private static int direction(float dx,float dy){
        return Math.abs(dx)>Math.abs(dy)?(dx<0?3:1):(dy<0?0:2);
    }

    @Override public boolean onTouch(View view,MotionEvent event){
        Button button=(Button)view;
        if(event.getActionMasked()==MotionEvent.ACTION_DOWN && view.getParent()!=null)
            view.getParent().requestDisallowInterceptTouchEvent(true);
        switch(event.getActionMasked()){
            case MotionEvent.ACTION_DOWN -> {
                x=event.getX();y=event.getY();
                active=true;moved=false;nextStep=0;
                float dx=x-view.getWidth()/2f,dy=y-view.getHeight()/2f;
                if(button.getBackground() instanceof DirectionIcon icon)
                    icon.point(Math.max(Math.abs(dx),Math.abs(dy))>slop?direction(dx,dy):-1);
                button.setPressed(true);
            }
            case MotionEvent.ACTION_MOVE,MotionEvent.ACTION_UP -> {
                if(!active)return true;
                float dx=event.getX()-x,dy=event.getY()-y;
                float distance=Math.max(Math.abs(dx),Math.abs(dy));
                if(distance>slop){
                    moved=true;
                    if(button.getBackground() instanceof DirectionIcon icon)icon.point(direction(dx,dy));
                }
                if(distance>=step){
                    // Drop excess distance rather than replaying a fast swipe on release.
                    moved=true;x=event.getX();y=event.getY();
                    if(event.getEventTime()>=nextStep){
                        nextStep=event.getEventTime()+REPEAT_MS;
                        send.accept(CODES[direction(dx,dy)]);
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
