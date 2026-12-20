package io.github.robotou.remote;

import java.io.*;
import java.net.*;
import javax.net.ssl.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;

/** One visible desktop window, one selected adapter, one explicitly approved phone. */
final class Receiver implements AutoCloseable {
    final Pairing pairing;
    private final SSLServerSocket listener;
    private final ScheduledExecutorService timer=Executors.newSingleThreadScheduledExecutor();
    private volatile SSLSocket peer;
    private volatile boolean stopped;
    Receiver(InetAddress ip,InetAddress broadcast) throws Exception {
        Identity identity=new Identity();
        pairing=new Pairing(ip.getHostAddress(),identity.pin);
        listener=(SSLServerSocket)identity.tls.getServerSocketFactory().createServerSocket();
        listener.setReuseAddress(true);
        try{listener.bind(new InetSocketAddress(pairing.address,Pairing.PORT),1);}
        catch(IOException failed){listener.close();throw failed;}
        if(broadcast!=null)timer.scheduleWithFixedDelay(()->advertise(broadcast),0,2,TimeUnit.SECONDS);
    }
    private void advertise(InetAddress broadcast){
        byte[] data=Pairing.BEACON.getBytes(StandardCharsets.US_ASCII);
        try(DatagramSocket socket=new DatagramSocket(new InetSocketAddress(pairing.address,0))){
            socket.setBroadcast(true);
            socket.send(new DatagramPacket(data,data.length,broadcast,Pairing.PORT));
        }catch(IOException ignored){/* QR and manual entry still work without broadcasts. */}
    }
    interface Window {
        default SerialBridge.Port serial(String ip,int code,int baud) throws Exception {return null;}
        boolean confirm(String ip,int code,boolean mirror);
        DesktopFrames.Source share() throws Exception;
        Controls.Sink ready() throws Exception;
    }
    void serve(Window window) throws Exception {
        while(!stopped){
            try(SSLSocket socket=(SSLSocket)listener.accept()){
                peer=socket;
                if(stopped)return;
                InetAddress ip=socket.getInetAddress();
                if(!ip.isSiteLocalAddress()&&!ip.isLinkLocalAddress())continue;
                socket.setTcpNoDelay(true);
                socket.setSoTimeout(5000);
                DataInputStream in=new DataInputStream(socket.getInputStream());
                DataOutputStream out=new DataOutputStream(new BufferedOutputStream(socket.getOutputStream(),512));
                int code,mode,baud=0;
                try{
                    socket.startHandshake();
                    mode=in.readInt();
                    if(mode!=Pairing.MAGIC&&mode!=Pairing.MIRROR&&mode!=Pairing.SERIAL)continue;
                    code=in.readInt();
                    if(code<100000||code>999999)continue;
                    if(mode==Pairing.SERIAL&&!Pairing.validBaud(baud=in.readInt()))continue;
                }catch(IOException failed){continue;}
                timer.shutdownNow();
                listener.close();
                if(mode==Pairing.SERIAL){
                    SerialBridge.run(window.serial(ip.getHostAddress(),code,baud),in,out,()->stopped);
                    return;
                }
                session(window,ip.getHostAddress(),code,mode==Pairing.MIRROR,in,out,()->stopped);
                return;
            }finally{peer=null;}
        }
    }
    static void session(Window window,String ip,int code,boolean mirror,DataInputStream in,DataOutputStream out,
                        java.util.function.BooleanSupplier stopped) throws Exception {
        if(!window.confirm(ip,code,mirror)||stopped.getAsBoolean()){
            out.writeByte(0);out.flush();return;
        }
        try(Controls controls=new Controls(window.ready());
            DesktopFrames frames=mirror?new DesktopFrames(window.share(),out,stopped):null){
            out.writeByte(1);out.flush();
            while(!stopped.getAsBoolean())readReport(in,out,controls,frames);
        }
    }
    static void readReport(DataInputStream in,DataOutputStream out,Controls controls,DesktopFrames frames) throws IOException {
        switch(in.readUnsignedByte()){
            case 1 -> {byte[] keys=new byte[8];in.readFully(keys);controls.keyboard(keys);}
            case 2 -> {byte[] mouse=new byte[4];in.readFully(mouse);controls.mouse(mouse);}
            case Pairing.FRAME -> {
                if(frames==null)throw new IOException("Screen not shared");
                frames.request();
            }
            case Pairing.PING -> {
                long sent=in.readLong();
                synchronized(out){
                    out.writeByte(Pairing.PING);out.writeLong(sent);out.writeBoolean(controls.caps());out.flush();
                }
            }
            default -> throw new IOException("Unsupported input");
        }
    }
    @Override public void close(){
        stopped=true;
        timer.shutdownNow();
        try{listener.close();}catch(IOException ignored){}
        SSLSocket socket=peer;
        if(socket!=null)try{socket.close();}catch(IOException ignored){}
    }
}
