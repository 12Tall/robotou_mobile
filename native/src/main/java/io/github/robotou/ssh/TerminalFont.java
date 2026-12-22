package io.github.robotou.ssh;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.*;

import static io.github.robotou.ssh.NativeActivity.palette;

/** The global size and pinch zoom use the same density-independent value. */
public final class TerminalFont {
    private static final int MIN=9,MAX=26,DEFAULT=14;
    private static final String SIZE="font",FACE="terminalFace";
    private enum Family {
        MONO(R.string.font_mono,Typeface.MONOSPACE),
        BOLD(R.string.font_bold,Typeface.create(Typeface.MONOSPACE,Typeface.BOLD)),
        SANS(R.string.font_sans,Typeface.SANS_SERIF),
        SERIF(R.string.font_serif,Typeface.SERIF);
        final int title;
        final Typeface face;
        Family(int title,Typeface face){this.title=title;this.face=face;}
    }
    private static SharedPreferences prefs(Context c){
        return c.getSharedPreferences("display",Context.MODE_PRIVATE);
    }
    private static Family family(Context c){
        String saved=prefs(c).getString(FACE,"");
        for(Family f:Family.values())if(f.name().equals(saved))return f;
        return Family.MONO;
    }
    public static Typeface face(Context c){return family(c).face;}
    public static float clamp(float size){
        return Float.isFinite(size)?Math.max(MIN,Math.min(MAX,size)):DEFAULT;
    }
    public static float size(Context c){return clamp(prefs(c).getFloat(SIZE,DEFAULT));}
    public static void saveZoom(Context c,float value){prefs(c).edit().putFloat(SIZE,clamp(value)).apply();}

    private final NativeActivity a;
    private final TextView sample,sizeLabel;
    private final SeekBar slider;
    private final Button smaller,larger;
    private Family selected;
    private float value;

    static void show(NativeActivity a){new TerminalFont(a);}
    private TerminalFont(NativeActivity a){
        this.a=a;
        selected=family(a);
        value=size(a);
        LinearLayout body=a.box(false);
        body.setPadding(a.dp(16),a.dp(8),a.dp(16),0);
        sample=a.text("$ echo 0O1l\nAaBb  ┃  中文",14,palette.ink);
        sample.setBackground(a.fill(palette.card));
        sample.setGravity(Gravity.CENTER_VERTICAL);
        sample.setMaxLines(2);
        body.addView(sample,-1,a.dp(96));
        sizeLabel=a.text("",14,palette.ink);
        body.addView(sizeLabel);
        LinearLayout row=a.box(true);
        smaller=a.button("−",()->sliderStep(-1));
        larger=a.button("+",()->sliderStep(1));
        slider=new SeekBar(a);
        slider.setMin(MIN);slider.setMax(MAX);
        slider.setContentDescription(a.getString(R.string.font_size));
        slider.setProgress(Math.round(value));
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar bar,int progress,boolean user){value=progress;preview();}
            public void onStartTrackingTouch(SeekBar bar){}
            public void onStopTrackingTouch(SeekBar bar){}
        });
        row.addView(smaller);a.expand(row,slider);row.addView(larger);body.addView(row);
        RadioGroup choices=new RadioGroup(a);
        for(Family f:Family.values()){
            RadioButton option=new RadioButton(a);
            option.setId(View.generateViewId());
            option.setText(f.title);
            option.setTextColor(palette.ink);
            option.setTypeface(f.face);
            option.setMinHeight(a.dp(44));
            option.setTag(f);
            choices.addView(option);
            if(f==selected)choices.check(option.getId());
        }
        choices.setOnCheckedChangeListener((group,id)->{
            if(id==View.NO_ID)return;
            selected=(Family)group.findViewById(id).getTag();
            preview();
        });
        body.addView(choices);
        preview();
        ScrollView scroll=new ScrollView(a);
        scroll.addView(body);
        AlertDialog dialog=new HandedDialog(a).setTitle(R.string.terminal_font).setView(scroll)
                .setNeutralButton(R.string.reset,null)
                .setNegativeButton(android.R.string.cancel,null)
                .setPositiveButton(R.string.save,(d,i)->prefs(a).edit()
                        .putFloat(SIZE,value).putString(FACE,selected.name()).apply()).show();
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->{
            value=DEFAULT;
            slider.setProgress(DEFAULT);
            choices.check(choices.findViewWithTag(Family.MONO).getId());
            preview();
        });
    }
    private void sliderStep(int delta){slider.setProgress(slider.getProgress()+delta);}
    private void preview(){
        sample.setTypeface(selected.face);
        sample.setTextSize(TypedValue.COMPLEX_UNIT_DIP,value);
        sizeLabel.setText(a.getString(R.string.font_size_value,a.getString(R.string.font_size),Math.round(value)));
        smaller.setEnabled(slider.getProgress()>MIN);
        larger.setEnabled(slider.getProgress()<MAX);
    }
}
