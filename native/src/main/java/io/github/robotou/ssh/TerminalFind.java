package io.github.robotou.ssh;

import android.app.AlertDialog;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.text.*;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.view.KeyEvent;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.util.function.Consumer;
import static io.github.robotou.ssh.NativeActivity.palette;

/** Read-only search. No query, selection or navigation key is sent to the shell. */
final class TerminalFind {
    private final NativeActivity a;
    private final String transcript;
    private final EditText query;
    private final TextView preview,counter;
    private final Button previous,next,copy;
    private final ScrollView scroll;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Runnable lookup=this::search;
    private Thread worker;
    private TranscriptMatches result;

    TerminalFind(NativeActivity a,String text,String seed,Consumer<String> clipboard){
        this.a=a;
        transcript=text;
        LinearLayout body=a.box(false),controls=a.controls();
        query=a.input(a.getString(R.string.find_terminal),"",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        query.setFilters(new InputFilter[]{new InputFilter.LengthFilter(256)});
        query.setImeOptions(EditorInfo.IME_ACTION_SEARCH|EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        query.setSaveEnabled(false);
        body.addView(query);
        previous=a.button("↑",()->move(false));
        previous.setContentDescription(a.getString(R.string.find_prev));
        next=a.button("↓",()->move(true));
        next.setContentDescription(a.getString(R.string.find_next));
        counter=a.text("",14,palette.mute);
        copy=a.button(a.getString(R.string.copy),()->clipboard.accept(transcript.substring(result.offset,result.end())));
        controls.addView(previous);controls.addView(next);a.expand(controls,counter);controls.addView(copy);
        body.addView(controls);
        preview=a.text("",15,palette.ink);
        preview.setEllipsize(null);preview.setTypeface(Typeface.MONOSPACE);
        preview.setTextIsSelectable(true);
        scroll=new ScrollView(a);
        scroll.addView(preview);
        body.addView(scroll,new LinearLayout.LayoutParams(-1,a.dp(250)));
        AlertDialog dialog=new HandedDialog(a).setView(body).setNegativeButton(android.R.string.cancel,null).create();
        dialog.setOnDismissListener(d->stop());
        dialog.setOnKeyListener((d,key,e)->{
            if(e.getAction()!=KeyEvent.ACTION_DOWN)return false;
            if(key==KeyEvent.KEYCODE_ESCAPE){dialog.dismiss();return true;}
            if(key==KeyEvent.KEYCODE_F3||key==KeyEvent.KEYCODE_ENTER){move(!e.isShiftPressed());return true;}
            return false;
        });
        query.setOnEditorActionListener((v,id,e)->{
            if(id!=EditorInfo.IME_ACTION_SEARCH)return false;
            move(true);return true;
        });
        query.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){}
            public void afterTextChanged(Editable s){
                stop();result=null;display();
                if(s.length()>0)main.postDelayed(lookup,150);
            }
        });
        query.setText(seed);query.selectAll();
        dialog.show();
        query.requestFocus();
    }
    private void stop(){
        main.removeCallbacks(lookup);
        if(worker!=null){worker.interrupt();worker=null;}
    }
    private void search(){
        String needle=query.getText().toString();
        worker=new Thread(()->{
            Thread self=Thread.currentThread();
            TranscriptMatches found=new TranscriptMatches(transcript,needle);
            main.post(()->{
                if(worker!=self)return;
                worker=null;result=found;display();
            });
        },"terminal-find");
        worker.start();
    }
    private void move(boolean forward){
        if(result!=null&&result.count>0){result.step(forward);display();}
    }
    private void display(){
        boolean found=result!=null&&result.count>0;
        previous.setEnabled(found);next.setEnabled(found);copy.setEnabled(found);
        if(!found){
            counter.setText(result!=null?a.getString(R.string.find_none):query.length()==0?"":"…");
            preview.setText("");return;
        }
        counter.setText(a.getString(R.string.find_count,result.index,result.count));
        // Bound TextView layout cost even for very large single-line logs.
        int start=Math.max(0,result.offset-768),end=Math.min(transcript.length(),result.end()+768);
        if(start>0&&Character.isLowSurrogate(transcript.charAt(start)))start--;
        if(end<transcript.length()&&Character.isLowSurrogate(transcript.charAt(end)))end++;
        SpannableString sample=new SpannableString(transcript.substring(start,end));
        int from=result.offset-start,to=result.end()-start;
        sample.setSpan(new BackgroundColorSpan(palette.highlight),from,to,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sample.setSpan(new ForegroundColorSpan(palette.bg),from,to,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        preview.setText(sample);
        scroll.post(()->{
            Layout layout=preview.getLayout();
            if(layout!=null&&from<preview.length()){
                int line=layout.getLineForOffset(from);
                scroll.scrollTo(0,Math.max(0,layout.getLineTop(line)-scroll.getHeight()/3));
            }
        });
    }
}
