package io.github.robotou.ssh;

import android.content.Context;
import android.content.SharedPreferences;
import android.widget.LinearLayout;

/** Swap whole control groups. Text direction, key order and touch coordinates stay unchanged. */
class HandedRow extends LinearLayout implements SharedPreferences.OnSharedPreferenceChangeListener {
    private static final String KEY="leftHanded";
    private final SharedPreferences prefs;
    private boolean reversed;

    private static SharedPreferences settings(Context context){
        return context.getSharedPreferences("library",Context.MODE_PRIVATE);
    }
    static boolean enabled(Context context){
        return settings(context).getBoolean(KEY,false);
    }
    static String label(Context context){
        return (enabled(context)?"✓ ":"")+context.getString(R.string.left_handed);
    }
    static void toggle(Context context){
        settings(context).edit().putBoolean(KEY,!enabled(context)).apply();
    }

    HandedRow(Context context){
        super(context);
        prefs=settings(context);
        setOrientation(HORIZONTAL);
    }
    @Override protected void onAttachedToWindow(){
        super.onAttachedToWindow();
        prefs.registerOnSharedPreferenceChangeListener(this);
        syncOrder();
    }
    @Override protected void onDetachedFromWindow(){
        prefs.unregisterOnSharedPreferenceChangeListener(this);
        super.onDetachedFromWindow();
    }
    @Override public void onSharedPreferenceChanged(SharedPreferences store,String key){
        if(key==null||KEY.equals(key))syncOrder();
    }
    // These rows have a fixed set of children by the time they attach. Keep the same
    // instances so an active terminal, text selection and scroll positions survive.
    final void syncOrder(){
        boolean left=prefs.getBoolean(KEY,false);
        if(left==reversed)return;
        for(int i=getChildCount()-2;i>=0;i--)bringChildToFront(getChildAt(i));
        reversed=left;
    }
}
