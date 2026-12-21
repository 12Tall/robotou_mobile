package io.github.robotou.ssh;

import android.app.Application;

public final class RobotouApp extends Application {
    final ScreenAwake screen=new ScreenAwake();

    @Override public void onCreate(){
        super.onCreate();
        NativeActivity.palette=Appearance.palette(this);
        NativeActivity.palette.terminalDefaults();
        registerActivityLifecycleCallbacks(screen);
    }
}
