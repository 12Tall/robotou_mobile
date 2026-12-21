package io.github.robotou.ssh;

import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.os.*;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import com.termux.view.PreviewTarget;
import java.io.IOException;
import java.util.*;
import static android.view.ViewGroup.LayoutParams.*;
import static io.github.robotou.ssh.NativeActivity.*;

/** A PTY image number is not a filename or even a session-wide ID. Let the user select the source. */
final class CliImages {
    private final NativeActivity a;
    private final Tab tab;
    private final SshConnection ssh;
    private final AlertDialog dialog;
    private final LinearLayout body;
    private final TextView status;
    private final EditText path;
    private final ListView list;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ArrayList<String> paths=new ArrayList<>();
    private Thread worker;
    private RemoteFiles files;
    private final List<String> nearby;
    private final Runnable timeout=()->{cancel();error(R.string.transfer_timeout);};

    CliImages(NativeActivity a,Tab tab,SshConnection ssh,String label,List<String> nearby){
        this.a=a;this.tab=tab;this.ssh=ssh;this.nearby=nearby;
        body=a.box(false);
        body.setPadding(a.dp(16),0,a.dp(16),0);
        body.addView(a.text(address(tab.host),13,palette.highlight));
        body.addView(a.text(a.getString(R.string.cli_hint),14,palette.ink));
        LinearLayout bar=a.controls();
        path=a.input("~/",PreviewTarget.relative(label)?relative(label):"",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        path.setTextDirection(View.TEXT_DIRECTION_LTR);
        a.expand(bar,path);
        bar.addView(a.button(a.getString(R.string.open),()->select(path.getText().toString())));
        body.addView(bar);
        status=a.text("",13,palette.mute);body.addView(status);
        list=new ListView(a);body.addView(list,MATCH_PARENT,a.dp(286));
        list.setOnItemClickListener((p,v,i,id)->select(paths.get(i)));
        String title=a.getString(R.string.cli_images);
        if(PreviewTarget.placeholder(label))title+=" · "+label;
        dialog=new HandedDialog(a).setTitle(title).setView(body)
                .setNegativeButton(android.R.string.cancel,null)
                .setNeutralButton(R.string.refresh,null).create();
        dialog.setOnDismissListener(d->{
            cancel();
            body.removeAllViews();
            a.previewClosed(this);
        });
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->{cancel();sources();});
        sources();
    }
    private String relative(String name){
        String base=tab.directory.isEmpty()?"~":tab.directory;
        return base+(base.endsWith("/")?"":"/")+(name.startsWith("./")?name.substring(2):name);
    }
    private void sources(){
        LinkedHashSet<String> items=new LinkedHashSet<>();
        ArrayList<String> candidates=new ArrayList<>(nearby);
        if(tab.buffer!=null)candidates.addAll(tab.buffer.recentTargets());
        for(String value:candidates){
            if(PreviewTarget.image(value)&&!PreviewTarget.web(value))
                items.add(PreviewTarget.relative(value)?relative(value):value);
            if(items.size()==8)break;
        }
        if(!tab.directory.isEmpty())items.add(tab.directory.endsWith("/")?tab.directory:tab.directory+"/");
        Collections.addAll(items,"~/.codex/generated_images/","~/.claude/image-cache/","~/","~/.codex/sessions/","~/.claude/projects/");
        paths.clear();paths.addAll(items);
        display(new ArrayList<>(paths),a.getString(R.string.cli_sources));
    }
    private void display(List<String> labels,String message){
        status.setText(message);
        list.setEnabled(true);
        list.setAdapter(new ArrayAdapter<>(a,android.R.layout.simple_list_item_1,labels));
    }
    private void select(String value){
        if(worker!=null||!valid())return;
        if(value.isEmpty())value="~/";
        if(!value.startsWith("/")&&!value.startsWith("~/"))value=relative(value);
        if(RemoteFiles.unsafe(value)||value.startsWith("//")){error(R.string.preview_failed);return;}
        path.setText(value);
        String chosen=value;
        if(PreviewTarget.image(value)){
            dialog.dismiss();
            a.showPreview(tab,chosen,false);
        }else if(value.endsWith(".jsonl")){
            a.ask(a.getString(R.string.cli_images),chosen+"\n\n"+a.getString(R.string.cli_read),()->read(chosen,true));
        }else read(chosen,false);
    }
    private boolean valid(){return dialog.isShowing()&&a.current==tab&&a.matches(tab,ssh);}
    private void error(int id){status.setText(id);list.setEnabled(true);}
    private void read(String chosen,boolean transcript){
        if(!valid()||worker!=null)return;
        status.setText(R.string.loading);list.setEnabled(false);
        main.postDelayed(timeout,20000);
        worker=new Thread(()->{
            try(RemoteFiles channel=new RemoteFiles(ssh.onlineSession())){
                synchronized(this){
                    if(Thread.currentThread().isInterrupted())return;
                    files=channel;
                }
                channel.connect();
                if(Thread.currentThread().isInterrupted())return;
                if(transcript){
                    List<byte[]> images=CliTranscript.read(channel.sessionTail(chosen));
                    finish(()->{
                        if(images.isEmpty())error(R.string.cli_none);
                        else showImage(images,0);
                    });
                }else{
                    String folder=channel.expand(chosen);
                    List<RemoteFiles.Entry> entries=channel.list(folder);
                    entries.removeIf(e->!e.dir&&(!e.regular||(!PreviewTarget.image(e.name)&&!e.name.endsWith(".jsonl"))));
                    entries.sort(Comparator.comparingLong((RemoteFiles.Entry e)->e.modified).reversed());
                    finish(()->folder(folder,entries));
                }
            }catch(Exception failure){finish(()->error(R.string.sftp_failed));}
        },"cli-images");
        worker.start();
    }
    private void folder(String folder,List<RemoteFiles.Entry> entries){
        String directory=folder;
        while(directory.length()>1&&directory.endsWith("/"))directory=directory.substring(0,directory.length()-1);
        path.setText(directory);
        ArrayList<String> labels=new ArrayList<>();
        paths.clear();
        if(!directory.equals("/")){
            labels.add("↑  ..");
            paths.add(directory.substring(0,directory.lastIndexOf('/')+1));
        }
        java.text.DateFormat date=java.text.DateFormat.getDateTimeInstance(
                java.text.DateFormat.SHORT,java.text.DateFormat.SHORT);
        for(RemoteFiles.Entry e:entries){
            labels.add(e.name+(e.dir?"/":"")+"\n"+date.format(new Date(e.modified*1000)));
            paths.add(RemoteFiles.join(directory,e.name)+(e.dir?"/":""));
        }
        display(labels,entries.isEmpty()?a.getString(R.string.cli_none):a.getString(R.string.cli_sources));
    }
    private void showImage(List<byte[]> images,int index){
        if(worker!=null||!valid())return;
        status.setText(R.string.loading);
        worker=new Thread(()->{
            try{
                Bitmap image=ContentPreview.decode(images.get(index));
                if(image==null)throw new IOException();
                finish(()->{
                    LinearLayout box=a.box(false),bar=a.controls();
                    box.addView(new PreviewImage(a,image,path.getText().toString()),MATCH_PARENT,
                            a.dp(Math.min(480,a.getResources().getConfiguration().screenHeightDp/2)));
                    Button prev=a.button("‹",()->showImage(images,index-1)),next=a.button("›",()->showImage(images,index+1));
                    prev.setEnabled(index>0);next.setEnabled(index+1<images.size());
                    bar.addView(prev);a.expand(bar,a.text((index+1)+" / "+images.size(),16,palette.ink));bar.addView(next);
                    box.addView(bar);
                    body.removeAllViews();body.addView(box);
                    dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setVisibility(View.GONE);
                });
            }catch(IOException failure){finish(()->{
                error(R.string.preview_failed);
                a.toast(a.getString(R.string.preview_failed));
            });}
        },"cli-decode");
        worker.start();
    }
    private void finish(Runnable action){
        Thread current=Thread.currentThread();
        main.post(()->{
            if(worker!=current)return;
            worker=null;files=null;main.removeCallbacks(timeout);
            if(!valid()){close();return;}
            action.run();
        });
    }
    void close(){dialog.dismiss();cancel();}
    private synchronized void cancel(){
        main.removeCallbacks(timeout);
        Thread current=worker;worker=null;
        if(current!=null)current.interrupt();
        RemoteFiles channel=files;files=null;
        if(channel!=null)new Thread(channel::close,"cli-close").start();
    }
}
