package io.github.robotou.ssh;

import android.app.Activity;
import android.app.Application;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.WindowManager;
import java.util.HashSet;
import java.util.Set;

/** One idle timer per app. Only resumed windows may request that Android keep the screen on. */
final class ScreenAwake implements Application.ActivityLifecycleCallbacks {
    private static final int SYSTEM=0, ALWAYS=-1;
    private static final int[] OPTIONS={SYSTEM,1,5,10,15,30,60,ALWAYS};
    private static final String KEY="screenAwakeMinutes";
    private final Set<Activity> windows=new HashSet<>();
    private final Handler main=new Handler(Looper.getMainLooper());
    private int minutes;
    private long deadline;
    private final Runnable timeout=new Runnable(){
        @Override public void run(){
            if(deadline>SystemClock.uptimeMillis())main.postAtTime(this,deadline);
            else{deadline=0;for(Activity window:windows)hold(window,false);}
        }
    };

    static void interaction(Activity owner){
        ((RobotouApp)owner.getApplication()).screen.extend(owner);
    }
    private SharedPreferences settings(Activity owner){
        return owner.getSharedPreferences("library",Activity.MODE_PRIVATE);
    }
    private int selected(Activity owner){
        int saved=settings(owner).getInt(KEY,SYSTEM);
        for(int i=0;i<OPTIONS.length;i++)if(OPTIONS[i]==saved)return i;
        return 0;
    }
    private void hold(Activity owner,boolean on){
        if(on)owner.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else owner.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }
    @Override public void onActivityResumed(Activity owner){
        windows.add(owner);
        apply(owner);
    }
    @Override public void onActivityPaused(Activity owner){
        windows.remove(owner);
        hold(owner,false);
        if(windows.isEmpty()){
            main.removeCallbacks(timeout);deadline=0;
        }
    }
    @Override public void onActivityCreated(Activity owner,Bundle state){}
    @Override public void onActivityStarted(Activity owner){}
    @Override public void onActivityStopped(Activity owner){}
    @Override public void onActivitySaveInstanceState(Activity owner,Bundle state){}
    @Override public void onActivityDestroyed(Activity owner){}

    private void apply(Activity owner){
        minutes=OPTIONS[selected(owner)];
        main.removeCallbacks(timeout);deadline=0;
        if(minutes>0)extend(owner);
        else for(Activity window:windows)hold(window,minutes==ALWAYS);
    }
    private void extend(Activity owner){
        if(minutes<=0||!windows.contains(owner))return;
        // Frequent touch events only move the deadline. Keep a single pending callback.
        boolean arm=deadline==0;
        deadline=SystemClock.uptimeMillis()+minutes*60_000L;
        if(arm){
            for(Activity window:windows)hold(window,true);
            main.postAtTime(timeout,deadline);
        }
    }
    private String label(Activity owner,int value){
        return switch(value){
            case SYSTEM->owner.getString(R.string.screen_system);
            case ALWAYS->owner.getString(R.string.screen_always);
            default->owner.getString(R.string.screen_minutes,value);
        };
    }
    static void show(Activity owner){
        ((RobotouApp)owner.getApplication()).screen.showOptions(owner);
    }
    private void showOptions(Activity owner){
        String[] items=new String[OPTIONS.length];
        for(int i=0;i<items.length;i++)items[i]=label(owner,OPTIONS[i]);
        new HandedDialog(owner).setTitle(R.string.screen_awake)
                .setSingleChoiceItems(items,selected(owner),(dialog,index)->{
                    settings(owner).edit().putInt(KEY,OPTIONS[index]).apply();
                    apply(owner);
                    dialog.dismiss();
                })
                .setNegativeButton(android.R.string.cancel,null).show();
    }
}
