package io.github.robotou.ssh;

import java.io.Closeable;
import java.io.IOException;
import java.util.concurrent.ArrayBlockingQueue;
import static io.github.robotou.ssh.HidReports.*;

/** Dedicated HID Gadget interfaces, each with one unnumbered report. */
final class UsbHidSession implements Closeable {
    enum Port {
        KEYS(KEYBOARD,0,8), POINTER(MOUSE,1,4), PAD(GAMEPAD,2,6);
        final int id,length;
        final String path;
        Port(int id,int index,int length){
            this.id=id;this.length=length;path="/dev/hidg"+index;
        }
    }
    interface Output extends Closeable {
        void write(byte[] report) throws IOException;
    }
    interface Open { Output open(Port port) throws IOException; }

    private record Report(Port port,byte[] data){}
    private static final Report STOP=new Report(null,null);
    private final ArrayBlockingQueue<Report> queue=new ArrayBlockingQueue<>(64);
    private final Port[] ports;
    private boolean closed,overflow;

    UsbHidSession(boolean game){
        ports=game?new Port[]{Port.PAD}:new Port[]{Port.KEYS,Port.POINTER};
    }
    synchronized void send(int id,byte[] data){
        if(closed)return;
        for(Port port:ports)if(port.id==id&&port.length==data.length){
            if(!queue.offer(new Report(port,data.clone()))){
                // Never silently lose a key release when the host stops polling.
                overflow=true;
                close();
            }
            return;
        }
        throw new IllegalArgumentException("Invalid USB HID report");
    }
    @Override public synchronized void close(){
        if(closed)return;
        closed=true;
        queue.clear();
        queue.add(STOP);
    }

    // Runs on a single I/O thread. All interfaces must open before enabling input.
    void run(Open devices,Runnable ready) throws IOException {
        Output[] outputs=new Output[Port.values().length];
        boolean enabled=false;
        try{
            for(Port p:ports){
                if(queue.peek()==STOP)return;
                outputs[p.ordinal()]=devices.open(p);
            }
            for(Port p:ports)outputs[p.ordinal()].write(new byte[p.length]);
            if(queue.peek()==STOP)return;
            enabled=true;
            ready.run();
            while(true){
                Report report=queue.take();
                if(report==STOP)break;
                outputs[report.port.ordinal()].write(report.data);
            }
            if(overflow)throw new IOException("USB HID queue full");
        }catch(InterruptedException interrupted){
            Thread.currentThread().interrupt();
            throw new IOException(interrupted);
        }finally{
            close();
            for(Port p:ports){
                Output device=outputs[p.ordinal()];
                if(device==null)continue;
                if(enabled)try{device.write(new byte[p.length]);}catch(IOException ignored){}
                try{device.close();}catch(IOException ignored){}
            }
        }
    }
}
