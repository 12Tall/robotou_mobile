package io.github.robotou.remote;

import com.fazecast.jSerialComm.SerialPort;
import java.io.*;
import java.util.function.BooleanSupplier;

/** Serial-only session. The phone cannot select a computer device or send HID reports here. */
final class SerialBridge {
    interface Port extends Closeable {
        int transfer(byte[] buffer,int count) throws IOException;
    }
    static Port local(SerialPort port,int baud) throws IOException {
        if(!Pairing.validBaud(baud)||!port.setComPortParameters(baud,8,SerialPort.ONE_STOP_BIT,SerialPort.NO_PARITY)
                ||!port.setComPortTimeouts(SerialPort.TIMEOUT_NONBLOCKING,0,0)||!port.openPort())
            throw new IOException("Cannot open selected port");
        return new Port(){
            public int transfer(byte[] bytes,int count) throws IOException {
                if(count>0&&port.writeBytes(bytes,count)!=count)throw new IOException("Incomplete serial write");
                int available=port.bytesAvailable();
                if(available<0)throw new IOException("Port disconnected");
                return available==0?0:port.readBytes(bytes,Math.min(available,bytes.length));
            }
            public void close(){port.closePort();}
        };
    }
    static void run(Port port,DataInputStream in,DataOutputStream out,BooleanSupplier stopped) throws IOException {
        try(port){
            if(port==null||stopped.getAsBoolean()){out.writeByte(0);out.flush();return;}
            byte[] bytes=new byte[Pairing.MAX_SERIAL];
            out.writeByte(1);out.flush();
            while(!stopped.getAsBoolean()){
                int count=in.readUnsignedShort();
                if(count>bytes.length)throw new IOException("Serial frame size");
                in.readFully(bytes,0,count);
                if(stopped.getAsBoolean())return;
                int n=port.transfer(bytes,count);
                if(n<0||n>bytes.length)throw new IOException("Serial read failed");
                out.writeShort(n);out.write(bytes,0,n);out.flush();
            }
        }
    }
}
