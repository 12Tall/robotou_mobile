package io.github.robotou.ssh;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;
import java.util.Locale;
import java.util.function.IntSupplier;
import java.io.*;

/** One-shot picker grants only. Save As never writes through the URI we opened. */
final class LocalDocuments {
    private final NativeWidgets a;
    private final IntSupplier nextRequest;
    private final Runnable done;
    private TextEditor editor;
    private AlertDialog loading;
    private Thread reader;
    private int request;
    private byte[] pending;
    private Uri source;

    LocalDocuments(NativeWidgets a,IntSupplier nextRequest,Runnable done){
        this.a=a;this.nextRequest=nextRequest;this.done=done;
    }
    void show(){
        a.menu(a.getString(R.string.text_editor),new String[]{a.getString(R.string.new_item),a.getString(R.string.open)},
                ()->edit(new TextDocument()),()->pick(null));
    }
    private void edit(TextDocument file){
        editor=new TextEditor(a,file,R.string.editor_save_as){
            @Override void save(String edited,byte[] encoded){
                pending=encoded;
                pick(file.path);
            }
            @Override void closed(){editor=null;source=null;pending=null;done.run();}
        };
    }
    private void pick(String name){
        Intent picker=new Intent(name==null?Intent.ACTION_OPEN_DOCUMENT:Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
        if(name!=null){
            int dot=name.lastIndexOf('.');
            String ext=dot<0?"":name.substring(dot+1).toLowerCase(Locale.ROOT);
            String mime=MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
            picker.setType(mime==null?"application/octet-stream":mime);
            picker.putExtra(Intent.EXTRA_TITLE,name);
        }
        request=nextRequest.getAsInt();
        try{a.owner().startActivityForResult(picker,request);}
        catch(ActivityNotFoundException unavailable){
            pending=null;request=0;
            a.toast(a.getString(R.string.no_picker));
        }
    }
    void result(int code,int result,Intent data){
        if(request==0||code!=request)return;
        request=0;
        byte[] bytes=pending;pending=null;
        if(result!=Activity.RESULT_OK||data==null)return;
        Uri uri=data.getData();
        if(uri==null||!"content".equals(uri.getScheme())||uri.equals(source)){
            a.toast(a.getString(R.string.editor_io_error));return;
        }
        if(bytes==null)open(uri);
        else write(uri,bytes);
    }
    void open(Uri uri){
        loading=new HandedDialog(a.owner()).setMessage(R.string.transfer_busy)
                .setNegativeButton(android.R.string.cancel,(d,w)->cancelRead())
                .setOnCancelListener(d->cancelRead()).show();
        reader=new Thread(()->{
            Thread self=Thread.currentThread();
            try{
                ContentResolver resolver=a.owner().getContentResolver();
                String name="note.txt";
                try(Cursor c=resolver.query(uri,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){
                    if(c!=null&&c.moveToFirst()&&!c.isNull(0))name=c.getString(0);
                }
                TextDocument file;
                try(InputStream in=resolver.openInputStream(uri)){
                    if(in==null)throw new IOException();
                    byte[] bytes=PreviewContent.read(in,PreviewContent.TEXT_LIMIT,false);
                    try{file=new TextDocument(name,bytes);}
                    catch(IOException invalid){throw new TextDocument.Unsupported();}
                }
                a.owner().runOnUiThread(()->{
                    if(reader!=self)return;
                    stopReading();source=uri;edit(file);
                });
            }catch(IOException|RuntimeException error){
                a.owner().runOnUiThread(()->{
                    if(reader!=self)return;
                    stopReading();
                    a.toast(a.getString(error instanceof PreviewContent.TooLarge||error instanceof TextDocument.Unsupported?
                            R.string.edit_unsupported:R.string.editor_io_error));
                    done.run();
                });
            }
        },"editor-open");
        reader.start();
    }
    private void write(Uri uri,byte[] bytes){
        TextEditor page=editor;
        page.state(true,a.getString(R.string.transfer_busy));
        new Thread(()->{
            try(OutputStream out=a.owner().getContentResolver().openOutputStream(uri,"wt")){
                if(out==null)throw new IOException();
                out.write(bytes);
            }catch(IOException|RuntimeException error){
                a.owner().runOnUiThread(()->{
                    if(editor==page)page.state(false,a.getString(R.string.editor_io_error));
                });
                return;
            }
            a.owner().runOnUiThread(()->{
                if(editor!=page)return;
                page.close();
                a.toast(a.getString(R.string.edit_saved));
            });
        },"editor-save").start();
    }
    private void cancelRead(){stopReading();done.run();}
    private void stopReading(){
        if(reader!=null){reader.interrupt();reader=null;}
        if(loading!=null){loading.dismiss();loading=null;}
    }
    void close(){
        stopReading();
        if(editor!=null){editor.close();editor=null;}
    }
}
