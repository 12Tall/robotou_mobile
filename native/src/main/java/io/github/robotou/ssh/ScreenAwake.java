package io.github.robotou.ssh;

import android.app.Activity;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.WindowManager;

/** Foreground-only idle timer. Android handles the actual screen timeout. */
final class ScreenAwake {
    private static final int SYSTEM=0, ALWAYS=-1;
    private static final int[] OPTIONS={SYSTEM,1,5,10,15,30,60,ALWAYS};
    private static final String KEY="screenAwakeMinutes";
    private final Activity owner;
    private final Handler main=new Handler(Looper.getMainLooper());
    private long deadline;
    private final Runnable timeout=new Runnable(){
        @Override public void run(){
            if(deadline>SystemClock.uptimeMillis())main.postAtTime(this,deadline);
            else{deadline=0;hold(false);}
        }
    };
    private boolean resumed,held;
    private int minutes;

    ScreenAwake(Activity activity){owner=activity;}
    private SharedPreferences settings(){
        return owner.getSharedPreferences("library",Activity.MODE_PRIVATE);
    }
    private int selected(){
        int saved=settings().getInt(KEY,SYSTEM);
        for(int i=0;i<OPTIONS.length;i++)if(OPTIONS[i]==saved)return i;
        return 0;
    }
    private void hold(boolean on){
        if(held==on)return;
        held=on;
        if(on)owner.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else owner.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }
    void resume(){
        resumed=true;
        apply();
    }
    void pause(){
        resumed=false;
        main.removeCallbacks(timeout);deadline=0;
        hold(false);
    }
    private void apply(){
        minutes=OPTIONS[selected()];
        main.removeCallbacks(timeout);deadline=0;
        hold(resumed&&minutes!=SYSTEM);
        interaction();
    }
    void interaction(){
        if(!resumed||minutes<=0)return;
        hold(true);
        // Pointer moves only extend the deadline. Keep one queued callback per timer.
        boolean arm=deadline==0;
        deadline=SystemClock.uptimeMillis()+minutes*60_000L;
        if(arm)main.postAtTime(timeout,deadline);
    }
    private String label(int value){
        return switch(value){
            case SYSTEM->owner.getString(R.string.screen_system);
            case ALWAYS->owner.getString(R.string.screen_always);
            default->owner.getString(R.string.screen_minutes,value);
        };
    }
    void show(){
        String[] items=new String[OPTIONS.length];
        for(int i=0;i<items.length;i++)items[i]=label(OPTIONS[i]);
        new HandedDialog(owner).setTitle(R.string.screen_awake)
                .setSingleChoiceItems(items,selected(),(dialog,index)->{
                    settings().edit().putInt(KEY,OPTIONS[index]).apply();
                    apply();
                    dialog.dismiss();
                })
                .setNegativeButton(android.R.string.cancel,null).show();
    }
}
