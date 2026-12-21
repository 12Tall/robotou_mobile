package io.github.robotou.ssh;

import android.app.Activity;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.view.*;
import com.termux.terminal.TerminalColors;
import com.termux.terminal.TextStyle;

/** Each palette owns the app chrome and the terminal defaults, never explicit RGB output. */
enum Palette {
    CLASSIC(R.string.theme_classic,R.style.Robotou,
            0xff10151b,0xff1b232d,0xffeef3f8,0xffa7bacb,0xffffad70,0xff7de1bf,
            0xff253341,0xff48372b,0xff192632,0xff415260,0xffff998a,
            0xff000000,0xffffffff,0xffffffff,null),
    PAPER(R.string.theme_paper,R.style.RobotouPaper,
            0xfff6f5f0,0xffe6e9e3,0xff1d302e,0xff526563,0xff895019,0xff006859,
            0xffd8e2dc,0xfff2dfc7,0xffe0e8df,0xff96ada4,0xffa12f2c,
            0xfffffdf7,0xff253336,0xff006859,new int[]{
                0xff161f24,0xffad2b33,0xff217335,0xff865700,0xff245cb1,0xff883f87,0xff006974,0xffb6bab4,
                0xff616968,0xffcb3945,0xff08794b,0xff945000,0xff255ad0,0xff913bac,0xff007586,0xfff6f5f0}),
    IRIS(R.string.theme_iris,R.style.RobotouIris,
            0xff19162b,0xff2a2543,0xfff2efff,0xffbab0d5,0xffc6abff,0xff79dcef,
            0xff393252,0xff483665,0xff242039,0xff594d78,0xffff998e,
            0xff110f20,0xffedeaff,0xff79dcef,new int[]{
                0xff201d34,0xffff8497,0xff8be1ac,0xffffd28f,0xff96b6ff,0xffcf9eff,0xff73d8e8,0xffded9f3,
                0xff82799f,0xffffa0af,0xffa3efbb,0xffffe2ae,0xffb2cdff,0xffdfbeff,0xffa8eef9,0xfffaf8ff});

    final int label,style,bg,card,ink,mute,accent,highlight,special,enter,pad,grid,danger;
    private final int terminal,foreground,cursor;
    private final int[] ansi;
    private static final int[] original=TerminalColors.COLOR_SCHEME.mDefaultColors.clone();

    Palette(int label,int style,int bg,int card,int ink,int mute,int accent,int highlight,
            int special,int enter,int pad,int grid,int danger,int terminal,int foreground,int cursor,int[] ansi){
        this.label=label;this.style=style;this.bg=bg;this.card=card;this.ink=ink;this.mute=mute;
        this.accent=accent;this.highlight=highlight;this.special=special;this.enter=enter;
        this.pad=pad;this.grid=grid;this.danger=danger;
        this.terminal=terminal;this.foreground=foreground;this.cursor=cursor;this.ansi=ansi;
    }
    static Palette saved(String name){
        for(Palette p:values())if(p.name().equals(name))return p;
        return CLASSIC;
    }
    void terminalDefaults(){
        int[] colors=TerminalColors.COLOR_SCHEME.mDefaultColors;
        System.arraycopy(ansi==null?original:ansi,0,colors,0,16);
        colors[TextStyle.COLOR_INDEX_BACKGROUND]=terminal;
        colors[TextStyle.COLOR_INDEX_FOREGROUND]=foreground;
        colors[TextStyle.COLOR_INDEX_CURSOR]=cursor;
    }
    @SuppressWarnings("deprecation")
    void window(Activity activity){
        Window window=activity.getWindow();
        View decor=window.getDecorView();
        window.setBackgroundDrawable(new ColorDrawable(bg));
        window.setStatusBarColor(bg);
        window.setNavigationBarColor(bg);
        if(Build.VERSION.SDK_INT>=30){
            int mask=WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS|WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            WindowInsetsController controller=window.getInsetsController();
            if(controller!=null)controller.setSystemBarsAppearance(this==PAPER?mask:0,mask);
        }else{
            int mask=View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            decor.setSystemUiVisibility((decor.getSystemUiVisibility()&~mask)|(this==PAPER?mask:0));
        }
    }
}
