package io.github.robotou.ssh;

/** Physical legends in row order. The receiving computer still applies its own layout and IME. */
enum Keycaps {
    US("English (US) · QWERTY"),
    ZHUYIN("繁體中文 · 注音（大千）",
            " ㄅㄉˇˋㄓˊ˙ㄚㄞㄢㄦ "+"ㄆㄊㄍㄐㄔㄗㄧㄛㄟㄣ   "+"ㄇㄋㄎㄑㄕㄘㄨㄜㄠㄤ "+"ㄈㄌㄏㄒㄖㄙㄩㄝㄡㄥ"),
    KANA("日本語 · かな",
            " ぬふあうえおやゆよわほへ"+"たていすかんなにらせ゛゜む"+"ちとしはきくまのりれけ"+"つさそひこみもねるめ"),
    DE("Deutsch · QWERTZ",
            "^1234567890ß´"+"qwertzuiopü+#"+"asdfghjklöä"+"yxcvbnm,.-<",
            "°!\"§$%&/()=?`"+"QWERTZUIOPÜ*'"+"ASDFGHJKLÖÄ"+"YXCVBNM;:_>"),
    FR("Français · AZERTY",
            "²&é\"'(-è_çà)="+"azertyuiop^$*"+"qsdfghjklmù"+"wxcvbn,;:!<",
            "²1234567890°+"+"AZERTYUIOP¨£µ"+"QSDFGHJKLM%"+"WXCVBN?./§>"),
    ES("Español (España) · QWERTY",
            "º1234567890'¡"+"qwertyuiop`+ç"+"asdfghjklñ´"+"zxcvbnm,.-<",
            "ª!\"·$%&/()=?¿"+"QWERTYUIOP^*Ç"+"ASDFGHJKLÑ¨"+"ZXCVBNM;:_>"),
    PT("Português (Portugal) · QWERTY",
            "\\1234567890'«"+"qwertyuiop+´~"+"asdfghjklçº"+"zxcvbnm,.-<",
            "|!\"#$%&/()=?»"+"QWERTYUIOP*`^"+"ASDFGHJKLÇª"+"ZXCVBNM;:_>"),
    RU("Русский · ЙЦУКЕН",
            "ё1234567890-="+"йцукенгшщзхъ\\"+"фывапролджэ"+"ячсмитьбю.",
            "Ё!\"№;%:?*()_+"+"ЙЦУКЕНГШЩЗХЪ/"+"ФЫВАПРОЛДЖЭ"+"ЯЧСМИТЬБЮ,");

    private static final String ORDER="`1234567890-="+"qwertyuiop[]\\"+"asdfghjkl;'"+"zxcvbnm,./";
    private static final String JP="　1234567890-^"+"qwertyuiop@[]"+"asdfghjkl;:"+"zxcvbnm,./";
    private static final String JP_SHIFT="　!\"#$%&'()0=~"+"QWERTYUIOP`{}"+"ASDFGHJKL+*"+"ZXCVBNM<>?";
    final String title;
    private final String plain,shifted;
    Keycaps(String title){this(title,"","");}
    Keycaps(String title,String overlay){this(title,overlay,"");}
    Keycaps(String title,String plain,String shifted){
        this.title=title;this.plain=plain;this.shifted=shifted;
    }
    static Keycaps saved(String name){
        for(Keycaps layout:values())if(layout.name().equals(name))return layout;
        return US;
    }
    boolean iso(){return plain.length()==ORDER.length()+1;}
    String label(int key,boolean shift,boolean caps,boolean symbols){
        if(key>=HidKeyboard.SHIFTED){key-=HidKeyboard.SHIFTED;shift=true;}
        if(key==100)return shift?">":"<";
        if(this==US||key<4||key>56||(key>=40&&key<=44))return HidKeyboard.label(key,shift,caps);
        int i=ORDER.indexOf(HidKeyboard.label(key,false,false));
        if(i<0)return HidKeyboard.label(key,shift,caps);
        if(shifted.isEmpty()){
            if(this==KANA&&key==53)return "半/全";
            String base=this==KANA?legend(JP,JP_SHIFT,i,shift,caps):HidKeyboard.label(key,shift,caps);
            char overlay=plain.charAt(i);
            return symbols||overlay==' '?base:base+overlay;
        }
        return legend(plain,shifted,i,shift,caps);
    }
    private static String legend(String normal,String upper,int i,boolean shift,boolean caps){
        char ch=normal.charAt(i);
        if(caps&&Character.isLowerCase(ch)&&Character.toUpperCase(ch)==upper.charAt(i))shift=!shift;
        return String.valueOf(shift?upper.charAt(i):ch);
    }
}
