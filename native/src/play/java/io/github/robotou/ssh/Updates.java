package io.github.robotou.ssh;

import android.content.SharedPreferences;
import android.widget.LinearLayout;

/** Google Play manages downloads, installation and update notifications. */
final class Updates {
    private final NativeActivity activity;

    Updates(NativeActivity activity,SharedPreferences prefs){this.activity=activity;}
    void attach(LinearLayout body){}
    void check(boolean manual){}
    void cancel(){}
    void settings(){
        activity.openLink("https://play.google.com/store/apps/details?id="+activity.getPackageName());
    }
}
