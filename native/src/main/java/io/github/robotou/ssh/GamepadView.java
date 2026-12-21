package io.github.robotou.ssh;

import android.annotation.SuppressLint;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;
import java.util.function.BiConsumer;
import static android.view.ViewGroup.LayoutParams.*;
import static io.github.robotou.ssh.NativeActivity.*;

/** Two independent sticks and sixteen buttons, including four digital directions. */
@SuppressLint({"ViewConstructor","ClickableViewAccessibility"})
final class GamepadView extends HandedRow {
    private final BluetoothInputActivity a;
    private final BiConsumer<Integer,byte[]> emit;
    private final Runnable feedback;
    private final Button[] buttons=new Button[16];
    private final int[] axes=new int[4];
    private final Stick[] sticks=new Stick[2];
    private int mask;
    private boolean online;

    GamepadView(BluetoothInputActivity context,BiConsumer<Integer,byte[]> sink,Runnable feedback){
        super(context);a=context;emit=sink;this.feedback=feedback;
        setPadding(a.dp(8),0,a.dp(8),a.dp(8));
        setMotionEventSplittingEnabled(true);
        for(int side=0;side<2;side++){
            LinearLayout half=group(this,VERTICAL,1);
            LinearLayout top=group(half,HORIZONTAL,1);
            String prefix=side==0?"L":"R";
            button(top,4+side,prefix+"1");
            button(top,6+side,prefix+"2");
            button(top,10+side,prefix+"3");
            button(top,8+side,side==0?"Select":"Start");
            LinearLayout area=group(half,HORIZONTAL,4);
            LinearLayout diamond=group(area,VERTICAL,1);
            LinearLayout up=group(diamond,HORIZONTAL,1);
            LinearLayout mid=group(diamond,HORIZONTAL,1);
            LinearLayout down=group(diamond,HORIZONTAL,1);
            up.addView(new Space(a),weight(up,0.57f));
            down.addView(new Space(a),weight(down,0.57f));
            button(up,side==0?12:3,side==0?"↑":"Y");
            button(mid,side==0?14:2,side==0?"←":"X");
            button(mid,side==0?15:1,side==0?"→":"B");
            button(down,side==0?13:0,side==0?"↓":"A");
            up.addView(new Space(a),weight(up,0.57f));
            down.addView(new Space(a),weight(down,0.57f));
            sticks[side]=new Stick(side*2,prefix);
            area.addView(sticks[side],side==0?0:1,weight(area,1.2f));
        }
        setAlpha(0.56f);
    }
    private LayoutParams weight(LinearLayout parent,float w){
        return parent.getOrientation()==VERTICAL?new LayoutParams(MATCH_PARENT,0,w):new LayoutParams(0,MATCH_PARENT,w);
    }
    private LinearLayout group(LinearLayout parent,int dir,float w){
        // Swap the sticks and shoulders with their groups, never the directions or ABXY.
        LinearLayout box=dir==HORIZONTAL&&parent.getParent()==this?new HandedRow(a):new LinearLayout(a);
        box.setOrientation(dir);box.setMotionEventSplittingEnabled(true);
        parent.addView(box,weight(parent,w));
        return box;
    }
    private void button(LinearLayout parent,int bit,String name){
        Button b=buttons[bit]=new Button(a,null,android.R.attr.borderlessButtonStyle);
        GradientDrawable fill=new GradientDrawable();
        fill.setColor(palette.card);fill.setCornerRadius(a.dp(14));
        b.setBackground(fill);b.setText(name);b.setTextColor(bit<4?palette.highlight:palette.ink);
        b.setAllCaps(false);b.setPadding(0,0,0,0);
        b.setAutoSizeTextTypeUniformWithConfiguration(10,19,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        LayoutParams p=weight(parent,1);int gap=a.dp(3);p.setMargins(gap,gap,gap,gap);
        parent.addView(b,p);
        b.setOnClickListener(v->{press(bit,true);press(bit,false);});
        b.setOnTouchListener((v,e)->{
            switch(e.getActionMasked()){
                case MotionEvent.ACTION_DOWN->press(bit,true);
                case MotionEvent.ACTION_CANCEL,MotionEvent.ACTION_UP->press(bit,false);
            }
            return true;
        });
    }
    private void press(int bit,boolean down){
        if(!online)return;
        mask=down?mask|(1<<bit):mask&~(1<<bit);
        highlight(bit,down);send();
        if(down)feedback.run();
    }
    private void highlight(int bit,boolean down){
        ((GradientDrawable)buttons[bit].getBackground()).setColor(down?palette.highlight:palette.card);
        buttons[bit].setTextColor(down?palette.bg:bit<4?palette.highlight:palette.ink);
    }
    void online(boolean value){
        if(online==value)return;
        if(!value)reset();
        online=value;setAlpha(value?1f:0.56f);
    }
    void reset(){
        mask=0;
        for(int i=0;i<buttons.length;i++)highlight(i,false);
        java.util.Arrays.fill(axes,0);
        for(Stick stick:sticks){stick.pointer=-1;stick.invalidate();}
        send();
    }
    private void send(){
        if(online)emit.accept(HidReports.GAMEPAD,HidReports.gamepad(mask,axes[0],axes[1],axes[2],axes[3]));
    }
    private final class Stick extends View {
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int index;
        private int pointer=-1;
        Stick(int index,String label){
            super(a);this.index=index;setContentDescription(label);
        }
        private float radius(){return Math.max(1,Math.min(getWidth(),getHeight())*0.32f);}
        @Override protected void onDraw(Canvas c){
            float x=getWidth()/2f,y=getHeight()/2f,r=radius();
            paint.setColor(palette.card);c.drawCircle(x,y,r*1.38f,paint);
            paint.setColor(palette.grid);
            c.drawLine(x-r,y,x+r,y,paint);c.drawLine(x,y-r,x,y+r,paint);
            paint.setColor(pointer<0?palette.mute:palette.highlight);
            c.drawCircle(x+axes[index]*r/127,y+axes[index+1]*r/127,r*0.38f,paint);
        }
        @Override public boolean onTouchEvent(MotionEvent e){
            if(!online)return true;
            int action=e.getActionMasked();
            if(action==MotionEvent.ACTION_DOWN)pointer=e.getPointerId(0);
            if(pointer<0)return true;
            int i=e.findPointerIndex(pointer);
            int x=0,y=0;
            if(action==MotionEvent.ACTION_CANCEL||action==MotionEvent.ACTION_UP||i<0||
                    (action==MotionEvent.ACTION_POINTER_UP&&i==e.getActionIndex()))pointer=-1;
            else{
                float dx=(e.getX(i)-getWidth()/2f)/radius(),dy=(e.getY(i)-getHeight()/2f)/radius();
                double len=Math.hypot(dx,dy);
                if(len>0.09){
                    x=(int)Math.round(127*dx/Math.max(1,len));
                    y=(int)Math.round(127*dy/Math.max(1,len));
                }
            }
            if(x!=axes[index]||y!=axes[index+1]){
                axes[index]=x;axes[index+1]=y;send();
            }
            invalidate();return true;
        }
    }
}
