package io.github.robotou.ssh;

import android.annotation.SuppressLint;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import com.termux.view.TerminalPane;
import static android.view.ViewGroup.LayoutParams.*;
import static io.github.robotou.ssh.NativeActivity.*;

/** Two live PTYs, one active IME and one shared toolbar. */
@SuppressLint("ViewConstructor") // Created with two runtime sessions, never inflated.
final class SplitTerminals extends LinearLayout {
    private final NativeActivity a;
    private final Slot left,right;
    private final Button divider;
    private float dragStart,initial;

    private final class Slot extends LinearLayout {
        final Tab tab;
        final TerminalPane view;
        final TextView title;
        boolean activating;

        Slot(Tab tab,TerminalPane view){
            super(a);
            this.tab=tab;this.view=view;
            setOrientation(VERTICAL);
            title=a.text("",13,palette.ink);
            title.setSingleLine();title.setGravity(Gravity.CENTER_VERTICAL);
            title.setMinHeight(a.dp(40));
            title.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            title.setFocusable(true);
            title.setOnClickListener(v->activate());
            addView(title);
            view.setContentDescription(a.getString(R.string.remote_terminal)+" · "+tab.label());
            a.expand(this,view);
        }
        void activate(){
            if(tab!=a.current)a.focusSplit(tab,view);
            view.requestFocus();
        }
        void refresh(){
            boolean selected=a.current==tab;
            title.setSelected(selected);
            title.setText(TextUtils.concat(selected?"● ":"○ ",tab.label()," · ",address(tab.host)));
            title.setBackgroundColor(selected?palette.highlight:palette.card);
            title.setTextColor(selected?palette.bg:palette.mute);
            view.setFocusable(selected);
            view.setFocusableInTouchMode(selected);
        }
        @Override public boolean dispatchTouchEvent(MotionEvent e){
            if(e.getActionMasked()==MotionEvent.ACTION_DOWN){
                activating=a.current!=tab;
                if(activating)activate();
            }
            // The first touch switches focus and cannot trigger a remote click.
            return activating||super.dispatchTouchEvent(e);
        }
    }
    @SuppressLint("ClickableViewAccessibility")
    SplitTerminals(NativeActivity a,Tab other){
        super(a);
        this.a=a;
        setOrientation(HORIZONTAL);
        setMotionEventSplittingEnabled(false);
        left=new Slot(a.current,a.pane);
        right=new Slot(other,new TerminalPane(a,other.buffer));
        divider=a.button("⋮",()->setRatio(.5f));
        divider.setContentDescription(a.getString(R.string.split_divider));
        divider.setPadding(0,0,0,0);
        divider.setBackgroundColor(palette.special);
        divider.setOnTouchListener((v,e)->{
            switch(e.getActionMasked()){
                case MotionEvent.ACTION_DOWN -> {dragStart=e.getRawX();initial=ratio();}
                case MotionEvent.ACTION_MOVE -> {
                    float delta=e.getRawX()-dragStart;
                    v.setTranslationX(Math.max(.3f-initial,Math.min(.7f-initial,delta/available()))*available());
                }
                case MotionEvent.ACTION_UP -> {
                    float delta=e.getRawX()-dragStart;
                    v.setTranslationX(0);
                    if(Math.abs(delta)<ViewConfiguration.get(a).getScaledTouchSlop())v.performClick();
                    else setRatio(initial+delta/available());
                }
                case MotionEvent.ACTION_CANCEL -> v.setTranslationX(0);
            }
            return true;
        });
        float fraction=Math.max(.3f,Math.min(.7f,HandedDialog.settings(a).getFloat("splitRatio",.5f)));
        addView(left,new LayoutParams(0,MATCH_PARENT,fraction));
        addView(divider,a.dp(30),MATCH_PARENT);
        addView(right,new LayoutParams(0,MATCH_PARENT,1-fraction));
        divider.setElevation(a.dp(3));
        refresh();
    }
    private int available(){return Math.max(1,getWidth()-divider.getWidth());}
    private float ratio(){return ((LayoutParams)left.getLayoutParams()).weight;}
    private void setRatio(float value){
        float ratio=Math.max(.3f,Math.min(.7f,value));
        ((LayoutParams)left.getLayoutParams()).weight=ratio;
        ((LayoutParams)right.getLayoutParams()).weight=1-ratio;
        HandedDialog.settings(a).edit().putFloat("splitRatio",ratio).apply();
        requestLayout();
    }
    boolean contains(Tab tab){return left.tab==tab||right.tab==tab;}
    Tab other(){return left.tab==a.current?right.tab:left.tab;}
    TerminalPane view(Tab tab){return left.tab==tab?left.view:right.view;}
    void refresh(){left.refresh();right.refresh();}
    void retire(){left.view.retire();right.view.retire();}
}
