package io.github.robotou.ssh;

import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.view.KeyEvent;
import android.view.View;
import android.widget.*;
import java.util.*;
import static io.github.robotou.ssh.NativeActivity.*;

/** Stable IDs keep saved positions independent of language and Shift state. */
final class KeyOrder {
    static final String DIGITS="1 2 3 4 5 6 7 8 9 0";
    // restore() filters out fixed keys from earlier saved layouts.
    static final String KEYS=". / Enter PgUp PgDn Home End - : | ~ ^C Paste Copy _ = @ \\ , ; ' \" [ ] Files Password";
    static List<String> restore(String defaults,String saved){
        Set<String> allowed=new LinkedHashSet<>(Arrays.asList(defaults.split(" ")));
        List<String> result=new ArrayList<>();
        for(String key:saved.split(" "))if(allowed.remove(key))result.add(key);
        result.addAll(allowed);
        return result;
    }
    static List<String> load(SharedPreferences prefs,boolean digits){
        return restore(digits?DIGITS:KEYS,prefs.getString(digits?"digits":"keys",""));
    }
    static String label(NativeActivity a,String key){
        return switch(key){
            case "Paste" -> a.getString(R.string.paste_action);
            case "Copy" -> a.getString(R.string.copy);
            case "Password" -> a.getString(R.string.password_short);
            case "Files" -> a.getString(R.string.files);
            default -> key;
        };
    }

    private final NativeActivity a;
    private final List<String> digits,keys;
    private final LinearLayout grid;
    private int selected=-1;
    private List<String> group;
    KeyOrder(NativeActivity activity,SharedPreferences prefs,Runnable refresh){
        a=activity;
        digits=load(prefs,true);keys=load(prefs,false);
        grid=a.box(false);
        ScrollView scroll=new ScrollView(a);scroll.addView(grid);
        AlertDialog dialog=new HandedDialog(a).setTitle(a.getString(R.string.arrange_keys))
                .setView(scroll).setNegativeButton(android.R.string.cancel,null)
                .setNeutralButton(a.getString(R.string.reset),null)
                .setPositiveButton(a.getString(R.string.save),(d,w)->{
                    prefs.edit().putString("keys",String.join(" ",keys))
                            .putString("digits",String.join(" ",digits)).apply();
                    refresh.run();
                }).show();
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->{
            keys.clear();keys.addAll(restore(KEYS,""));
            digits.clear();digits.addAll(restore(DIGITS,""));
            selected=-1;draw();
        });
        dialog.setOnKeyListener((d,code,event)->{
            if(code==KeyEvent.KEYCODE_ESCAPE){dialog.cancel();return true;}
            if(code!=KeyEvent.KEYCODE_S || !event.isCtrlPressed())return false;
            if(event.getAction()==KeyEvent.ACTION_DOWN && event.getRepeatCount()==0)
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            return true;
        });
        draw();
    }
    private void draw(){
        grid.removeAllViews();
        TextView description=a.text(a.getString(R.string.arrange_hint),14,palette.mute);
        grid.addView(description);
        section(a.getString(R.string.shortcuts),keys);
        section(a.getString(R.string.numbers),digits);
    }
    private void section(String title,List<String> items){
        grid.addView(a.text(title,13,palette.highlight));
        int columns=a.getResources().getConfiguration().screenWidthDp<400?3:5;
        for(int i=0;i<items.size();i+=columns){
            LinearLayout row=a.box(true);grid.addView(row);
            for(int j=i;j<i+columns && j<items.size();j++){
                int index=j;
                Button key=a.button(label(a,items.get(j)),()->{
                    if(selected>=0 && group==items){
                        items.add(index,items.remove(selected));selected=-1;
                    }else{group=items;selected=index;}
                    draw();
                    View moved=grid.findViewWithTag(title+index);
                    if(moved!=null&&!moved.isInTouchMode())moved.requestFocus();
                });
                key.setTag(title+index);
                key.setPadding(0,0,0,0);key.setMinWidth(0);key.setMinimumWidth(0);
                key.setTextSize(13);key.setSelected(group==items && selected==j);
                if(key.isSelected()){key.setBackground(a.fill(palette.highlight));key.setTextColor(palette.bg);}
                else key.setTextColor(palette.ink);
                a.expand(row,key);
            }
        }
    }
}
