package io.github.robotou.remote;

import java.io.*;
import java.net.*;
import java.nio.file.*;
import javax.net.ssl.*;

/** Loopback only. Android emulator reaches it as 10.0.2.2. Never inject any desktop events. */
public final class PhoneFixture {
    public static void main(String[] args) throws Exception {
        Identity identity=new Identity();
        try(SSLServerSocket server=(SSLServerSocket)identity.tls.getServerSocketFactory()
                .createServerSocket(Pairing.PORT,1,InetAddress.getByName("127.0.0.1"))){
            server.setSoTimeout(60000);
            Files.writeString(Path.of(args[0]),identity.pin.substring(0,16));
            if(args.length==1)try(SSLSocket socket=(SSLSocket)server.accept()){
                socket.setSoTimeout(7000);
                try{socket.startHandshake();throw new AssertionError("wrong pairing code accepted");}
                catch(SSLException expected){System.out.println("mismatch rejected");}
            }
            try(SSLSocket socket=(SSLSocket)server.accept()){
                socket.setSoTimeout(7000);
                DataInputStream in=new DataInputStream(socket.getInputStream());
                DataOutputStream out=new DataOutputStream(socket.getOutputStream());
                int mode=in.readInt();
                if(args.length==2){
                    if(mode!=Pairing.SERIAL||in.readInt()<100000||in.readInt()!=115200||!args[1].matches("/dev/pts/[0-9]+"))
                        throw new AssertionError("Expected serial session on a test PTY");
                    var port=com.fazecast.jSerialComm.SerialPort.getCommPort(args[1]);
                    try{SerialBridge.run(SerialBridge.local(port,115200),in,out,()->false);}
                    catch(EOFException|SocketException end){System.out.println("Serial fixture disconnected");}
                    if(port.isOpen())throw new AssertionError("Port left open");
                    return;
                }
                if(mode!=Pairing.MAGIC&&mode!=Pairing.MIRROR)throw new AssertionError();
                boolean mirror=mode==Pairing.MIRROR;
                DemoDisplay demo=new DemoDisplay();
                RemoteTest.Sink sink=new RemoteTest.Sink();
                try{
                    Receiver.session(new Receiver.Window(){
                        public boolean confirm(String ip,int code,boolean sharing){
                            return mirror==sharing&&code>=100000&&code<=999999;
                        }
                        public DesktopFrames.Source share(){return demo;}
                        public Controls.Sink ready(){return sink;}
                    },"10.0.2.2",in.readInt(),mirror,in,out,()->false);
                }catch(EOFException|SocketException done){
                    if(!sink.log.containsAll(java.util.List.of("key 65 true","key 65 false",
                            "button 1024 true","button 1024 false")))throw new AssertionError(sink.log);
                    if(mirror!=(demo.count>=2))throw new AssertionError("frame count "+demo.count);
                    System.out.println("Approved input received and released. Test frames "+demo.count);
                }
            }
        }
    }
}
