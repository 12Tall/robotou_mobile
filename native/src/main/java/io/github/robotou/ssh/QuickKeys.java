package io.github.robotou.ssh;

import android.content.SharedPreferences;
import android.widget.*;
import java.util.Locale;
import static android.view.ViewGroup.LayoutParams.*;

/** A slot contains one keyboard chord, never a command string or clipboard data. */
final class QuickKeys {
    private static final int[] DEFAULTS={0x106,0x119,0x11d,0x31d,0x104,0x42b};
    private static final String[] MODS={"Ctrl","Shift","Alt","Meta"};
    private static final int[] NAMES={android.R.string.copy,android.R.string.paste,R.string.quick_undo,
            R.string.quick_redo,android.R.string.selectAll,R.string.quick_switch};
    private static final String PREFIX="btShortcut.";
    private final BluetoothInputActivity a;
    private final InputDeck deck;
    private final SharedPreferences prefs;

    QuickKeys(BluetoothInputActivity a,InputDeck deck){
        this.a=a;this.deck=deck;prefs=a.getSharedPreferences("library",0);
    }
    static boolean valid(int chord){
        int key=chord&255;
        return chord>=0&&chord<4096&&((key>=4&&key<=49)||(key>=51&&key<=56)||(key>=58&&key<=82));
    }
    static int defaultChord(int slot,Keycaps layout){
        int chord=DEFAULTS[slot];
        if(slot==5)return chord;
        String letter=HidKeyboard.label(chord&255,false,false);
        for(int k=4;k<=29;k++)if(layout.label(k,false,false,true).equals(letter))return (chord&0xf00)|k;
        return chord;
    }
    private String label(int key){
        return deck.keycaps().label(key,false,false,true).toUpperCase(Locale.ROOT);
    }
    private void bind(Button button,int slot){
        int initial=defaultChord(slot,deck.keycaps());
        int stored=prefs.getInt(PREFIX+slot,initial);
        int chord=valid(stored)?stored:initial;
        StringBuilder title=new StringBuilder();
        if(chord==initial)title.append(a.getString(NAMES[slot])).append('\n');
        for(int bit=0;bit<4;bit++)if((chord&(256<<bit))!=0)title.append(MODS[bit]).append('+');
        button.setText(title.append(label(chord&255)));
        button.setOnClickListener(v->{
            if(!deck.shortcut(chord))Toast.makeText(a,R.string.connection_unavailable,Toast.LENGTH_SHORT).show();
        });
        button.setOnLongClickListener(v->{edit(button,slot,chord);return true;});
    }
    void show(){
        deck.reset();
        LinearLayout body=new LinearLayout(a);
        body.setOrientation(LinearLayout.VERTICAL);
        TextView hint=new TextView(a);
        hint.setText(R.string.quick_hint);
        hint.setPadding(a.dp(14),a.dp(6),a.dp(14),a.dp(6));
        body.addView(hint);
        for(int i=0;i<DEFAULTS.length;i+=3){
            LinearLayout row=new LinearLayout(a);
            for(int j=0;j<3;j++){
                Button button=new Button(a);
                button.setAllCaps(false);button.setMinWidth(0);button.setMinimumWidth(0);
                button.setAutoSizeTextTypeUniformWithConfiguration(9,16,1,android.util.TypedValue.COMPLEX_UNIT_SP);
                button.setMaxLines(2);
                bind(button,i+j);
                row.addView(button,new LinearLayout.LayoutParams(0,a.dp(64),1));
            }
            body.addView(row);
        }
        ScrollView scroll=new ScrollView(a);scroll.addView(body);
        new HandedDialog(a).setTitle(R.string.quick_keys).setView(scroll)
                .setNegativeButton(android.R.string.cancel,null).show();
    }
    private void edit(Button button,int slot,int chord){
        LinearLayout body=new LinearLayout(a);
        body.setOrientation(LinearLayout.VERTICAL);
        LinearLayout row=new LinearLayout(a);
        CheckBox[] mods=new CheckBox[MODS.length];
        for(int i=0;i<mods.length;i++){
            mods[i]=new CheckBox(a);
            mods[i].setText(MODS[i]);
            mods[i].setChecked((chord&(256<<i))!=0);
            row.addView(mods[i]);
        }
        HorizontalScrollView strip=new HorizontalScrollView(a);strip.addView(row);body.addView(strip);
        Spinner key=new Spinner(a);
        java.util.List<Integer> keys=new java.util.ArrayList<>();
        ArrayAdapter<String> labels=new ArrayAdapter<>(a,android.R.layout.simple_spinner_dropdown_item);
        for(int k=4;k<=82;k++)if(valid(k)){keys.add(k);labels.add(label(k));}
        key.setAdapter(labels);key.setSelection(keys.indexOf(chord&255));
        body.addView(key,MATCH_PARENT,a.dp(48));
        new HandedDialog(a).setTitle(R.string.quick_keys).setView(body)
                .setNegativeButton(android.R.string.cancel,null)
                .setNeutralButton(R.string.reset,(d,w)->{
                    prefs.edit().remove(PREFIX+slot).apply();bind(button,slot);
                }).setPositiveButton(R.string.save,(d,w)->{
                    int saved=keys.get(key.getSelectedItemPosition());
                    for(int i=0;i<mods.length;i++)if(mods[i].isChecked())saved|=256<<i;
                    prefs.edit().putInt(PREFIX+slot,saved).apply();bind(button,slot);
                }).show();
    }
}
