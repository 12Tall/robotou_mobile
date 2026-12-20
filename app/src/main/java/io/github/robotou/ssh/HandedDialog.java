package io.github.robotou.ssh;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;

/** Mirror actions only. Keep form fields, paths, terminal output and key order intact. */
final class HandedDialog extends AlertDialog.Builder {
    static final String KEY="leftHanded";
    static SharedPreferences settings(Context context){
        return context.getSharedPreferences("library",Context.MODE_PRIVATE);
    }
    static boolean enabled(Context context){return settings(context).getBoolean(KEY,false);}
    HandedDialog(Context context){super(context);}

    @Override public AlertDialog create(){
        AlertDialog dialog=super.create();
        if(enabled(getContext())){
            if(getContext().getResources().getConfiguration().screenWidthDp>=600)
                dialog.getWindow().setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
            dialog.create();
            alignButtons(dialog);
        }
        return dialog;
    }
    private static void alignButtons(AlertDialog dialog){
        Button action=dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        if(action==null)action=dialog.getButton(AlertDialog.BUTTON_NEGATIVE);
        if(action==null||!(action.getParent() instanceof LinearLayout bar))return;
        bar.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        if(bar.getOrientation()==LinearLayout.HORIZONTAL)reverse(bar);
    }
    static void reverse(ViewGroup row){
        for(int i=row.getChildCount()-2;i>=0;i--)row.bringChildToFront(row.getChildAt(i));
    }
}
