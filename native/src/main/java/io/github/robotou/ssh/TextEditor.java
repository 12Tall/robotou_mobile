package io.github.robotou.ssh;

import android.app.Dialog;
import android.os.Build;
import android.text.*;
import android.text.style.ForegroundColorSpan;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.io.IOException;
import static io.github.robotou.ssh.NativeActivity.palette;

/** Shared editor chrome. Each destination owns its save and confirmation flow. */
abstract class TextEditor {
    final NativeWidgets a;
    final Dialog dialog;
    private final TextDocument file;
    private final CodeField field;
    private final Button close,save,language,colors;
    private final TextView status,path;
    private final HorizontalScrollView tools;
    private final LinearLayout search;
    private final EditText query;
    private final Runnable dirty=this::updatePath;
    private boolean busy;
    boolean disconnected;

    TextEditor(NativeWidgets a,TextDocument file,int saveLabel){
        this.a=a;this.file=file;
        dialog=new Dialog(a.owner(),palette.style){
            @Override public void cancel(){back();}
        };
        dialog.setCanceledOnTouchOutside(false);
        LinearLayout body=a.box(false),header=a.controls();
        header.setBackgroundColor(palette.card);
        close=key("×",android.R.string.cancel,this::back);
        header.addView(close);
        path=a.text(file.path,14,palette.ink);
        path.setSingleLine();path.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        a.expand(header,path);
        save=a.button(a.getString(saveLabel),this::submit);
        save.setMaxWidth(a.dp(160));save.setMaxLines(2);
        header.addView(save);
        body.addView(header);

        field=new CodeField(a,file);
        field.changed=()->{
            path.removeCallbacks(dirty);path.postDelayed(dirty,100);
            if(!busy&&!disconnected)status("");
        };
        a.expand(body,field);
        status=a.text("",13,palette.mute);
        status.setMaxLines(3);status.setVisibility(View.GONE);
        body.addView(status);

        search=a.controls();
        query=a.input(a.getString(R.string.editor_find),"",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        query.setSaveEnabled(false);
        query.setImeOptions(EditorInfo.IME_ACTION_SEARCH|EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING|EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        query.setFilters(new InputFilter[]{new InputFilter.LengthFilter(256)});
        query.setOnEditorActionListener((v,id,e)->{
            if(id!=EditorInfo.IME_ACTION_SEARCH)return false;
            find(true);return true;
        });
        a.expand(search,query);
        search.addView(key("↑",R.string.find_prev,()->find(false)));
        search.addView(key("↓",R.string.find_next,()->find(true)));
        search.addView(key("×",android.R.string.cancel,this::back));
        search.setVisibility(View.GONE);body.addView(search);

        tools=new HorizontalScrollView(a.owner());
        tools.setBackgroundColor(palette.card);
        LinearLayout row=a.box(true);
        language=a.button(buttonLabel(field.syntax()),this::chooseLanguage);
        language.setTextColor(palette.highlight);
        row.addView(language);
        colors=a.button("",this::chooseColors);
        colors.setSingleLine();
        updateColors();
        row.addView(colors);
        row.addView(key("↶",R.string.quick_undo,()->field.onTextContextMenuItem(android.R.id.undo)));
        row.addView(key("↷",R.string.quick_redo,()->field.onTextContextMenuItem(android.R.id.redo)));
        row.addView(a.button(a.getString(R.string.editor_find),this::showSearch));
        row.addView(a.button("Tab",()->field.insert("\t")));
        for(String s:new String[]{"{","}","[","]","(",")","\"","'","/","\\","_","=","$","#",":",";"})
            row.addView(a.button(s,()->field.insert(s)));
        tools.addView(row);
        body.addView(tools);
        dialog.setOnKeyListener((d,key,e)->{
            if(key==KeyEvent.KEYCODE_ESCAPE){
                if(e.getAction()==KeyEvent.ACTION_UP)back();
                return true;
            }
            if(e.getAction()!=KeyEvent.ACTION_DOWN||busy)return false;
            if(e.isCtrlPressed()&&key==KeyEvent.KEYCODE_S){
                if(e.getRepeatCount()==0)submit();
            }else if(e.isCtrlPressed()&&key==KeyEvent.KEYCODE_F)showSearch();
            else if(key==KeyEvent.KEYCODE_F3||key==KeyEvent.KEYCODE_ENTER&&query.hasFocus())find(!e.isShiftPressed());
            else if(key==KeyEvent.KEYCODE_TAB&&field.hasFocus()&&e.hasNoModifiers())field.insert("\t");
            else return false;
            return true;
        });
        Window window=dialog.getWindow();
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        if(Build.VERSION.SDK_INT>=30){
            window.setDecorFitsSystemWindows(false);
            body.setOnApplyWindowInsetsListener((v,i)->{
                var insets=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
                v.setPadding(insets.left,insets.top,insets.right,insets.bottom);
                return WindowInsets.CONSUMED;
            });
        }
        dialog.setContentView(body);
        dialog.setOnDismissListener(d->{path.removeCallbacks(dirty);closed();});
        dialog.show();
        field.requestFocus();
    }
    private Button key(String symbol,int description,Runnable action){
        Button b=a.button(symbol,action);
        b.setTextSize(21);b.setContentDescription(a.getString(description));
        return b;
    }
    private String buttonLabel(Syntax syntax){return label(syntax)+" ▾";}
    private String label(Syntax syntax){return syntax==Syntax.PLAIN?a.getString(R.string.editor_plain):syntax.label;}
    private CharSequence swatch(EditorColors scheme,boolean labeled){
        SpannableString text=new SpannableString(labeled?"●●●  "+a.getString(scheme.label):"●●●");
        int index=0;
        for(Syntax.Kind kind:new Syntax.Kind[]{Syntax.Kind.KEYWORD,Syntax.Kind.FUNCTION,Syntax.Kind.STRING}){
            text.setSpan(new ForegroundColorSpan(scheme.color(kind,palette)),index,index+1,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            index++;
        }
        return text;
    }
    private void updateColors(){
        colors.setVisibility(field.syntax()==Syntax.PLAIN?View.GONE:View.VISIBLE);
        colors.setText(swatch(field.colors(),false));
        colors.setContentDescription(a.getString(R.string.editor_colors)+" · "+a.getString(field.colors().label));
    }
    private void chooseColors(){
        EditorColors[] choices=EditorColors.values();
        CharSequence[] labels=new CharSequence[choices.length];
        for(int i=0;i<choices.length;i++)labels[i]=swatch(choices[i],true);
        new HandedDialog(a.owner()).setTitle(R.string.editor_colors)
                .setSingleChoiceItems(labels,field.colors().ordinal(),(d,index)->{
                    Appearance.editorColors(a.owner(),choices[index]);
                    field.colors(choices[index]);
                    updateColors();
                    d.dismiss();
                }).show();
    }
    private void chooseLanguage(){
        Syntax[] modes=Syntax.values();
        String[] labels=new String[modes.length];
        for(int i=0;i<modes.length;i++)labels[i]=label(modes[i]);
        new HandedDialog(a.owner()).setTitle(R.string.editor_syntax)
                .setSingleChoiceItems(labels,field.syntax().ordinal(),(d,index)->{
                    field.syntax(modes[index]);
                    language.setText(buttonLabel(modes[index]));
                    updateColors();
                    d.dismiss();
                }).show();
    }
    private void showSearch(){
        tools.setVisibility(View.GONE);search.setVisibility(View.VISIBLE);
        query.requestFocus();query.selectAll();
        a.owner().getSystemService(InputMethodManager.class).showSoftInput(query,0);
    }
    private void find(boolean next){
        String needle=query.getText().toString();
        if(needle.isEmpty()){showSearch();return;}
        String text=field.getText().toString();
        int from=next?field.getSelectionEnd():field.getSelectionStart()-needle.length();
        int hit=next?text.indexOf(needle,from):text.lastIndexOf(needle,from);
        if(hit<0)hit=next?text.indexOf(needle):text.lastIndexOf(needle);
        if(hit<0){a.toast(a.getString(R.string.find_none));return;}
        field.requestFocus();
        field.setSelection(hit,hit+needle.length());
        field.bringPointIntoView(hit);
    }
    private boolean unchanged(){return file.text.contentEquals(field.getText());}
    private void updatePath(){path.setText(unchanged()?file.path:"● "+file.path);}
    private void back(){
        if(busy)return;
        if(search.getVisibility()==View.VISIBLE){
            search.setVisibility(View.GONE);tools.setVisibility(View.VISIBLE);field.requestFocus();
        }else if(unchanged())close();
        else a.ask(a.getString(R.string.discard_changes),file.path,this::close);
    }
    private void submit(){
        if(busy||disconnected)return;
        String edited=field.getText().toString().replace("\r\n","\n");
        try{save(edited,file.encode(edited));}
        catch(IOException invalid){status(a.getString(R.string.edit_unsupported));}
    }
    private void status(String message){
        status.setText(message);
        status.setVisibility(message.isEmpty()?View.GONE:View.VISIBLE);
    }
    void state(boolean saving,String message){
        busy=saving;
        field.setEnabled(!busy);close.setEnabled(!busy);
        save.setEnabled(!busy&&!disconnected);
        search.setVisibility(View.GONE);tools.setVisibility(busy?View.GONE:View.VISIBLE);
        status(message);
    }
    abstract void save(String edited,byte[] encoded);
    abstract void closed();
    void close(){dialog.dismiss();}
}
