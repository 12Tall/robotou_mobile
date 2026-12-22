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
final class DirectionPad implements View.OnTouchListener, Runnable, View.OnAttachStateChangeListener {
    private static final int[] CODES={KeyEvent.KEYCODE_DPAD_UP,KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_DOWN,KeyEvent.KEYCODE_DPAD_LEFT};
    private static final int[] LABELS={R.string.pad_up,R.string.pad_right,R.string.pad_down,R.string.pad_left};
    private final IntConsumer send;
    static final int BOTTOM_SPACE_DP=24;
    private static final int REPEAT_MS=90;
    private final int step,slop;
    private long nextStep;
    private float x,y;
    private boolean moved,repeated;
    private Button held;
    private int target=-1;
    private final int fixed;
    private final Runnable dismiss;

    DirectionPad(NativeActivity a,IntConsumer send){
        this(a,send,-1,null);
    }
    private DirectionPad(NativeActivity a,IntConsumer send,int fixed,Runnable dismiss){
        this.fixed=fixed;
        this.dismiss=dismiss;
        step=a.dp(32);
        slop=ViewConfiguration.get(a).getScaledTouchSlop();
        this.send=send;
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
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
            key.setOnTouchListener(new DirectionPad(a,send,i,dialog::dismiss));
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

    private void aim(int index){
        if(target==index)return;
        held.removeCallbacks(this);
        target=index;
        if(held.getBackground() instanceof DirectionIcon icon)icon.point(index);
        if(index>=0)held.postDelayed(this,ViewConfiguration.getLongPressTimeout());
    }
    @Override public void run(){
        if(held==null)return;
        if(!held.isShown()||!held.hasWindowFocus()||!held.isEnabled()){reset();return;}
        repeated=true;
        long now=android.os.SystemClock.uptimeMillis();
        if(now>=nextStep){
            nextStep=now+REPEAT_MS;
            send.accept(CODES[target]);
        }
        if(held!=null)held.postDelayed(this,REPEAT_MS);
    }
    @Override public boolean onTouch(View view,MotionEvent event){
        Button button=(Button)view;
        int action=event.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN){
            reset();
            if(view.getParent()!=null)view.getParent().requestDisallowInterceptTouchEvent(true);
            held=button;
            button.addOnAttachStateChangeListener(this);
            button.setPressed(true);
            x=event.getX();y=event.getY();
            repeated=moved=false;nextStep=0;
            float dx=x-view.getWidth()/2f,dy=y-view.getHeight()/2f;
            aim(fixed>=0?fixed:Math.max(Math.abs(dx),Math.abs(dy))>slop?direction(dx,dy):-1);
            return true;
        }
        if(held==null)return true;
        if(action==MotionEvent.ACTION_CANCEL||action==MotionEvent.ACTION_POINTER_DOWN){
            reset();return true;
        }
        if(action!=MotionEvent.ACTION_MOVE&&action!=MotionEvent.ACTION_UP)return true;
        if(fixed>=0){
            if(event.getX() < -slop || event.getX() > view.getWidth()+slop ||
                    event.getY() < -slop || event.getY() > view.getHeight()+slop){
                reset();return true;
            }
        }else{
            float dx=event.getX()-x,dy=event.getY()-y;
            float distance=Math.max(Math.abs(dx),Math.abs(dy));
            if(distance>slop||distance>=step){
                moved=true;
                aim(direction(dx,dy));
            }
            if(distance>=step){
                // Drop excess distance rather than replaying a fast swipe on release.
                x=event.getX();y=event.getY();
                if(event.getEventTime()>=nextStep){
                    nextStep=event.getEventTime()+REPEAT_MS;
                    send.accept(CODES[target]);
                }
            }
        }
        if(action==MotionEvent.ACTION_UP){
            reset();
            if(!moved&&!repeated)button.performClick();
            else if(dismiss!=null)dismiss.run();
        }
        return true;
    }
    private void reset(){
        if(held==null)return;
        held.removeCallbacks(this);
        held.removeOnAttachStateChangeListener(this);
        held.setPressed(false);
        if(held.getBackground() instanceof DirectionIcon icon)icon.point(-1);
        held=null;
        target=-1;
    }
    @Override public void onViewDetachedFromWindow(View v){reset();}
    @Override public void onViewAttachedToWindow(View v){}
}
