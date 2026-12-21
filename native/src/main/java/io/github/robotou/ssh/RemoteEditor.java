package io.github.robotou.ssh;

import android.app.AlertDialog;
import android.graphics.Typeface;
import android.text.*;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.io.IOException;
import static io.github.robotou.ssh.NativeActivity.palette;

/** The editable draft stays in memory through review, transfer failures and disconnects. */
final class RemoteEditor {
    private final NativeActivity a;
    private final RemoteBrowser browser;
    final RemoteDocument original;
    private final AlertDialog dialog;
    private final EditText field;
    private final TextView status;
    private AlertDialog review;
    private boolean busy,disconnected;

    RemoteEditor(NativeActivity a,RemoteBrowser browser,RemoteDocument file){
        this.a=a;this.browser=browser;original=file;
        LinearLayout body=a.box(false);
        TextView path=a.text(file.path,13,palette.highlight);
        path.setMaxLines(2);path.setEllipsize(TextUtils.TruncateAt.MIDDLE);body.addView(path);
        field=new EditText(a);
        field.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI|EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        field.setSaveEnabled(false);
        field.setGravity(Gravity.TOP|Gravity.START);
        field.setTextSize(14);field.setTypeface(Typeface.MONOSPACE);field.setText(file.text);
        field.setContentDescription(a.getString(R.string.edit_remote));
        body.addView(field,new LinearLayout.LayoutParams(-1,a.dp(340)));
        status=a.text("",13,palette.mute);status.setMaxLines(3);body.addView(status);
        dialog=new HandedDialog(a).setView(body).setCancelable(false)
                .setNegativeButton(android.R.string.cancel,null).setPositiveButton(R.string.review_changes,null).show();
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(v->cancel());
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->review());
        dialog.setOnKeyListener((d,key,e)->{
            if(key==KeyEvent.KEYCODE_BACK||key==KeyEvent.KEYCODE_ESCAPE){
                if(e.getAction()==KeyEvent.ACTION_UP)cancel();
                return true;
            }
            if(e.isCtrlPressed()&&key==KeyEvent.KEYCODE_S){
                if(e.getAction()==KeyEvent.ACTION_DOWN&&e.getRepeatCount()==0)review();
                return true;
            }
            return false;
        });
        dialog.setOnDismissListener(d->browser.editorClosed(this));
    }
    private void cancel(){
        if(busy)return;
        if(original.text.contentEquals(field.getText()))dialog.dismiss();
        else a.ask(a.getString(R.string.discard_changes),original.path,dialog::dismiss);
    }
    private void review(){
        if(busy||disconnected)return;
        String edited=field.getText().toString().replace("\r\n","\n");
        if(original.text.equals(edited)){status.setText(R.string.no_changes);return;}
        try{original.encode(edited);}
        catch(IOException invalid){status.setText(R.string.edit_unsupported);return;}
        LinearLayout body=a.box(false);
        TextView path=a.text(original.path,13,palette.highlight);
        path.setMaxLines(3);body.addView(path);
        String changes=original.changes(edited);
        int start=changes.indexOf('\n')+1,added=changes.indexOf("\n+ ")+1;
        if(added==0)added=changes.length();
        SpannableString lines=new SpannableString(changes);
        if(start<added)lines.setSpan(new android.text.style.ForegroundColorSpan(palette.danger),
                start,added,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if(added<changes.length())lines.setSpan(new android.text.style.ForegroundColorSpan(palette.highlight),
                added,changes.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        TextView diff=a.text("",14,palette.ink);
        diff.setText(lines);
        diff.setEllipsize(null);diff.setTypeface(Typeface.MONOSPACE);
        diff.setTextIsSelectable(true);
        ScrollView scroll=new ScrollView(a);scroll.addView(diff);
        body.addView(scroll,new LinearLayout.LayoutParams(-1,a.dp(300)));
        review=new HandedDialog(a).setTitle(R.string.review_changes).setView(body)
                .setNegativeButton(android.R.string.cancel,null)
                .setPositiveButton(R.string.save,(d,w)->{
                    if(disconnected||!dialog.isShowing())return;
                    state(true,a.getString(R.string.transfer_busy));
                    browser.save(this,edited);
                }).show();
    }
    void state(boolean saving,String message){
        busy=saving;
        field.setEnabled(!busy);
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(!busy);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(!busy&&!disconnected);
        status.setText(message);
    }
    void disconnect(){
        disconnected=true;
        if(review!=null)review.dismiss();
        state(false,a.getString(R.string.edit_disconnected));
    }
    void close(){
        if(review!=null)review.dismiss();
        dialog.dismiss();
    }
}
