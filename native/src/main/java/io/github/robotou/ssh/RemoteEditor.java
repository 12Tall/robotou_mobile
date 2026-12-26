package io.github.robotou.ssh;

import android.app.AlertDialog;
import android.graphics.Typeface;
import android.text.*;
import android.widget.*;
import static io.github.robotou.ssh.NativeActivity.palette;

/** The editable draft stays in memory through review, transfer failures and disconnects. */
final class RemoteEditor extends TextEditor {
    private final RemoteBrowser browser;
    final RemoteDocument original;
    private AlertDialog review;

    RemoteEditor(NativeActivity a,RemoteBrowser browser,RemoteDocument file){
        super(a,file,R.string.review_changes);
        this.browser=browser;original=file;
    }
    @Override void closed(){browser.editorClosed(this);}
    @Override void save(String edited,byte[] encoded){
        if(original.text.equals(edited)){state(false,a.getString(R.string.no_changes));return;}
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
        ScrollView scroll=new ScrollView(a.owner());scroll.addView(diff);
        body.addView(scroll,new LinearLayout.LayoutParams(-1,a.dp(300)));
        review=new HandedDialog(a.owner()).setTitle(R.string.review_changes).setView(body)
                .setNegativeButton(android.R.string.cancel,null)
                .setPositiveButton(R.string.save,(d,w)->{
                    if(disconnected||!dialog.isShowing())return;
                    state(true,a.getString(R.string.transfer_busy));
                    browser.save(this,edited);
                }).show();
    }
    void disconnect(){
        disconnected=true;
        if(review!=null)review.dismiss();
        state(false,a.getString(R.string.edit_disconnected));
    }
    @Override void close(){
        if(review!=null)review.dismiss();
        super.close();
    }
}
