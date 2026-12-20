package io.github.robotou.ssh;

import android.app.*;
import android.content.*;
import android.widget.Toast;
import java.io.IOException;
import java.util.function.Consumer;

/** The clipboard is read only after an explicit push/typing action. */
final class ClipDialog {
    static void message(Activity a,int id){Toast.makeText(a,id,Toast.LENGTH_LONG).show();}
    static String read(Activity a){
        try{
            ClipData clip=a.getSystemService(ClipboardManager.class).getPrimaryClip();
            if(clip!=null&&clip.getItemCount()>0){
                CharSequence text=clip.getItemAt(0).getText();
                if(text!=null&&text.length()>0){
                    String value=text.toString();
                    ClipboardText.encode(value);
                    return value;
                }
            }
        }catch(IOException|SecurityException invalid){message(a,R.string.clip_invalid);return null;}
        message(a,R.string.clipboard_empty);return null;
    }
    static AlertDialog review(Activity a,String target,String text,int command,Runnable accept){
        String preview=text.length()>256?text.substring(0,256)+"…":text;
        return new HandedDialog(a).setTitle(target)
                .setMessage(a.getString(command)+"\n\n"+preview)
                .setNegativeButton(android.R.string.cancel,null)
                .setPositiveButton(command,(d,i)->accept.run()).show();
    }
    static AlertDialog received(Activity a,String target,String text){
        return review(a,target,text,R.string.copy,()->{
            try{
                a.getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("robotou",text));
            }catch(SecurityException error){message(a,R.string.clip_error);}
        });
    }
    static AlertDialog choose(Activity a,String target,Consumer<AlertDialog> display,Consumer<byte[]> transfer){
        return new HandedDialog(a).setTitle(target)
            .setItems(new String[]{a.getString(R.string.clip_push),a.getString(R.string.clip_pull)},(d,i)->{
                if(i==1){transfer.accept(null);return;}
                String value=read(a);
                if(value!=null)display.accept(review(a,target,value,R.string.clip_push,()->{
                    try{transfer.accept(ClipboardText.encode(value));}
                    catch(IOException invalid){message(a,R.string.clip_invalid);}
                }));
            }).show();
    }
}
