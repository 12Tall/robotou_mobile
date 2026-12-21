package io.github.robotou.ssh;

import java.util.LinkedHashSet;

/** US physical layout. A key above 255 includes an implicit Shift. */
final class HidKeyboard {
    static final int FN=-256, SHIFTED=256, CAPS=57, CAPS_LED=2;
    private static final String PLAIN="1234567890-=[]\\ ;'`,./";
    private static final String SHIFT="!@#$%^&*()_+{}| :\"~<>?";
    static int encode(char ch){
        if(ch>='a'&&ch<='z')return ch-'a'+4;
        if(ch>='A'&&ch<='Z')return SHIFTED+ch-'A'+4;
        if(ch==' ')return 44;
        int i=PLAIN.indexOf(ch);
        boolean upper=i<0;
        if(upper)i=SHIFT.indexOf(ch);
        return i<0?0:(upper?SHIFTED:0)+30+i+(i>=10?5:0);
    }
    static String label(int k,boolean shift,boolean caps){
        if(k>=SHIFTED)return label(k-SHIFTED,true,caps);
        if(k>=4&&k<=29)return Character.toString((char)((shift^caps?'A':'a')+k-4));
        if((k>=30&&k<=39)||(k>=45&&k<=56&&k!=50))
            return Character.toString((shift?SHIFT:PLAIN).charAt(k-30-(k>=45?5:0)));
        if(k>=58&&k<=69)return "F"+(k-57);
        if(k>=89&&k<=97)return Integer.toString(k-88);
        return switch(k){
            case FN->"Fn";case -1->"Ctrl";case -2->"Shift";case -4->"Alt";case -8->"Meta";
            case -16->"RCtrl";case -32->"RShift";case -64->"AltGr";case -128->"R◆";
            case 40->"Enter";case 88->"↵";case 41->"Esc";case 42->"⌫";case 43->"Tab";case 44->"␣";
            case CAPS->"Caps";case 70->"PrtSc";case 71->"ScrLk";case 72->"Pause";
            case 73->"Ins";case 74->"Home";case 75->"PgUp";case 76->"Del";
            case 77->"End";case 78->"PgDn";case 79->"→";case 80->"←";case 81->"↓";case 82->"↑";
            case 83->"Num";case 84->"/";case 85->"*";case 86->"-";case 87->"+";
            case 98->"0";case 99->".";case 101->"≡";
            default->throw new IllegalArgumentException("key "+k);
        };
    }

    private final LinkedHashSet<Integer> held=new LinkedHashSet<>();
    // A tap stays latched for one chord. A finger still down survives chord releases.
    private int mods,pressedMods,usedMods;
    boolean down(int key){
        if(key<0){
            int bit=-key;
            if((mods&bit)!=0){mods&=~bit;return true;}
            pressedMods|=bit;
            mods|=bit;
            if(!held.isEmpty())usedMods|=bit;
            return true;
        }
        if(held.size()>=6||!held.add(key))return false;
        usedMods|=pressedMods;
        return true;
    }
    boolean up(int key){return up(key,true);}
    boolean up(int key,boolean tap){
        if(key<0){
            int bit=-key;
            if((pressedMods&bit)==0)return false;
            pressedMods&=~bit;
            if(tap&&(usedMods&bit)==0)return false;
            usedMods&=~bit;
            mods&=~bit;
            return true;
        }
        if(!held.remove(key))return false;
        if(held.isEmpty())mods=pressedMods;
        return true;
    }
    void reset(){mods=pressedMods=usedMods=0;held.clear();}
    boolean active(int key){return key<0?(mods & -key)!=0:held.contains(key);}
    boolean shift(){return (mods&34)!=0;}
    byte[] report(){
        byte[] data=HidReports.key(mods,0);
        int i=2;
        for(int key:held){
            if(key>=SHIFTED)data[0]|=2;
            data[i++]=(byte)key;
        }
        return data;
    }
}
