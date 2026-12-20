package io.github.robotou.ssh;

import android.app.AlertDialog;
import android.os.*;
import com.jcraft.jsch.*;
import java.io.*;

/** One exec channel on an already trusted SSH session. Text travels exclusively via stdin/stdout. */
final class SshClipboard implements AutoCloseable {
    private final NativeActivity a;
    private final NativeActivity.Tab tab;
    private final SshConnection ssh;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final String name;
    private volatile ChannelExec channel;
    private volatile boolean closed;
    private AlertDialog dialog;
    private final Runnable timeout=()->finish(false,null);

    SshClipboard(NativeActivity a,NativeActivity.Tab tab,SshConnection ssh){
        this.a=a;this.tab=tab;this.ssh=ssh;
        name="SSH · "+NativeActivity.address(tab.host);
        dialog=ClipDialog.choose(a,name,review->dialog=review,this::start);
    }
    private void start(byte[] bytes){
        if(closed||!a.matches(tab,ssh))return;
        dialog=new HandedDialog(a).setTitle(name).setMessage(R.string.bt_wait)
            .setNegativeButton(android.R.string.cancel,(d,i)->close()).setOnCancelListener(d->close()).show();
        main.postDelayed(timeout,15000);
        new Thread(()->{
            try{
                ChannelExec exec=(ChannelExec)ssh.onlineSession().openChannel("exec");
                channel=exec;
                if(closed){exec.disconnect();return;}
                String text=exchange(exec,bytes);
                main.post(()->finish(true,text));
            }catch(Exception error){main.post(()->finish(false,null));}
        },"ssh-clipboard").start();
    }
    static String exchange(ChannelExec exec,byte[] outbound) throws Exception {
        boolean get=outbound==null;
        String wl=get?"wl-paste --no-newline --type text":"wl-copy --type 'text/plain;charset=utf-8' >/dev/null 2>&1";
        String x=get?"xclip -selection clipboard -t UTF8_STRING -o":"xclip -selection clipboard -t UTF8_STRING -i >/dev/null 2>&1";
        String mac=get?"pbpaste":"pbcopy";
        exec.setCommand("if command -v "+mac+" >/dev/null; then exec "+mac+
                "; elif [ -n \"$WAYLAND_DISPLAY\" ]; then exec "+wl+
                "; elif [ -n \"$DISPLAY\" ]; then exec "+x+"; else exit 1; fi");
        exec.setInputStream(new ByteArrayInputStream(get?new byte[0]:outbound));
        try(InputStream in=exec.getInputStream()){
            exec.connect(8000);
            ByteArrayOutputStream sink=new ByteArrayOutputStream();
            byte[] buffer=new byte[4096];
            for(int n;(n=in.read(buffer))!=-1;){
                if(sink.size()+n>ClipboardText.LIMIT)throw new IOException();
                sink.write(buffer,0,n);
            }
            while(!exec.isClosed())Thread.sleep(20);
            if(exec.getExitStatus()!=0)throw new IOException();
            return get?ClipboardText.decode(sink.toByteArray()):null;
        }finally{exec.disconnect();}
    }
    private void finish(boolean ok,String text){
        if(closed)return;
        close();
        if(!a.matches(tab,ssh))return;
        if(!ok)ClipDialog.message(a,R.string.clip_error);
        else if(text==null)ClipDialog.message(a,R.string.done);
        else dialog=ClipDialog.received(a,name,text);
    }
    @Override public void close(){
        closed=true;main.removeCallbacks(timeout);
        if(dialog!=null)dialog.dismiss();
        if(channel!=null)channel.disconnect();
    }
}
