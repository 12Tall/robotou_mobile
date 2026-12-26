package io.github.robotou.ssh;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.text.*;
import android.text.style.CharacterStyle;
import android.text.style.UpdateAppearance;
import android.view.*;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import java.util.Arrays;
import java.util.List;
import static io.github.robotou.ssh.NativeActivity.palette;

/** Let Android own the editable, selection, composing range and undo history. */
@android.annotation.SuppressLint("ViewConstructor") // Constructed with an open document.
final class CodeField extends EditText {
    private static final class Ink extends CharacterStyle implements UpdateAppearance,NoCopySpan {
        private final int color;
        Ink(Syntax.Kind kind){
            color=switch(kind){
                case KEYWORD -> palette.accent;
                case STRING -> palette.highlight;
                case COMMENT -> palette.mute;
                case KEY -> palette==Palette.PAPER?0xff245cb1:0xff92c6ff;
                case VALUE -> palette==Palette.PAPER?0xff883f87:0xffffa1cc;
            };
        }
        @Override public void updateDrawState(TextPaint paint){paint.setColor(color);}
    }

    private final Paint numbers=new Paint(Paint.ANTI_ALIAS_FLAG);
    private int[] lineStarts=new int[128];
    private int lineCount;
    private Syntax syntax;
    private List<Syntax.Token> tokens;
    private Thread worker;
    private final Runnable lookup=this::scan,paint=this::highlight;
    private int paintedStart,paintedEnd;
    Runnable changed;

    CodeField(NativeWidgets a,TextDocument file){
        super(a.owner());
        setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI|EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        setSaveEnabled(false);
        setGravity(Gravity.TOP|Gravity.START);
        setTextSize(15);setTypeface(android.graphics.Typeface.MONOSPACE);
        numbers.setTypeface(getTypeface());numbers.setTextSize(getTextSize()*0.8f);
        numbers.setTextAlign(Paint.Align.RIGHT);numbers.setColor(palette.mute);
        setTextColor(palette.ink);setBackgroundColor(palette.bg);
        setPadding(a.dp(12),a.dp(10),a.dp(12),a.dp(10));
        setVerticalScrollBarEnabled(true);
        setContentDescription(a.getString(R.string.edit_remote));
        setText(file.text);
        syntax=Syntax.detect(file.path,file.text);
        indexLines(file.text);
    }
    Syntax syntax(){return syntax;}
    void syntax(Syntax next){
        syntax=next;
        indexLines(getText());
        refresh(0);
    }
    @Override protected void onAttachedToWindow(){
        super.onAttachedToWindow();
        refresh(0);
    }
    @Override protected void onDetachedFromWindow(){
        cancel();
        super.onDetachedFromWindow();
    }
    @Override protected void onTextChanged(CharSequence s,int start,int before,int count){
        super.onTextChanged(s,start,before,count);
        if(changed!=null)changed.run();
        if(syntax!=null){
            indexLines(s);
            if(isAttachedToWindow())refresh(160);
        }
    }
    // Only logical line starts get numbers. Wrapped rows leave the gutter empty.
    private void indexLines(CharSequence value){
        int gap=getPaddingRight(),left=gap;
        lineCount=0;
        if(syntax!=Syntax.PLAIN&&value.length()<=PreviewContent.TEXT_LIMIT){
            String text=value.toString();
            for(int offset=0;offset>=0;){
                if(lineCount==lineStarts.length)lineStarts=Arrays.copyOf(lineStarts,lineCount*2);
                lineStarts[lineCount++]=offset;
                int newline=text.indexOf('\n',offset);
                if(newline<0)break;
                offset=newline+1;
            }
            left+=gap+(int)Math.ceil(numbers.measureText(String.valueOf(Math.max(99,lineCount))));
        }
        if(left!=getPaddingLeft())setPadding(left,getPaddingTop(),gap,getPaddingBottom());
        invalidate();
    }
    @Override protected void onDraw(Canvas canvas){
        super.onDraw(canvas);
        Layout layout=getLayout();
        if(lineCount==0||layout==null)return;
        int first=layout.getLineForVertical(getScrollY());
        int last=layout.getLineForVertical(getScrollY()+getHeight());
        int index=Arrays.binarySearch(lineStarts,0,lineCount,layout.getLineStart(first));
        if(index<0)index=~index;
        for(int row=first;row<=last&&index<lineCount;row++){
            if(layout.getLineStart(row)!=lineStarts[index])continue;
            canvas.drawText(String.valueOf(++index),getPaddingLeft()-getPaddingRight(),
                    getTotalPaddingTop()+layout.getLineBaseline(row),numbers);
        }
    }
    @Override protected void onScrollChanged(int l,int t,int oldL,int oldT){
        super.onScrollChanged(l,t,oldL,oldT);
        schedulePaint();
    }
    @Override protected void onSizeChanged(int w,int h,int oldW,int oldH){
        super.onSizeChanged(w,h,oldW,oldH);
        schedulePaint();
    }
    private void schedulePaint(){
        if(tokens==null)return;
        removeCallbacks(paint);
        postOnAnimation(paint);
    }
    private void cancel(){
        removeCallbacks(lookup);removeCallbacks(paint);
        if(worker!=null){worker.interrupt();worker=null;}
        tokens=null;
    }
    private void refresh(int delay){
        cancel();
        if(syntax==Syntax.PLAIN||length()>PreviewContent.TEXT_LIMIT)clearInk();
        else postDelayed(lookup,delay);
    }
    private boolean composing(){return BaseInputConnection.getComposingSpanStart(getText())>=0;}
    private void scan(){
        if(composing()){postDelayed(lookup,200);return;}
        String snapshot=getText().toString();
        Syntax language=syntax;
        worker=new Thread(()->{
            Thread self=Thread.currentThread();
            List<Syntax.Token> result=language.scan(snapshot);
            if(!self.isInterrupted())post(()->{
                if(worker!=self)return;
                worker=null;tokens=result;
                paintedStart=paintedEnd=-1;
                highlight();
            });
        },"editor-syntax");
        worker.start();
    }
    private void clearInk(){
        Editable text=getText();
        for(Ink span:text.getSpans(0,text.length(),Ink.class))text.removeSpan(span);
    }
    private void highlight(){
        Layout layout=getLayout();
        if(tokens==null||layout==null||getHeight()==0)return;
        if(composing()){postDelayed(paint,200);return;}
        int top=getScrollY(),height=getHeight();
        int start=layout.getLineStart(layout.getLineForVertical(top));
        int end=layout.getLineEnd(layout.getLineForVertical(top+height));
        if(start>=paintedStart&&end<=paintedEnd)return;
        paintedStart=layout.getLineStart(layout.getLineForVertical(Math.max(0,top-height/2)));
        paintedEnd=layout.getLineEnd(layout.getLineForVertical(top+height+height/2));
        clearInk();
        int lo=0,hi=tokens.size();
        while(lo<hi){
            int mid=(lo+hi)>>>1;
            if(tokens.get(mid).end()<=paintedStart)lo=mid+1;
            else hi=mid;
        }
        Editable text=getText();
        // Bound Android span churn even for minified code on a large display.
        for(int i=lo;i<tokens.size()&&i<lo+1024;i++){
            Syntax.Token token=tokens.get(i);
            if(token.start()>=paintedEnd)break;
            text.setSpan(new Ink(token.kind()),token.start(),token.end(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
    }
    @Override public boolean onTextContextMenuItem(int id){
        return super.onTextContextMenuItem(id==android.R.id.paste?android.R.id.pasteAsPlainText:id);
    }
    void insert(String text){
        int start=getSelectionStart(),end=getSelectionEnd();
        if(start<0||end<0)return;
        requestFocus();
        getText().replace(Math.min(start,end),Math.max(start,end),text);
    }
}
