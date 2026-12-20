package io.github.robotou.ssh;

import android.annotation.SuppressLint;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;
import java.util.function.BiConsumer;
import static android.view.ViewGroup.LayoutParams.*;
import static io.github.robotou.ssh.NativeActivity.*;

/** Explicit physical keys, independent of the phone IME and SSH terminal. */
@SuppressLint("ViewConstructor") // Created with a report sink, never inflated from XML.
final class InputDeck extends HandedRow {
    private final BluetoothInputActivity a;
    private final BiConsumer<Integer,byte[]> emit;
    private final LinearLayout keyboard,rail,clicks;
    private final Pad pad;
    private int mods,held,buttons;
    private boolean fn,online;
    private static final int FN=-16;
    private static final int[] MOUSE_MASKS={1,4,2};
    private static final int[][] KEYS={
        {41,30,31,32,33,34,35,36,37,38,39,42},
        {43,20,26,8,21,23,28,24,12,18,19,49},
        {4,22,7,9,10,11,13,14,15,51,52,40},
        {-2,29,27,6,25,5,17,16,54,55,56,82},
        {FN,-1,-4,-8,44,45,46,80,81,79}
    };
    private static final int[][] EXTRA={
        {58,59,60,61,62,63,64,65,66,67,68,69},
        {43,20,26,8,21,23,28,24,12,18,19,42},
        {4,22,7,9,10,11,13,14,15,47,48,40},
        {-2,29,27,6,25,5,17,16,53,73,76,75},
        {FN,-1,-4,-8,44,41,74,77,78,57}
    };
    InputDeck(BluetoothInputActivity a,BiConsumer<Integer,byte[]> emit){
        super(a);this.a=a;this.emit=emit;
        // The button finger and the pointer finger belong to independent touch targets.
        setMotionEventSplittingEnabled(true);
        setPadding(a.dp(6),0,a.dp(6),a.dp(6));
        keyboard=column();
        addView(keyboard,new LayoutParams(0,MATCH_PARENT,66));
        rail=column();
        rail.setVisibility(GONE);
        addView(rail,new LayoutParams(0,MATCH_PARENT,12));
        LinearLayout pointer=column();
        pointer.setMotionEventSplittingEnabled(true);
        LayoutParams right=new LayoutParams(0,MATCH_PARENT,34);
        right.setMargins(a.dp(3),0,a.dp(3),0);
        addView(pointer,right);
        pad=new Pad();
        pointer.addView(pad,new LayoutParams(MATCH_PARENT,0,4));
        clicks=new LinearLayout(a);
        pointer.addView(clicks,new LayoutParams(MATCH_PARENT,0,1));
        int[] titles={R.string.bt_left,R.string.bt_middle,R.string.bt_right};
        for(LinearLayout group:new LinearLayout[]{rail,clicks}){
            group.setMotionEventSplittingEnabled(true);
            for(int i=0;i<titles.length;i++)mouseButton(group,titles[i],MOUSE_MASKS[i]);
        }
        render();
        setAlpha(0.56f);
    }
    private LinearLayout column(){
        LinearLayout box=new LinearLayout(a);box.setOrientation(VERTICAL);return box;
    }
    boolean toggle(){
        reset();
        boolean mouse=keyboard.getVisibility()==VISIBLE;
        keyboard.setVisibility(mouse?GONE:VISIBLE);
        clicks.setVisibility(mouse?GONE:VISIBLE);
        rail.setVisibility(mouse?VISIBLE:GONE);
        return mouse;
    }
    void online(boolean value){
        if(online==value)return;
        if(!value)reset();
        online=value;setAlpha(online?1f:0.56f);
    }
    void reset(){
        if(online){
            emit.accept(HidReports.KEYBOARD,new byte[8]);
            emit.accept(HidReports.MOUSE,new byte[4]);
        }
        mods=held=buttons=0;
        pad.cancelGesture();
        refreshButtons();
        refreshKeys();
    }
    private GradientDrawable surface(int color){
        GradientDrawable fill=new GradientDrawable();
        fill.setCornerRadius(a.dp(7));fill.setColor(color);return fill;
    }
    private Button tile(LinearLayout row,float weight){
        Button b=new Button(a,null,android.R.attr.borderlessButtonStyle);
        b.setAllCaps(false);b.setSingleLine();b.setHorizontallyScrolling(false);b.setMinWidth(0);b.setMinimumWidth(0);
        b.setMinHeight(0);b.setMinimumHeight(0);b.setPadding(a.dp(1),0,a.dp(1),0);
        b.setAutoSizeTextTypeUniformWithConfiguration(9,16,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        b.setTextColor(INK);b.setBackground(surface(CARD));
        LayoutParams params=row.getOrientation()==VERTICAL
                ?new LayoutParams(MATCH_PARENT,0,weight):new LayoutParams(0,MATCH_PARENT,weight);
        int gap=a.dp(2);params.setMargins(gap,gap,gap,gap);
        row.addView(b,params);return b;
    }
    private String label(int k){
        boolean shift=(mods&2)!=0;
        if(k>=4&&k<=29)return Character.toString((char)('A'+k-4));
        if(k>=30&&k<=39)return (shift?"!@#$%^&*()":"1234567890").substring(k-30,k-29);
        if(k>=58&&k<=69)return "F"+(k-57);
        return switch(k){
            case FN->"Fn";case -1->"Ctrl";case -2->"⇧";case -4->"Alt";case -8->"◆";
            case 40->"↵";case 41->"Esc";case 42->"⌫";case 43->"Tab";case 44->"␣";
            case 45->shift?"_":"-";case 46->shift?"+":"=";case 47->shift?"{":"[";
            case 48->shift?"}":"]";case 49->shift?"|":"\\";
            case 51->shift?":":";";case 52->shift?"\"":"'";case 53->shift?"~":"`";
            case 54->shift?"<":",";case 55->shift?">":".";case 56->shift?"?":"/";
            case 57->"Caps";case 73->"Ins";case 74->"Home";case 75->"PgUp";case 76->"Del";
            case 77->"End";case 78->"PgDn";case 79->"→";case 80->"←";case 81->"↓";case 82->"↑";
            default->throw new IllegalArgumentException();
        };
    }
    private void refreshKeys(){
        int[][] layout=fn?EXTRA:KEYS;
        for(int r=0;r<keyboard.getChildCount();r++){
            LinearLayout row=(LinearLayout)keyboard.getChildAt(r);
            for(int c=0;c<row.getChildCount();c++){
                Button b=(Button)row.getChildAt(c);
                int k=layout[r][c];
                boolean active=k==FN?fn:k<0?(mods & -k)!=0:k==held;
                b.setTag(k);
                String text=label(k);
                if(!text.contentEquals(b.getText()))b.setText(text);
                b.setTextColor(active?BG:k<0||k==40||k==41?GOLD:INK);
                ((GradientDrawable)b.getBackground()).setColor(active?GREEN:CARD);
            }
        }
    }
    private void press(int k){
        if(!online||held!=0)return;
        if(k==FN)fn=!fn;
        else if(k<0)mods^=-k;
        else{held=k;emit.accept(HidReports.KEYBOARD,HidReports.key(mods,k));}
        refreshKeys();
    }
    private void release(int k){
        if(k!=held||k<=0)return;
        held=mods=0;
        if(online)emit.accept(HidReports.KEYBOARD,new byte[8]);
        refreshKeys();
    }
    @SuppressLint("ClickableViewAccessibility")
    private void render(){
        for(int[] keys:KEYS){
            LinearLayout row=new LinearLayout(a);
            keyboard.addView(row,new LayoutParams(MATCH_PARENT,0,1));
            for(int key:keys){
                Button b=tile(row,key==44?3f:1f);
                if(key==-8)b.setContentDescription("Meta");
                b.setOnClickListener(v->{int k=(int)v.getTag();press(k);release(k);});
                b.setOnTouchListener((v,e)->{
                    int k=(int)v.getTag();
                    switch(e.getActionMasked()){
                        case MotionEvent.ACTION_DOWN->press(k);
                        case MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL->release(k);
                    }
                    return true;
                });
            }
        }
        refreshKeys();
    }
    private void move(int dx,int dy,int wheel){
        if(online)emit.accept(HidReports.MOUSE,HidReports.mouse(buttons|(pad.drag?1:0),dx,dy,wheel));
    }
    private void click(int mask){
        if(!online||buttons!=0||pad.drag)return;
        buttons|=mask;move(0,0,0);buttons&=~mask;move(0,0,0);
    }
    private void refreshButtons(){
        for(LinearLayout group:new LinearLayout[]{rail,clicks}){
            for(int i=0;i<group.getChildCount();i++){
                Button b=(Button)group.getChildAt(i);
                boolean pressed=(buttons&MOUSE_MASKS[i])!=0;
                b.setTextColor(pressed?BG:INK);
                ((GradientDrawable)b.getBackground()).setColor(pressed?GREEN:CARD);
            }
        }
    }
    @SuppressLint("ClickableViewAccessibility")
    private void mouseButton(LinearLayout row,int title,int mask){
        Button b=tile(row,1);b.setText(title);
        b.setOnClickListener(v->click(mask));
        b.setOnTouchListener((v,e)->{
            if(!online)return true;
            switch(e.getActionMasked()){
                case MotionEvent.ACTION_DOWN->{buttons|=mask;pad.suppressTap=true;pad.lastTap=0;}
                case MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL->buttons&=~mask;
                default->{return true;}
            }
            refreshButtons();move(0,0,0);return true;
        });
    }
    private final class Pad extends View {
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float density=getResources().getDisplayMetrics().density;
        private final int slop=ViewConfiguration.get(a).getScaledTouchSlop();
        private float x,y,x0,y0,rx,ry,wheel,lastX,lastY;
        private boolean two,moved,drag,finished,suppressTap;
        private long down,lastTap;
        Pad(){
            super(a);
            setContentDescription(a.getString(R.string.bt_pad));
            setBackground(surface(0xff192632));setClickable(true);
            setOnClickListener(v->click(1));
        }
        @Override protected void onDraw(Canvas canvas){
            paint.setColor(0xff415260);
            int step=a.dp(13);
            for(int i=step;i<getWidth()-step/2;i+=step)
                for(int j=step;j<getHeight()-step/2;j+=step)canvas.drawCircle(i,j,0.85f*density,paint);
            if(!finished&&down>0){
                paint.setColor(0x657de1bf);canvas.drawCircle(x,y,14*density,paint);
                paint.setColor(GREEN);canvas.drawCircle(x,y,4*density,paint);
            }
        }
        void cancelGesture(){finished=true;lastTap=0;drag=false;invalidate();}
        private void endDrag(){
            if(drag){drag=false;move(0,0,0);}
        }
        @Override public boolean performClick(){return super.performClick();}
        @Override public boolean onTouchEvent(MotionEvent e){
            if(!online)return true;
            float px=e.getX(),py=e.getY();
            long now=e.getEventTime();
            switch(e.getActionMasked()){
                case MotionEvent.ACTION_DOWN->{
                    two=moved=finished=false;down=now;rx=ry=wheel=0;
                    x=x0=px;y=y0=py;
                    suppressTap=buttons!=0;
                    drag=!suppressTap&&lastTap!=0&&now-lastTap<ViewConfiguration.getDoubleTapTimeout()
                            &&Math.hypot(x-lastX,y-lastY)<a.dp(32);
                    if(drag)move(0,0,0);
                    lastTap=0;
                }
                case MotionEvent.ACTION_POINTER_DOWN->{
                    if(e.getPointerCount()!=2||drag){endDrag();cancelGesture();return true;}
                    two=true;y=y0=(py+e.getY(1))/2;
                }
                case MotionEvent.ACTION_MOVE->{
                    if(finished)return true;
                    if(two&&e.getPointerCount()==2){
                        py=(py+e.getY(1))/2;
                        wheel+=(y-py)/(18*density);
                        if(Math.abs(py-y0)>slop)moved=true;
                        if(Math.abs(wheel)>=1){move(0,0,(int)wheel);wheel-=(int)wheel;}
                    }else if(!two){
                        if(Math.hypot(px-x0,py-y0)>slop)moved=true;
                        rx+=(px-x)*1.6f/density;ry+=(py-y)*1.6f/density;
                        if(moved&&((int)rx!=0||(int)ry!=0)){
                            move((int)rx,(int)ry,0);rx-=(int)rx;ry-=(int)ry;
                        }
                    }
                    x=px;y=py;
                }
                case MotionEvent.ACTION_POINTER_UP->{
                    if(two&&!suppressTap&&!finished&&!moved&&now-down<300)click(2);
                    endDrag();finished=true;
                }
                case MotionEvent.ACTION_UP->{
                    if(!suppressTap&&!finished&&!drag&&!moved&&!two&&now-down<300){
                        performClick();lastTap=now;lastX=px;lastY=py;
                    }
                    endDrag();finished=true;
                }
                case MotionEvent.ACTION_CANCEL->{endDrag();cancelGesture();}
            }
            invalidate();return true;
        }
    }
}
