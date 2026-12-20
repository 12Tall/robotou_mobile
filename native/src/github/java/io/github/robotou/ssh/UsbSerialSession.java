package io.github.robotou.ssh;

import android.hardware.usb.*;
import com.hoho.android.usbserial.driver.UsbSerialPort;
import java.io.IOException;
import java.util.Arrays;
import java.util.concurrent.ArrayBlockingQueue;

/** One worker owns the USB connection and all port operations, including close. */
final class UsbSerialSession implements Runnable {
    interface Listener {
        void connected();
        void data(byte[] bytes,boolean sent);
        void ended();
    }
    final UsbSerialPort port;
    private final int baud;
    private final UsbManager manager;
    private final Listener listener;
    private final ArrayBlockingQueue<byte[]> writes=new ArrayBlockingQueue<>(16);
    private volatile boolean stopped;
    UsbSerialSession(UsbManager manager,UsbSerialPort port,int baud,Listener listener){
        this.manager=manager;this.port=port;this.baud=baud;this.listener=listener;
    }
    boolean send(byte[] data){return !stopped&&writes.offer(data);}
    void close(){stopped=true;writes.clear();}
    @Override public void run(){
        try{
            if(stopped)return;
            UsbDeviceConnection connection=manager.openDevice(port.getDriver().getDevice());
            if(connection==null)return;
            try{
                port.open(connection);
                port.setParameters(baud,8,UsbSerialPort.STOPBITS_1,UsbSerialPort.PARITY_NONE);
                listener.connected();
                byte[] buffer=new byte[4096];
                while(!stopped){
                    byte[] next=writes.poll();
                    if(next!=null&&!stopped){
                        port.write(next,1000);
                        listener.data(next,true);
                    }
                    int count=port.read(buffer,40);
                    if(count>0)listener.data(Arrays.copyOf(buffer,count),false);
                }
            }finally{
                try{if(port.isOpen())port.close();}finally{connection.close();}
            }
        }catch(IOException|RuntimeException badPort){
            // Detach, busy ports and unsupported settings end this session only.
        }finally{listener.ended();}
    }
}
