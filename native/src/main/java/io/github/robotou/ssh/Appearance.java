package io.github.robotou.ssh;

import android.app.LocaleManager;
import android.content.*;
import android.content.res.Configuration;
import android.os.*;
import android.text.SpannableString;
import android.text.style.ForegroundColorSpan;
import java.util.Locale;

/** Android 13+ owns app languages. Older releases only override this app's resources. */
final class Appearance {
    private static final String[] TAGS={"","en","zh-Hans","zh-Hant","ja","es","fr","de","pt","ru"};
    private static final String[] NAMES={"","English","简体中文","繁體中文","日本語",
            "Español","Français","Deutsch","Português","Русский"};
    private static final String LANGUAGE="language",THEME="theme";
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences("display",Context.MODE_PRIVATE);}

    static Palette palette(Context c){return Palette.saved(prefs(c).getString(THEME,""));}
    static EditorColors editorColors(Context c){
        String saved=prefs(c).getString("editorColors","");
        for(EditorColors colors:EditorColors.values())if(colors.name().equals(saved))return colors;
        return EditorColors.AURORA;
    }
    static void editorColors(Context c,EditorColors colors){
        prefs(c).edit().putString("editorColors",colors.name()).apply();
    }
    static String selected(Context c){
        if(Build.VERSION.SDK_INT>=33){
            LocaleList list=c.getSystemService(LocaleManager.class).getApplicationLocales();
            return list.isEmpty()?"":list.get(0).toLanguageTag();
        }
        return prefs(c).getString(LANGUAGE,"");
    }
    // Both distributions disable language splits in native/build.gradle, including Play bundles.
    @android.annotation.SuppressLint("AppBundleLocaleChanges")
    static Context localized(Context base){
        if(Build.VERSION.SDK_INT>=33)return base;
        String tag=selected(base);
        if(tag.isEmpty())return base;
        Configuration override=new Configuration();
        override.setLocales(LocaleList.forLanguageTags(tag));
        return base.createConfigurationContext(override);
    }
    private static int index(Context c){
        String tag=selected(c);
        for(int i=0;i<TAGS.length;i++)if(TAGS[i].equals(tag))return i;
        Locale locale=Locale.forLanguageTag(tag);
        if("zh".equals(locale.getLanguage())){
            return "Hant".equals(locale.getScript())||java.util.Arrays.asList("TW","HK","MO").contains(locale.getCountry())?3:2;
        }
        for(int i=1;i<TAGS.length;i++)if(TAGS[i].equals(locale.getLanguage()))return i;
        return 0;
    }
    static void language(NativeActivity a){
        String[] names=NAMES.clone();
        names[0]=a.getString(R.string.screen_system);
        new HandedDialog(a).setTitle(R.string.app_language).setSingleChoiceItems(names,index(a),(d,i)->{
            d.dismiss();
            String tag=TAGS[i];
            if(tag.equals(selected(a)))return;
            if(Build.VERSION.SDK_INT>=33){
                a.getSystemService(LocaleManager.class).setApplicationLocales(LocaleList.forLanguageTags(tag));
            }else{
                prefs(a).edit().putString(LANGUAGE,tag).apply();
                a.refreshAppearance();
            }
        }).setNegativeButton(android.R.string.cancel,null).show();
    }
    static void theme(NativeActivity a){
        Palette[] options=Palette.values();
        CharSequence[] labels=new CharSequence[options.length];
        for(Palette p:options){
            SpannableString label=new SpannableString("● ●  "+a.getString(p.label));
            label.setSpan(new ForegroundColorSpan(p.accent),0,1,0);
            label.setSpan(new ForegroundColorSpan(p.highlight),2,3,0);
            labels[p.ordinal()]=label;
        }
        new HandedDialog(a).setTitle(R.string.app_theme)
                .setSingleChoiceItems(labels,NativeActivity.palette.ordinal(),(d,i)->{
                    d.dismiss();
                    if(NativeActivity.palette==options[i])return;
                    prefs(a).edit().putString(THEME,options[i].name()).apply();
                    a.refreshAppearance();
                }).setNegativeButton(android.R.string.cancel,null).show();
    }
}
