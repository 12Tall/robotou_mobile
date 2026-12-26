package io.github.robotou.ssh;

import android.app.Activity;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import static android.view.ViewGroup.LayoutParams.*;
import static io.github.robotou.ssh.NativeActivity.palette;

/** The terminal and standalone file viewer share controls, without sharing SSH state. */
interface NativeWidgets {
    Activity owner();
    String getString(int id);

    default int dp(int v){return Math.round(v*owner().getResources().getDisplayMetrics().density);}
    default LinearLayout box(boolean horizontal){
        LinearLayout l=new LinearLayout(owner());
        l.setOrientation(horizontal?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        if(horizontal)l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }
    default LinearLayout controls(){
        HandedRow row=new HandedRow(owner());
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }
    default void expand(LinearLayout box,View v){
        boolean row=box.getOrientation()==LinearLayout.HORIZONTAL;
        box.addView(v,new LinearLayout.LayoutParams(row?0:MATCH_PARENT,row?WRAP_CONTENT:0,1));
    }
    default TextView text(String s,int size,int color){
        TextView v=new TextView(owner());
        v.setText(s);v.setTextSize(size);v.setTextColor(color);
        v.setPadding(dp(8),dp(5),dp(8),dp(5));
        v.setEllipsize(TextUtils.TruncateAt.END);
        return v;
    }
    default Button button(String label,Runnable click){
        Button b=new Button(owner(),null,android.R.attr.borderlessButtonStyle);
        b.setAllCaps(false);b.setText(label);b.setTextColor(palette.accent);b.setTextSize(15);
        b.setMinWidth(dp(48));b.setMinimumWidth(dp(48));b.setMinimumHeight(dp(48));b.setPadding(dp(10),0,dp(10),0);
        b.setOnClickListener(v->click.run());return b;
    }
    default void toast(String s){Toast.makeText(owner(),s,Toast.LENGTH_SHORT).show();}
    default void ask(String title,String note,Runnable yes){
        new HandedDialog(owner()).setTitle(title).setMessage(note).setNegativeButton(android.R.string.cancel,null)
                .setPositiveButton(android.R.string.ok,(d,w)->yes.run()).show();
    }
    default void menu(String title,String[] labels,Runnable... steps){
        new HandedDialog(owner()).setTitle(title).setItems(labels,(d,i)->steps[i].run()).show();
    }
    default EditText input(String hint,String value,int kind){
        EditText f=new EditText(owner());
        f.setHint(hint);f.setInputType(kind);f.setSingleLine();f.setText(value);f.setTextSize(16);
        f.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);f.setMinHeight(dp(48));return f;
    }
}
