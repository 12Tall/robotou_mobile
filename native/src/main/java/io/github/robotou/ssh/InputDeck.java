package io.github.robotou.ssh;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.os.SystemClock;
import android.view.*;
import android.widget.*;
import java.util.function.BiConsumer;
import static android.view.ViewGroup.LayoutParams.*;
import static io.github.robotou.ssh.NativeActivity.*;
import static io.github.robotou.ssh.HidKeyboard.FN;

/** Explicit physical keys, independent of the phone IME and SSH terminal. */
@SuppressLint("ViewConstructor") // Created with a report sink, never inflated from XML.
final class InputDeck extends HandedRow {
    private final BluetoothInputActivity a;
    private final BiConsumer<Integer,byte[]> emit;
    private final Runnable feedback;
    private final LinearLayout keyboard,rail;
    private final Pad pad;
    private LinearLayout mirrorRail;
    private final HidKeyboard keys=new HidKeyboard();
    final HoldPointer pointer=new HoldPointer();
    private int buttons;
    private final ScrollWheel middleWheel=new ScrollWheel();
    private boolean middlePending,middleScrolling;
    private float middleY;
    private final boolean bluetoothMouse;
    private boolean online,caps,touchpad;
    private int[][] layout;
    private static final String KEYCAPS="keycaps";
    private Keycaps keycaps;
    Keycaps keycaps(){return keycaps;}
    void keycaps(Keycaps next){
        if(next==keycaps)return;
        reset();
        keycaps=next;
        a.getSharedPreferences("library",Context.MODE_PRIVATE).edit().putString(KEYCAPS,next.name()).apply();
        bindKeys();
    }
    private static final int[] MOUSE_MASKS={1,4,2};
    // The base layer sets the physical key widths. Zero reserves space beside the up arrow.
    private static final int[] NAV={41,70,71,72,73,76,74,77,75,78};
    private static final int[] BOTTOM={-1,FN,-8,-4,44,-64,-16,80,81,79};
    private static final int[][] KEYS={
        NAV,
        {53,30,31,32,33,34,35,36,37,38,39,45,46,42},
        {43,20,26,8,21,23,28,24,12,18,19,47,48,49},
        {HidKeyboard.CAPS,4,22,7,9,10,11,13,14,15,51,52,40},
        {-2,100,29,27,6,25,5,17,16,54,55,56,0,82,0},
        BOTTOM
    };
    private static final int[][] EXTRA={
        NAV,
        {58,59,60,61,62,63,64,65,66,67,68,69,101,42},
        {43,20,26,8,21,23,28,95,96,97,83,84,85,86},
        {HidKeyboard.CAPS,4,22,7,9,10,11,92,93,94,87,88,40},
        {-2,100,29,27,6,25,5,17,89,90,91,99,0,82,0},
        {-1,FN,-128,-4,44,98,-32,80,81,79}
    };
    private static final int[][] SYMBOLS={
        NAV,
        symbols(0,"~!@#$%^&*()_+",42),
        symbols(43,"`[]{}\\|-=:;\"'",0),
        symbols(HidKeyboard.CAPS,",./<>?",40),
        {-2,100,30,31,32,33,34,35,36,37,38,39,0,82,0},
        BOTTOM
    };
    private static int[] symbols(int first,String text,int last){
        int[] row=new int[text.length()+(first==0?0:1)+(last==0?0:1)];
        int at=0;
        if(first!=0)row[at++]=first;
        for(int i=0;i<text.length();i++)row[at++]=HidKeyboard.encode(text.charAt(i));
        if(last!=0)row[at]=last;
        return row;
    }
    private static float width(int key){
        return switch(key){
            case 40 -> 2.25f;
            case 42 -> 2f;
            case 43,49 -> 1.5f;
            case HidKeyboard.CAPS -> 1.75f;
            case -2 -> 2.25f;
            // Both lower rows have 12.25 units before the three arrow columns.
            case 44 -> 4.25f;
            case -1,-8,-64,-16 -> 1.375f;
            case -4,FN,0,79,80,81,82 -> 1.25f;
            default -> 1f;
        };
    }
    InputDeck(BluetoothInputActivity a,BiConsumer<Integer,byte[]> emit,Runnable feedback){
        super(a);this.a=a;this.emit=emit;this.feedback=feedback;
        // The button finger and the pointer finger belong to independent touch targets.
        setMotionEventSplittingEnabled(true);
        setPadding(a.dp(6),0,a.dp(6),a.dp(6));
        bluetoothMouse=!a.getIntent().getBooleanExtra("usbHid",false)&&!a.getIntent().getBooleanExtra("network",false);
        rail=mouseColumn();
        addView(rail,new LayoutParams(0,MATCH_PARENT,9));
        keyboard=column();
        addView(keyboard,new LayoutParams(0,MATCH_PARENT,66));
        pad=new Pad();
        LayoutParams right=new LayoutParams(0,MATCH_PARENT,25);
        right.setMargins(a.dp(3),a.dp(2),a.dp(3),a.dp(2));
        addView(pad,right);
        keycaps=Keycaps.saved(a.getSharedPreferences("library",Context.MODE_PRIVATE).getString(KEYCAPS,""));
        layout=KEYS;
        render();
        setAlpha(0.56f);
    }
    private LinearLayout column(){
        LinearLayout box=new LinearLayout(a);box.setOrientation(VERTICAL);return box;
    }
    void symbols(boolean show){
        layout=show?SYMBOLS:KEYS;
        bindKeys();
    }
    void online(boolean value){
        if(online==value)return;
        if(!value){caps=false;reset();}
        online=value;setAlpha(online?1f:0.56f);
    }
    boolean shortcut(int chord){
        if(!bluetoothMouse||!online||!QuickKeys.valid(chord))return false;
        emit.accept(HidReports.KEYBOARD,HidReports.key(chord>>8,chord&255));
        emit.accept(HidReports.KEYBOARD,new byte[8]);
        feedback.run();
        return true;
    }
    void leds(int value){
        boolean locked=online&&(value&HidKeyboard.CAPS_LED)!=0;
        if(caps==locked)return;
        caps=locked;
        refreshKeys();
    }
    void reset(){
        if(online){
            emit.accept(HidReports.KEYBOARD,new byte[8]);
            emit.accept(HidReports.MOUSE,new byte[4]);
        }
        keys.reset();buttons=0;middlePending=middleScrolling=false;middleWheel.reset();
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
        b.setTextColor(palette.ink);b.setBackground(surface(palette.card));
        LayoutParams params=row.getOrientation()==VERTICAL
                ?new LayoutParams(MATCH_PARENT,0,weight):new LayoutParams(0,MATCH_PARENT,weight);
        int gap=a.dp(2);params.setMargins(gap,gap,gap,gap);
        row.addView(b,params);return b;
    }
    private void bindKeys(){
        for(int r=0;r<keyboard.getChildCount();r++){
            LinearLayout row=(LinearLayout)keyboard.getChildAt(r);
            for(int c=0;c<row.getChildCount();c++){
                if(!(row.getChildAt(c) instanceof Button b))continue;
                if(c>=layout[r].length){
                    b.setVisibility(GONE);b.setTag(null);continue;
                }
                int k=layout[r][c];
                boolean iso=layout==KEYS&&keycaps.iso();
                if(k==100&&!iso){b.setVisibility(GONE);b.setTag(null);continue;}
                b.setVisibility(VISIBLE);
                b.setTag(k);
                b.setContentDescription(switch(k){
                    case HidKeyboard.CAPS -> "Caps Lock";
                    case 88 -> "Num Enter";
                    case 101 -> "Menu";
                    default -> null;
                });
                LayoutParams params=(LayoutParams)b.getLayoutParams();
                // Six punctuation keys take the same span as the eleven home-row keys.
                if(layout==SYMBOLS&&r==3)params.weight=c==0||k==40?width(k):11f/6f;
                else if(k==-2&&iso)params.weight=width(-2)-width(100);
                else params.weight=width(KEYS[r][c]);
                b.setLayoutParams(params);
            }
        }
        refreshKeys();
    }
    private void refreshKeys(){
        for(int r=0;r<keyboard.getChildCount();r++){
            LinearLayout row=(LinearLayout)keyboard.getChildAt(r);
            for(int c=0;c<layout[r].length;c++){
                int k=layout[r][c];
                if(k==0||k==100&&(layout!=KEYS||!keycaps.iso()))continue;
                Button b=(Button)row.getChildAt(c);
                boolean lock=k==HidKeyboard.CAPS;
                boolean active=k==FN?layout==EXTRA:lock?caps:keys.active(k);
                b.setSelected(active);
                String text=keycaps.label(k,layout!=SYMBOLS&&keys.shift(),caps,layout==SYMBOLS);
                if(!text.contentEquals(b.getText()))b.setText(text);
                b.setTextColor(active?palette.bg:lock||k<0||k==40||k==41?palette.accent:palette.ink);
                boolean special=r==0||k<0||lock||(k>=40&&k<=43)||(k>=79&&k<=82);
                GradientDrawable fill=(GradientDrawable)((InsetDrawable)b.getBackground()).getDrawable();
                fill.setColor(active?(lock?palette.accent:palette.highlight):
                        k==40?palette.enter:special?palette.special:palette.card);
            }
        }
    }
    private void press(int k){
        if(k==FN){
            reset();
            layout=layout==EXTRA?KEYS:EXTRA;
            bindKeys();
        }else{
            if(!online||!keys.down(k))return;
            emit.accept(HidReports.KEYBOARD,keys.report());
            refreshKeys();
        }
        if(online)feedback.run();
    }
    private void release(int k,boolean tap){
        if(!keys.up(k,tap))return;
        if(online)emit.accept(HidReports.KEYBOARD,keys.report());
        refreshKeys();
    }
    @SuppressLint("ClickableViewAccessibility")
    private void render(){
        for(int[] keys:KEYS){
            LinearLayout row=new LinearLayout(a);
            keyboard.addView(row,new LayoutParams(MATCH_PARENT,0,keys==NAV?0.85f:1f));
            for(int key:keys){
                if(key==0){
                    row.addView(new Space(a),new LayoutParams(0,MATCH_PARENT,width(key)));
                    continue;
                }
                Button b=tile(row,width(key));
                if(keys==NAV||key<0)b.setAutoSizeTextTypeUniformWithConfiguration(8,13,1,android.util.TypedValue.COMPLEX_UNIT_SP);
                if(key>=79&&key<=82){
                    b.setTypeface(Typeface.DEFAULT_BOLD);
                    b.setAutoSizeTextTypeUniformWithConfiguration(12,22,1,android.util.TypedValue.COMPLEX_UNIT_SP);
                }
                // Keep the weight grid independent of key count and visual gaps.
                LayoutParams params=(LayoutParams)b.getLayoutParams();
                params.setMargins(0,0,0,0);
                int gap=a.dp(1);
                int group=key==70||key==73||key==74?a.dp(5):gap;
                b.setBackground(new InsetDrawable(surface(palette.card),group,gap,gap,gap));
                b.setPadding(group,0,gap,0);

                b.setOnClickListener(v->{int k=(int)v.getTag();press(k);release(k,true);});
                b.setOnTouchListener((v,e)->{
                    if(!(v.getTag() instanceof Integer k))return true;
                    switch(e.getActionMasked()){
                        case MotionEvent.ACTION_DOWN->press(k);
                        case MotionEvent.ACTION_UP->release(k,e.getEventTime()-e.getDownTime()<ViewConfiguration.getLongPressTimeout());
                        case MotionEvent.ACTION_CANCEL->reset();
                    }
                    return true;
                });
            }
        }
        bindKeys();
    }
    private void move(int dx,int dy,int wheel){
        if(online)emit.accept(HidReports.MOUSE,HidReports.mouse(buttons|(pad.drag?1:0),dx,dy,wheel));
    }
    private void click(int mask){
        if(!online||buttons!=0||pad.drag)return;
        buttons|=mask;move(0,0,0);buttons&=~mask;move(0,0,0);
        feedback.run();
    }
    private LinearLayout mouseColumn(){
        LinearLayout column=column();
        column.setMotionEventSplittingEnabled(true);
        int[] titles={R.string.bt_left,R.string.bt_middle,R.string.bt_right};
        for(int i=0;i<titles.length;i++)mouseButton(column,titles[i],MOUSE_MASKS[i]);
        return column;
    }
    LinearLayout mirrorButtons(){
        if(mirrorRail==null)mirrorRail=mouseColumn();
        return mirrorRail;
    }
    boolean pointer(MotionEvent event){return pad.onTouchEvent(event);}
    boolean touchpad(){return touchpad;}
    void touchpad(boolean enabled){
        if(touchpad==enabled)return;
        reset();
        touchpad=enabled;
    }
    void keyboardOnly(boolean value){
        reset();symbols(false);
        rail.setVisibility(value?GONE:VISIBLE);
        pad.setVisibility(value?GONE:VISIBLE);
    }
    private void refreshButtons(){
        refreshButtons(rail);
        if(mirrorRail!=null)refreshButtons(mirrorRail);
    }
    private void refreshButtons(LinearLayout column){
        for(int i=0;i<column.getChildCount();i++){
            Button b=(Button)column.getChildAt(i);
            boolean pressed=(buttons&MOUSE_MASKS[i])!=0||i==1&&(middlePending||middleScrolling);
            b.setTextColor(pressed?palette.bg:palette.ink);
            ((GradientDrawable)b.getBackground()).setColor(pressed?palette.highlight:palette.card);
        }
    }
    // Do not press the host middle button until we know this is a click
    // or a chord with the pad. A press alone activates autoscroll in browsers.
    private void holdMiddle(){
        if(!middlePending)return;
        middlePending=false;
        buttons|=4;
        move(0,0,0);
    }
    private void middleMotion(float y){
        if(!middlePending&&!middleScrolling)return;
        int ticks=middleWheel.step((middleY-y)/getResources().getDisplayMetrics().density);
        middleY=y;
        if(ticks==0)return;
        middlePending=false;middleScrolling=true;
        move(0,0,ticks);
    }
    private void middleTouch(MotionEvent e){
        int action=e.getActionMasked();
        switch(action){
            case MotionEvent.ACTION_DOWN->{
                middlePending=true;middleScrolling=false;middleWheel.reset();middleY=e.getY();
                pad.suppressTap=true;pad.lastTap=0;
                if(pad.fingerDown)holdMiddle();
                feedback.run();
            }
            case MotionEvent.ACTION_MOVE,MotionEvent.ACTION_UP->{
                for(int i=0;i<e.getHistorySize();i++)middleMotion(e.getHistoricalY(i));
                middleMotion(e.getY());
                if(action==MotionEvent.ACTION_MOVE)return;
                holdMiddle();
            }
            case MotionEvent.ACTION_CANCEL,MotionEvent.ACTION_POINTER_DOWN->{}
            default->{return;}
        }
        if(action!=MotionEvent.ACTION_DOWN){
            middlePending=middleScrolling=false;
            if((buttons&4)!=0){buttons&=~4;move(0,0,0);}
        }
        refreshButtons();
    }
    @SuppressLint("ClickableViewAccessibility")
    private void mouseButton(LinearLayout row,int title,int mask){
        Button b=tile(row,1);b.setText(title);
        b.setOnClickListener(v->click(mask));
        b.setOnTouchListener((v,e)->{
            if(!online)return true;
            if(bluetoothMouse&&mask==4){middleTouch(e);return true;}
            switch(e.getActionMasked()){
                case MotionEvent.ACTION_DOWN->{buttons|=mask;pad.suppressTap=true;pad.lastTap=0;}
                case MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL->buttons&=~mask;
                default->{return true;}
            }
            refreshButtons();move(0,0,0);
            if(e.getActionMasked()==MotionEvent.ACTION_DOWN)feedback.run();
            return true;
        });
    }
    private final class Pad extends View {
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint grid=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float density=getResources().getDisplayMetrics().density;
        private final int slop=ViewConfiguration.get(a).getScaledTouchSlop();
        private float x,y,x0,y0,rx,ry,lastX,lastY;
        private final ScrollWheel wheel=new ScrollWheel();
        private boolean two,moved,drag,finished,suppressTap,joystick,fingerDown;
        private long down,lastTap;
        private final Runnable repeat=new Runnable(){
            @Override public void run(){
                if(!online||!joystick||!pointer.moving())return;
                pointer.advance(SystemClock.uptimeMillis());
                int dx=pointer.takeX(),dy=pointer.takeY();
                if(dx!=0||dy!=0)move(dx,dy,0);
                if(joystick)postDelayed(this,16);
            }
        };
        private void stopJoystick(){
            removeCallbacks(repeat);
            joystick=false;pointer.stop();
        }
        Pad(){
            super(a);
            setContentDescription(a.getString(R.string.bt_pad));
            setBackground(surface(palette.pad));setClickable(true);
            int step=a.dp(13);
            Bitmap dot=Bitmap.createBitmap(step,step,Bitmap.Config.ARGB_8888);
            paint.setColor(palette.grid);
            new Canvas(dot).drawCircle(step/2f,step/2f,0.85f*density,paint);
            grid.setShader(new BitmapShader(dot,Shader.TileMode.REPEAT,Shader.TileMode.REPEAT));
            setOnClickListener(v->click(1));
        }
        @Override protected void onDraw(Canvas canvas){
            canvas.drawRect(0,0,getWidth(),getHeight(),grid);
            if(!finished&&down>0){
                if(joystick){
                    paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(1.5f*density);
                    paint.setColor((palette.highlight&0xffffff)|0x88000000);
                    canvas.drawCircle(x0,y0,HoldPointer.FULL_SPEED*density,paint);
                    paint.setColor(palette.highlight);
                    canvas.drawCircle(x0,y0,HoldPointer.DEAD_ZONE*density,paint);
                    canvas.drawLine(x0,y0,x,y,paint);
                    paint.setStyle(Paint.Style.FILL);
                }
                paint.setColor((palette.highlight&0xffffff)|0x65000000);canvas.drawCircle(x,y,14*density,paint);
                paint.setColor(palette.highlight);canvas.drawCircle(x,y,4*density,paint);
            }
        }
        @Override protected void onDetachedFromWindow(){cancelGesture();super.onDetachedFromWindow();}
        void cancelGesture(){
            fingerDown=false;stopJoystick();finished=true;lastTap=0;drag=false;invalidate();}
        private void endDrag(){
            if(drag){drag=false;move(0,0,0);}
        }
        private void trace(float px,float py){
            if(drag||buttons!=0||Math.hypot(px-x0,py-y0)>slop)moved=true;
            rx+=(px-x)*1.6f/density;ry+=(py-y)*1.6f/density;
            x=px;y=py;
            int dx=(int)rx,dy=(int)ry;
            if(moved&&(dx!=0||dy!=0)){
                rx-=dx;ry-=dy;
                move(dx,dy,0);
            }
        }
        @Override public boolean performClick(){return super.performClick();}
        @Override public boolean onTouchEvent(MotionEvent e){
            if(!online)return true;
            float px=e.getX(),py=e.getY();
            long now=e.getEventTime();
            switch(e.getActionMasked()){
                case MotionEvent.ACTION_DOWN->{
                    stopJoystick();
                    fingerDown=true;holdMiddle();
                    two=moved=finished=false;down=now;rx=ry=0;wheel.reset();
                    x=x0=px;y=y0=py;
                    suppressTap=buttons!=0||middleScrolling;
                    drag=!suppressTap&&lastTap!=0&&now-lastTap<ViewConfiguration.getDoubleTapTimeout()
                            &&Math.hypot(x-lastX,y-lastY)<a.dp(32);
                    if(drag){move(0,0,0);feedback.run();}
                    // MirrorPanel routes its image through the hidden pad as a relative pointer.
                    joystick=!touchpad&&getVisibility()==VISIBLE;
                    lastTap=0;
                }
                case MotionEvent.ACTION_POINTER_DOWN->{
                    if(finished)return true;
                    stopJoystick();
                    if(e.getPointerCount()!=2||drag){endDrag();cancelGesture();return true;}
                    two=true;y=y0=(py+e.getY(1))/2;x=x0=(px+e.getX(1))/2;
                }
                case MotionEvent.ACTION_MOVE->{
                    if(finished)return true;
                    if(two&&e.getPointerCount()==2){
                        py=(py+e.getY(1))/2;
                        px=(px+e.getX(1))/2;
                        int ticks=wheel.step((y-py)/density);
                        if(ticks!=0||Math.hypot(px-x0,py-y0)>slop)moved=true;
                        if(ticks!=0)move(0,0,ticks);
                    }else if(joystick){
                        boolean running=pointer.moving();
                        pointer.aim((px-x0)/density,(py-y0)/density,SystemClock.uptimeMillis());
                        if(pointer.moving()){
                            moved=true;
                            if(!running)postDelayed(repeat,16);
                        }else removeCallbacks(repeat);
                    }else if(!two){
                        // Keep the intermediate points of curved strokes batched by Android.
                        if(drag||buttons!=0){
                            for(int i=0;i<e.getHistorySize();i++)
                                trace(e.getHistoricalX(i),e.getHistoricalY(i));
                        }
                        trace(px,py);
                    }
                    x=px;y=py;
                }
                case MotionEvent.ACTION_POINTER_UP->{
                    stopJoystick();
                    if(two&&!suppressTap&&!finished&&!moved&&now-down<300)click(2);
                    endDrag();finished=true;
                }
                case MotionEvent.ACTION_UP->{
                    fingerDown=false;
                    if(!finished&&!two&&!joystick&&(drag||buttons!=0))trace(px,py);
                    stopJoystick();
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
