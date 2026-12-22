package io.github.robotou.ssh;

import android.os.Handler;
import android.os.Looper;
import android.view.*;
import android.widget.*;
import java.util.*;
import static io.github.robotou.ssh.NativeActivity.*;
import static io.github.robotou.ssh.RemoteFiles.*;

/** Visible rows only. Expanding a folder reads one level on the current SSH transport. */
final class RemoteTree extends BaseAdapter {
    private static final class Row {
        final String parent,name;
        final int depth;
        final boolean folder;
        boolean expanded;
        Row(String parent,Entry entry,int depth){
            this.parent=parent;name=entry.name;folder=entry.dir;this.depth=depth;
        }
        String path(){return join(parent,name);}
    }
    private final NativeActivity a;
    private final Tab tab;
    private final SshConnection ssh;
    private final List<Row> rows=new ArrayList<>();
    private final Handler main=new Handler(Looper.getMainLooper());
    private final TextView status;
    private final Button refresh;
    private final ListView list;
    private final class Listing extends Thread {
        final Row folder;
        final Workspace workspace=Workspace.of(tab);
        volatile RemoteFiles channel;
        Listing(Row folder){super("sftp-tree");this.folder=folder;}
        @Override public void run(){read(this);}
    }
    private volatile Listing worker;
    private boolean closed;
    private final Runnable timeout=()->{cancel();message(R.string.transfer_timeout);};

    RemoteTree(NativeActivity a,Tab tab,SshConnection ssh,LinearLayout panel){
        this.a=a;this.tab=tab;this.ssh=ssh;
        LinearLayout bar=a.controls();
        Button root=a.button("~",()->browse("",null));
        root.setContentDescription(a.getString(R.string.remote_files));
        bar.addView(root);
        status=a.text("",12,palette.mute);status.setMaxLines(2);a.expand(bar,status);
        refresh=a.button("↻",()->load(null));
        refresh.setContentDescription(a.getString(R.string.refresh));bar.addView(refresh);
        panel.addView(bar);
        list=new ListView(a);list.setAdapter(this);a.expand(panel,list);
        list.setOnItemClickListener((p,v,i,id)->{
            Row row=rows.get(i);
            if(!row.folder)browse(row.parent,row.name);
            else if(row.expanded){
                int end=i+1;
                while(end<rows.size()&&rows.get(end).depth>row.depth)end++;
                rows.subList(i+1,end).clear();row.expanded=false;
                notifyDataSetChanged();message(R.string.remote_files);
            }else load(row);
        });
        list.setOnItemLongClickListener((p,v,i,id)->{
            Row row=rows.get(i);browse(row.parent,row.name);return true;
        });
        load(null);
    }
    private void browse(String dir,String name){
        if(!active(ssh))return;
        a.files(tab,null,dir,name);
    }
    boolean active(SshConnection current){return !closed&&current==ssh&&a.matches(tab,ssh);}
    @Override public int getCount(){return rows.size();}
    @Override public Row getItem(int position){return rows.get(position);}
    @Override public long getItemId(int position){return position;}
    @Override public View getView(int position,View recycled,ViewGroup parent){
        Row row=getItem(position);
        TextView label=recycled instanceof TextView t?t:a.text("",14,palette.ink);
        String prefix=row.folder?(row.expanded?"▾  ":"▸  "):"    ";
        label.setText(android.text.TextUtils.concat(prefix,row.name));
        label.setTextColor(row.folder?palette.highlight:palette.ink);
        label.setPadding(a.dp(8+Math.min(7,row.depth)*12),0,a.dp(6),0);
        label.setMinHeight(a.dp(48));label.setMaxLines(2);label.setGravity(Gravity.CENTER_VERTICAL);
        return label;
    }
    private void message(int text){
        status.setText(text);
        list.setEnabled(worker==null);refresh.setEnabled(worker==null);
    }
    private void load(Row folder){
        if(worker!=null||!active(ssh))return;
        worker=new Listing(folder);
        message(R.string.transfer_busy);
        main.postDelayed(timeout,30000);worker.start();
    }
    private void read(Listing task){
        Row folder=task.folder;
        try(RemoteFiles files=new RemoteFiles(ssh.onlineSession())){
            task.channel=files;
            if(worker!=task)return;
            files.connect();
            if(worker!=task||!a.trusted(ssh))return;
            RemoteFiles.Listing listing=files.listAt(folder==null?null:folder.path(),task.workspace);
            String path=listing.path();
            List<Entry> entries=listing.entries();
            List<Row> children=new ArrayList<>();
            for(Entry e:entries)children.add(new Row(path,e,folder==null?0:folder.depth+1));
            boolean truncated=files.truncated;
            main.post(()->{
                if(!finish(task))return;
                if(folder==null){rows.clear();rows.addAll(children);}
                else{
                    folder.expanded=!children.isEmpty();
                    rows.addAll(rows.indexOf(folder)+1,children);
                }
                notifyDataSetChanged();
                message(truncated?R.string.file_limit:children.isEmpty()?R.string.empty_folder:R.string.remote_files);
            });
        }catch(Exception ignored){
            main.post(()->{if(finish(task))message(R.string.sftp_failed);});
        }finally{task.channel=null;}
    }
    private boolean finish(Thread self){
        if(worker!=self||!active(ssh))return false;
        main.removeCallbacks(timeout);worker=null;return true;
    }
    void close(){closed=true;cancel();}
    private void cancel(){
        main.removeCallbacks(timeout);
        Listing task=worker;worker=null;
        if(task==null)return;
        task.interrupt();
        RemoteFiles files=task.channel;
        if(files!=null)new Thread(files::close,"sftp-tree-close").start();
    }
}
