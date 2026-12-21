package io.github.robotou.ssh;

import android.system.ErrnoException;
import android.system.Os;
import android.system.StructPollfd;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import java.io.FileDescriptor;
import java.io.IOException;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import static android.system.OsConstants.*;
import static io.github.robotou.ssh.NativeActivity.*;
import static io.github.robotou.ssh.UsbHidSession.Port;

/** Local gadget only. Never start the network helper, Bluetooth or a privileged process. */
final class UsbGadgetInput {
    // Serialize close/reopen across activity changes so an old release cannot overtake a new press.
    private static final Executor IO=Executors.newSingleThreadExecutor();
    private final BluetoothInputActivity page;
    private final TextView status;
    private final Button action,stop;
    private final boolean game;
    private final Consumer<Boolean> online;
    private UsbHidSession session;
    private int generation;

    UsbGadgetInput(BluetoothInputActivity page,TextView status,Button action,Button stop,
                   boolean game,Consumer<Boolean> online){
        this.page=page;this.status=status;this.action=action;this.stop=stop;
        this.game=game;this.online=online;
        stop.setContentDescription(page.getString(R.string.disconnect));
        stop.setOnClickListener(v->{close();start();});
    }
    String help(){
        String nodes=game?Port.PAD.path:Port.KEYS.path+" + "+Port.POINTER.path;
        return page.getString(R.string.usb_help)+"\n"+nodes+
                (game?"\n"+page.getString(R.string.usb_game_help):"");
    }
    void start(){
        int token=++generation;
        status.setText(game?R.string.usb_game:R.string.usb_keys);
        status.setTextColor(palette.mute);
        action.setVisibility(View.VISIBLE);action.setEnabled(false);
        stop.setVisibility(View.GONE);
        IO.execute(()->{
            int result=probe(game);
            page.getMainExecutor().execute(()->{
                if(generation==token)idle(result);
            });
        });
    }
    // Metadata only. Never open a device or send a report while building the toolbox.
    static int probe(boolean game){
        try{
            if(game)check(Port.PAD);
            else{check(Port.KEYS);check(Port.POINTER);}
            return game?R.string.usb_game:R.string.usb_keys;
        }catch(IOException error){return reason(error);}
        catch(SecurityException denied){return R.string.usb_denied;}
    }
    private void idle(int message){
        status.setText(message);status.setTextColor(palette.mute);
        stop.setVisibility(View.GONE);
        boolean available=message==R.string.usb_game||message==R.string.usb_keys;
        action.setText(available?R.string.bt_enable:R.string.usb_check);
        action.setOnClickListener(v->{if(available)enable();else start();});
        action.setEnabled(true);action.setVisibility(View.VISIBLE);
    }
    private void enable(){
        if(session!=null)return;
        UsbHidSession current=new UsbHidSession(game);
        session=current;
        status.setText(R.string.bt_wait);
        action.setVisibility(View.GONE);stop.setVisibility(View.VISIBLE);
        IO.execute(()->{
            try{
                current.run(Device::new,()->page.getMainExecutor().execute(()->{
                    if(session!=current)return;
                    status.setText(game?R.string.usb_game:R.string.usb_keys);
                    status.setTextColor(palette.highlight);online.accept(true);
                }));
            }catch(IOException error){
                page.getMainExecutor().execute(()->{
                    if(session!=current)return;
                    close();
                    idle(reason(error));
                });
            }
        });
    }
    void send(int id,byte[] report){
        if(session!=null)session.send(id,report);
    }
    void close(){
        generation++;
        if(session!=null){session.close();session=null;}
        online.accept(false);
    }
    private static int reason(IOException error){
        if(error.getCause() instanceof ErrnoException e){
            if(e.errno==ENOENT||e.errno==ENODEV)return R.string.usb_missing;
            if(e.errno==EACCES||e.errno==EPERM)return R.string.usb_denied;
        }
        return R.string.usb_failed;
    }
    private static void check(Port port)throws IOException{
        try{
            if(!S_ISCHR(Os.lstat(port.path).st_mode))throw new ErrnoException("hidg",ENODEV);
            if(!Os.access(port.path,W_OK))throw new ErrnoException("hidg",EACCES);
        }catch(ErrnoException error){throw new IOException(error);}
    }
    private static final class Device implements UsbHidSession.Output {
        private final FileDescriptor fd;
        Device(Port port)throws IOException{
            try{
                fd=Os.open(port.path,O_WRONLY|O_NONBLOCK|O_CLOEXEC|O_NOFOLLOW,0);
                try{
                    if(!S_ISCHR(Os.fstat(fd).st_mode))throw new ErrnoException("hidg",ENODEV);
                }catch(ErrnoException error){close();throw error;}
            }catch(ErrnoException error){throw new IOException(error);}
        }
        @Override public void write(byte[] report)throws IOException{
            try{
                int n;
                try{n=Os.write(fd,report,0,report.length);}
                catch(ErrnoException busy){
                    if(busy.errno!=EAGAIN)throw busy;
                    StructPollfd poll=new StructPollfd();
                    poll.fd=fd;poll.events=(short)POLLOUT;
                    if(Os.poll(new StructPollfd[]{poll},250)!=1||(poll.revents&POLLOUT)==0)
                        throw new IOException("USB HID not ready");
                    n=Os.write(fd,report,0,report.length);
                }
                if(n!=report.length)throw new IOException("Short USB HID report");
            }catch(ErrnoException error){throw new IOException(error);}
        }
        @Override public void close()throws IOException{
            try{Os.close(fd);}catch(ErrnoException error){throw new IOException(error);}
        }
    }
}
