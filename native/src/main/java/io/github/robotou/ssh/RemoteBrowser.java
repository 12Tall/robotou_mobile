package io.github.robotou.ssh;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.*;
import android.provider.OpenableColumns;
import android.text.format.Formatter;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import static io.github.robotou.ssh.NativeActivity.*;
import static io.github.robotou.ssh.RemoteFiles.*;

final class RemoteBrowser {
    private final NativeActivity a;
    private final Tab tab;
    private final SshConnection ssh;
    private final AlertDialog dialog;
    private final TextView path,status;
    private final ListView list;
    private final Button up,upload,mkdir,refresh;
    private String dir,download;
    private Uri clip;
    private int picker;
    private List<Entry> entries=Collections.emptyList();
    private final Handler main=new Handler(Looper.getMainLooper());
    private volatile Thread worker;
    private volatile RemoteFiles channel;
    private long lastUpdate;
    private final Runnable timeout=this::timedOut;
    private void timedOut(){if(worker!=null){close();a.toast(a.getString(R.string.transfer_timeout));}}

    RemoteBrowser(NativeActivity a,Tab tab,SshConnection ssh,Uri clip,String selected){
        this.a=a;this.tab=tab;this.ssh=ssh;this.clip=clip;
        LinearLayout body=a.box(false),bar=a.controls();
        body.addView(a.text(address(tab.host),14,palette.highlight));
        path=a.text("",15,palette.ink);path.setMaxLines(4);body.addView(path);
        up=a.button("↑",()->load(dir.substring(0,Math.max(1,dir.lastIndexOf('/')))));
        up.setContentDescription(a.getString(R.string.parent_folder));
        refresh=a.button("↻",()->load(dir));refresh.setContentDescription(a.getString(R.string.refresh));
        mkdir=a.button(a.getString(R.string.new_item),this::mkdir);
        upload=a.button(clip==null?a.getString(R.string.upload):a.getString(R.string.send_here),this::choose);
        for(Button b:new Button[]{up,refresh,mkdir,upload}){
            b.setPadding(a.dp(3),0,a.dp(3),0);
            if(b==mkdir||b==upload)a.expand(bar,b);
            else bar.addView(b);
        }
        body.addView(bar);
        status=a.text("",13,palette.mute);status.setMaxLines(4);body.addView(status);
        list=new ListView(a);body.addView(list,new LinearLayout.LayoutParams(-1,a.dp(320)));
        list.setOnItemClickListener((p,v,i,id)->{if(ready()){
            Entry e=entries.get(i);
            if(e.dir)load(join(dir,e.name));else actions(e);
        }});
        list.setOnItemLongClickListener((p,v,i,id)->{if(ready())actions(entries.get(i));return true;});
        dialog=new HandedDialog(a).setTitle(clip==null?a.getString(R.string.remote_files):a.getString(R.string.choose_destination))
                .setView(body).setNegativeButton(android.R.string.cancel,null).show();
        dialog.setOnDismissListener(d->cancel());
        dialog.setOnKeyListener((d,key,event)->{
            if(event.getAction()!=KeyEvent.ACTION_DOWN||event.getRepeatCount()!=0)return false;
            if(key==KeyEvent.KEYCODE_ESCAPE){close();return true;}
            if(!ready())return false;
            int i=list.getSelectedItemPosition();
            if(key==KeyEvent.KEYCODE_F5)load(dir);
            else if(key==KeyEvent.KEYCODE_N)mkdir();
            else if(i>=0&&key==KeyEvent.KEYCODE_F2)rename(entries.get(i));
            else if(i>=0&&key==KeyEvent.KEYCODE_FORWARD_DEL)delete(entries.get(i));
            else return false;
            return true;
        });
        load(tab.directory,selected);
    }
    private boolean validSession(){return dialog.isShowing()&&a.matches(tab,ssh);}
    private boolean ready(){return validSession()&&worker==null&&picker==0&&dir!=null;}
    void close(){dialog.dismiss();cancel();}
    private void cancel(){
        main.removeCallbacks(timeout);
        Thread thread=worker;worker=null;
        if(thread!=null)thread.interrupt();
        RemoteFiles f=channel;
        if(f!=null)new Thread(f::close,"sftp-close").start();
    }
    private void controls(boolean enabled){
        up.setEnabled(enabled&&dir!=null&&!"/".equals(dir));
        refresh.setEnabled(enabled);
        upload.setEnabled(enabled&&dir!=null);
        mkdir.setEnabled(enabled&&dir!=null);
        list.setEnabled(enabled&&dir!=null);
    }
    private void progress(long bytes){
        long now=SystemClock.elapsedRealtime();
        if(now-lastUpdate<250)return;
        lastUpdate=now;
        Thread current=Thread.currentThread();
        main.post(()->{
            if(current!=worker)return;
            main.removeCallbacks(timeout);main.postDelayed(timeout,60000);
            status.setText(Formatter.formatFileSize(a,bytes));
        });
    }
    private interface Task {Runnable run(RemoteFiles files) throws Exception;}
    private void run(Task task){
        if(!validSession()||worker!=null||picker!=0)return;
        controls(false);status.setText(a.getString(R.string.transfer_busy));
        main.postDelayed(timeout,60000);
        worker=new Thread(()->{
            Thread current=Thread.currentThread();
            Runnable success=null;
            String error=a.getString(R.string.sftp_failed);
            try(RemoteFiles files=new RemoteFiles(ssh.onlineSession())){
                channel=files;
                if(current!=worker)return;
                files.connect();
                if(current!=worker||!a.trusted(ssh))return;
                success=task.run(files);
            }catch(java.nio.file.FileAlreadyExistsException exists){
                error=a.getString(R.string.name_exists);
            }catch(Exception ignored){
                // Remote errors and local URIs stay private.
            }finally{
                channel=null;
                Runnable done=success;String failure=error;
                main.post(()->{
                    if(current!=worker)return;
                    main.removeCallbacks(timeout);worker=null;
                    if(!validSession()){close();return;}
                    controls(true);
                    if(done!=null)done.run();
                    else{
                        if(dir==null)tab.directory="";
                        status.setText(failure);
                    }
                });
            }
        },"sftp");
        worker.start();
    }
    private void load(String target){load(target,null);}
    private void load(String target,String selected){
        run(f->{
            String next=target==null||target.isEmpty()?f.home():target;
            List<Entry> result=f.list(next);
            // Formatting thousands of sizes can take longer than the directory request.
            List<String> rows=new ArrayList<>(result.size());
            for(Entry e:result){
                if(Thread.currentThread().isInterrupted())throw new InterruptedException();
                rows.add((e.dir?"▸  ":e.regular?"":"↗  ")+e.name+
                        (e.regular?"   ·   "+Formatter.formatFileSize(a,e.size):""));
            }
            return ()->{
                dir=tab.directory=next;path.setText(next);entries=result;
                list.setAdapter(new ArrayAdapter<>(a,android.R.layout.simple_list_item_1,rows));
                controls(true);
                status.setText(clip!=null?a.getString(R.string.upload_hint):
                    f.truncated?a.getString(R.string.file_limit):
                    rows.isEmpty()?a.getString(R.string.empty_folder):
                    a.getString(R.string.file_actions));
                // Look up a selection from the sidebar in a fresh listing.
                if(selected!=null)for(Entry e:entries)if(e.name.equals(selected)){actions(e);break;}
            };
        });
    }
    private void mkdir(){
        if(!ready())return;
        a.prompt(a.getString(R.string.new_folder),a.getString(R.string.name),"",value->{
            if(!valid(value))return false;
            run(f->{f.mkdir(join(dir,value));return ()->load(dir);});return true;
        });
    }
    private void actions(Entry e){
        String rename=a.getString(R.string.rename),remove=a.getString(R.string.delete),paste=a.getString(R.string.paste_path);
        String name=join(dir,e.name);
        if(e.regular)a.menu(e.name,new String[]{a.getString(R.string.preview),a.getString(R.string.download),paste,rename,remove},
                ()->{if(validSession())a.showPreview(tab,name,true);},()->pick(e.name),()->paste(name),()->rename(e),()->delete(e));
        else a.menu(e.name,new String[]{paste,rename,remove},()->paste(name),()->rename(e),()->delete(e));
    }
    private void rename(Entry e){
        a.prompt(a.getString(R.string.rename),a.getString(R.string.name),e.name,value->{
            if(!valid(value))return false;
            if(!value.equals(e.name))run(f->{f.rename(join(dir,e.name),join(dir,value));return ()->load(dir);});
            return true;
        });
    }
    private void delete(Entry e){
        String full=join(dir,e.name);
        a.ask(a.getString(R.string.delete_remote),address(tab.host)+"\n"+full+"\n"+
                a.getString(R.string.delete_remote_warning),
                ()->run(f->{f.delete(full,e.dir);return ()->load(dir);}));
    }
    private void paste(String full){
        if(!validSession())return;
        close();tab.buffer.paste(quoted(full));a.pane.requestFocus();
    }
    private void choose(){
        if(!ready())return;
        if(clip==null)pick(null);else prepare(clip);
    }
    private void pick(String name){
        if(!ready())return;
        download=name;
        Intent intent=new Intent(name==null?Intent.ACTION_OPEN_DOCUMENT:Intent.ACTION_CREATE_DOCUMENT)
                .setType(name==null?"*/*":"application/octet-stream").addCategory(Intent.CATEGORY_OPENABLE);
        if(name!=null)intent.putExtra(Intent.EXTRA_TITLE,name);
        picker=a.nextDocumentRequest();
        try{a.startActivityForResult(intent,picker);}
        catch(ActivityNotFoundException unavailable){picker=0;a.toast(a.getString(R.string.no_picker));}
    }
    void result(int request,int result,Intent data){
        if(request!=picker||picker==0)return;
        picker=0;
        if(!ready()||result!=Activity.RESULT_OK||data==null)return;
        Uri uri=data.getData();
        if(uri==null||!"content".equals(uri.getScheme()))return;
        if(download==null){prepare(uri);return;}
        String full=join(dir,download);
        run(f->{
            try(OutputStream out=a.getContentResolver().openOutputStream(uri,"wt")){
                f.download(full,out,this::progress);
            }
            return ()->status.setText(a.getString(R.string.downloaded));
        });
    }
    private void prepare(Uri uri){
        if(!ready())return;
        String destination=dir;
        controls(false);main.postDelayed(timeout,30000);
        worker=new Thread(()->{
            Thread current=Thread.currentThread();
            String name=null;
            try(Cursor c=a.getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){
                if(c!=null&&c.moveToFirst())name=c.getString(0);
            }catch(RuntimeException ignored){}
            String initial=name!=null&&valid(name)?name:"upload-"+System.currentTimeMillis();
            main.post(()->{
                if(current!=worker||!validSession())return;
                main.removeCallbacks(timeout);worker=null;controls(true);
                a.prompt(a.getString(R.string.upload_to,destination),a.getString(R.string.filename),initial,value->{
                    if(!valid(value))return false;
                    run(f->{
                        try(InputStream in=a.getContentResolver().openInputStream(uri)){
                            f.upload(destination,value,in,this::progress);
                        }
                        return ()->uploaded(join(destination,value));
                    });
                    return true;
                });
            });
        },"file-name");
        worker.start();
    }
    private void uploaded(String full){
        clip=null;upload.setText(a.getString(R.string.upload));dialog.setTitle(a.getString(R.string.remote_files));
        load(dir);
        new HandedDialog(a).setTitle(a.getString(R.string.uploaded)).setMessage(address(tab.host)+"\n"+full)
                .setNegativeButton(android.R.string.cancel,null)
                .setPositiveButton(a.getString(R.string.paste_path),(d,w)->paste(full)).show();
    }
}
