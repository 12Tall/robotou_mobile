package io.github.robotou.remote;

import com.google.zxing.*;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import java.awt.event.*;
import java.io.*;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public final class RemoteTest {
    static class Sink implements Controls.Sink {
        List<String> log=new ArrayList<>();
        public void key(int key,boolean down){log.add("key "+key+" "+down);}
        public void mouse(int mask,boolean down){log.add("button "+mask+" "+down);}
        public void move(int x,int y,int wheel){if(x!=0||y!=0||wheel!=0)log.add(x+" "+y+" "+wheel);}
        public boolean caps(){return true;}
    }
    @Test public void pairOnlyLocalIpv4(){
        for(String ip:List.of("0.0.0.0","www.example.org","1.1.1.1","10.1.2","192.168.02.1","172.32.0.1",
                "10.0.0.256","127.0.0.1","::1","10.0.0.1:22","10.2.3.4/"))assertThrows(IllegalArgumentException.class,()->Pairing.local(ip));
        for(String ip:List.of("192.168.42.2","10.0.2.2","172.16.0.2","169.254.1.18"))
            assertEquals(ip,Pairing.local(ip).getHostAddress());
        assertEquals("0123456789ABCDEF",new Pairing("10.1.2.3","0123 4567 89ab cdef").pin);
        assertThrows(IllegalArgumentException.class,()->Pairing.parse("robotou-input:1:10.1.2.3:0123456789ABCDEF"));
        assertThrows(IllegalArgumentException.class,()->Pairing.parse("https://example.org"));
    }
    @Test public void noInputBeforeApproval() throws Exception {
        var in=new DataInputStream(new ByteArrayInputStream(new byte[]{2,1,0,0,0}));
        for(boolean allow:new boolean[]{true,false}){
            ByteArrayOutputStream output=new ByteArrayOutputStream();
            Receiver.session(new Receiver.Window(){
                public boolean confirm(String ip,int code,boolean mirror){return allow;}
                public DesktopFrames.Source share(){throw new AssertionError("No frames before approval");}
                public Controls.Sink ready(){throw new AssertionError("No input on deny or stop");}
            },"192.168.1.1",123456,true,in,new DataOutputStream(output),()->allow);
            assertArrayEquals(new byte[]{0},output.toByteArray());
            assertEquals(5,in.available());
        }
    }
    @Test public void offlineQR() throws Exception {
        Identity identity=new Identity();
        assertNotEquals(identity.pin,new Identity().pin);
        Pairing original=new Pairing("192.168.42.2",identity.pin);
        var image=Assistant.qr(original.qr());
        var source=new RGBLuminanceSource(264,264,image.getRGB(0,0,264,264,null,0,264));
        String decoded=new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(source))).getText();
        assertEquals(original.qr(),Pairing.parse(decoded).qr());
    }
    @Test public void heldKeysAndDisconnect() throws Exception {
        Sink sink=new Sink();
        try(Controls keys=new Controls(sink)){
            byte[] chord={3,0,4,0,0,0,0,0};
            keys.keyboard(chord);keys.keyboard(chord);
            keys.keyboard(new byte[8]);
            keys.mouse(new byte[]{1,3,-4,1});keys.mouse(new byte[]{1,0,0,0});
            keys.keyboard(new byte[]{0,0,41,0,0,0,0,0});
        }
        assertEquals(List.of("key 17 true","key 16 true","key 65 true","key 65 false","key 16 false","key 17 false",
                "button 1024 true","3 -4 1","key 27 true","button 1024 false","key 27 false"),sink.log);
        assertEquals(KeyEvent.VK_0,Controls.code(39));assertEquals(KeyEvent.VK_Z,Controls.code(29));
        assertEquals(KeyEvent.VK_F12,Controls.code(69));assertEquals(KeyEvent.VK_NUMPAD0,Controls.code(98));
        assertEquals(KeyEvent.VK_END,Controls.code(77));assertEquals(KeyEvent.VK_HOME,Controls.code(74));
    }
    @Test public void rejectUnknownAndPartialReports(){
        Sink sink=new Sink();
        try(Controls keys=new Controls(sink)){
            for(byte[] data:new byte[][]{{1,1,2},{2,0,0,0},{3},{Pairing.FRAME},{1,0,0,110,0,0,0,0,0},{2,8,0,0,0}}){
                var in=new DataInputStream(new ByteArrayInputStream(data));
                assertThrows(IOException.class,()->Receiver.readReport(in,new DataOutputStream(OutputStream.nullOutputStream()),keys,null));
            }
            assertTrue(sink.log.isEmpty());
        }
    }
}
