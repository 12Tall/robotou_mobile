package io.github.robotou.remote;

import java.io.*;
import java.net.*;
import java.security.*;
import java.security.cert.*;
import java.util.concurrent.*;
import javax.net.ssl.*;

/** Single-use connection. Callbacks run off the UI thread. No input is buffered before approval. */
public final class InputLink implements AutoCloseable {
    public interface Events {
        void pairing(int number);
        void connected();
        void latency(long millis,boolean caps);
        void frame(byte[] jpeg,int x,int y) throws IOException;
        default void serial(byte[] bytes,boolean sent) throws IOException {throw new IOException("Unexpected serial data");}
        void ended();
    }
    private final Pairing target;
    private final Events events;
    private final boolean mirror;
    private final int baud;
    private final java.util.concurrent.atomic.AtomicBoolean pending=new java.util.concurrent.atomic.AtomicBoolean();
    private final Socket socket=new Socket();
    private final ArrayBlockingQueue<byte[]> queue=new ArrayBlockingQueue<>(64);
    private volatile boolean online,closed;
    private volatile Thread writer;

    public InputLink(Pairing target,boolean mirror,Events events){
        this.target=target;this.mirror=mirror;this.events=events;baud=0;
    }
    public InputLink(Pairing target,int baud,Events events){
        if(!Pairing.validBaud(baud))throw new IllegalArgumentException();
        this.target=target;this.baud=baud;this.events=events;mirror=false;
    }
    public boolean sendSerial(byte[] data){
        return baud!=0&&online&&!closed&&data.length>0&&data.length<=Pairing.MAX_SERIAL&&queue.offer(data.clone());
    }
    // A single outstanding exchange bounds buffering and acknowledges writes before local echo.
    private void exchange(DataInputStream in,DataOutputStream out) throws IOException {
        online=true;events.connected();
        try{
            while(!closed){
                byte[] data=queue.poll(32,TimeUnit.MILLISECONDS);
                if(closed)return;
                out.writeShort(data==null?0:data.length);
                if(data!=null)out.write(data);
                out.flush();
                int size=in.readUnsignedShort();
                if(size>Pairing.MAX_SERIAL)throw new IOException("Serial frame size");
                if(data!=null)events.serial(data,true);
                if(size>0){
                    byte[] bytes=new byte[size];
                    in.readFully(bytes);events.serial(bytes,false);
                }
            }
        }catch(InterruptedException stop){Thread.currentThread().interrupt();}
    }
    // The UI asks for the next frame after presenting this one. No video backlog.
    public void requestFrame(){
        if(online&&!closed&&mirror&&pending.compareAndSet(false,true)
                &&!queue.offer(new byte[]{Pairing.FRAME}))close();
    }
    public void start(){new Thread(this::connect,"input-connect").start();}
    public void send(int type,byte[] data){
        if(baud!=0||!online||closed)return;
        if(!((type==1&&data.length==8)||(type==2&&data.length==4)))throw new IllegalArgumentException();
        byte[] packet=new byte[1+data.length];
        packet[0]=(byte)type;
        System.arraycopy(data,0,packet,1,data.length);
        // A stalled connection must release held keys rather than replaying old input.
        if(!queue.offer(packet))close();
    }
    // The helper creates a single ephemeral self-signed certificate. Public CA roots
    // cannot authenticate it. Only the out-of-band QR or typed fingerprint is trusted.
    @SuppressWarnings("CustomX509TrustManager")
    private SSLContext context() throws GeneralSecurityException {
        X509TrustManager verifier=new X509TrustManager(){
            public X509Certificate[] getAcceptedIssuers(){return new X509Certificate[0];}
            public void checkClientTrusted(X509Certificate[] chain,String type) throws CertificateException {
                throw new CertificateException();
            }
            public void checkServerTrusted(X509Certificate[] chain,String type) throws CertificateException {
                if(chain==null||chain.length!=1||!Pairing.fingerprint(chain[0]).startsWith(target.pin))
                    throw new CertificateException("Pairing mismatch");
                chain[0].checkValidity();
                try{chain[0].verify(chain[0].getPublicKey());}
                catch(GeneralSecurityException bad){throw new CertificateException(bad);}
            }
        };
        SSLContext ctx=SSLContext.getInstance("TLS");
        ctx.init(null,new TrustManager[]{verifier},null);
        return ctx;
    }
    private void connect(){
        try{
            socket.connect(new InetSocketAddress(target.address,Pairing.PORT),5000);
            socket.setTcpNoDelay(true);
            try(SSLSocket tls=(SSLSocket)context().getSocketFactory().createSocket(socket,target.address.getHostAddress(),Pairing.PORT,true)){
                tls.setSoTimeout(6000);
                tls.startHandshake();
                DataOutputStream out=new DataOutputStream(new BufferedOutputStream(tls.getOutputStream(),512));
                DataInputStream in=new DataInputStream(tls.getInputStream());
                int number=100000+new SecureRandom().nextInt(900000);
                out.writeInt(baud!=0?Pairing.SERIAL:mirror?Pairing.MIRROR:Pairing.MAGIC);
                out.writeInt(number);
                if(baud!=0)out.writeInt(baud);
                out.flush();
                events.pairing(number);
                tls.setSoTimeout(50000);
                if(in.readUnsignedByte()!=1||closed)return;
                tls.setSoTimeout(4500);
                if(baud!=0){exchange(in,out);return;}
                writer=new Thread(()->write(out),"input-reports");
                online=true;
                writer.start();
                events.connected();
                while(!closed){
                    int type=in.readUnsignedByte();
                    if(type==Pairing.FRAME&&mirror&&pending.compareAndSet(true,false)){
                        int length=in.readInt();
                        if(length<=0||length>Pairing.MAX_JPEG)throw new IOException("Frame size");
                        int x=in.readUnsignedShort(),y=in.readUnsignedShort();
                        byte[] jpeg=new byte[length];in.readFully(jpeg);
                        events.frame(jpeg,x,y);
                        continue;
                    }
                    if(type!=Pairing.PING)break;
                    long start=in.readLong();
                    boolean caps=in.readBoolean();
                    events.latency(Math.max(0,(System.nanoTime()-start)/1000000),caps);
                }
            }
        }catch(IOException|GeneralSecurityException|SecurityException ignored){
            // The UI reports a disconnection without logging addresses or key reports.
        }finally{close();events.ended();}
    }
    private void write(DataOutputStream out){
        long last=System.nanoTime()-1000000000L;
        try{
            while(!closed){
                long now=System.nanoTime();
                if(now-last>=1000000000L){
                    out.writeByte(Pairing.PING);out.writeLong(now);out.flush();last=now;
                }
                byte[] packet=queue.poll(1000000000L-(now-last),TimeUnit.NANOSECONDS);
                if(packet!=null&&!closed){out.write(packet);out.flush();}
            }
        }catch(IOException|InterruptedException stopped){close();}
    }
    @Override public synchronized void close(){
        if(closed)return;
        closed=true;online=false;queue.clear();
        if(writer!=null)writer.interrupt();
        try{socket.close();}catch(IOException ignored){}
    }
}
