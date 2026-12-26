package io.github.robotou.ssh;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;

/** Each external document has its own lifetime and never starts the SSH home screen. */
public final class TextFileActivity extends Activity implements NativeWidgets {
    private final LocalDocuments documents=new LocalDocuments(this,()->1,this::finish);

    @Override public Activity owner(){return this;}
    @Override protected void attachBaseContext(Context base){
        super.attachBaseContext(Appearance.localized(base));
    }
    @Override protected void onCreate(Bundle saved){
        setTheme(NativeActivity.palette.style);
        super.onCreate(saved);
        NativeActivity.palette.window(this);
        if(Build.VERSION.SDK_INT>=33)setRecentsScreenshotEnabled(false);
        Uri uri=document(getIntent());
        if(uri==null){finish();return;}
        documents.open(uri);
    }
    private static Uri document(Intent intent){
        Uri uri=intent.getData();
        if(!Intent.ACTION_VIEW.equals(intent.getAction())||uri==null||
                !"content".equals(uri.getScheme())||TextUtils.isEmpty(uri.getAuthority()))return null;
        return uri;
    }
    @Override protected void onNewIntent(Intent intent){
        super.onNewIntent(intent);
        // Some callers set SINGLE_TOP. Keep any unsaved edits beneath the new document.
        Uri uri=document(intent);
        if(uri!=null)startActivity(new Intent(this,TextFileActivity.class).setAction(Intent.ACTION_VIEW)
                .setDataAndType(uri,intent.getType()).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        documents.result(request,result,data);
    }
    @Override protected void onDestroy(){
        documents.close();
        super.onDestroy();
    }
}
