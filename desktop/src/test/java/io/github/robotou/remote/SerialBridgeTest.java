package io.github.robotou.remote;

import java.io.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class SerialBridgeTest {
    @Test public void noPortNoData() throws Exception {
        var out=new ByteArrayOutputStream();
        var in=new DataInputStream(new ByteArrayInputStream(new byte[]{0,1,42}));
        SerialBridge.run(null,in,new DataOutputStream(out),()->false);
        assertArrayEquals(new byte[]{0},out.toByteArray());
        assertEquals(3,in.available());
        assertFalse(Pairing.validBaud(-1));
    }
    @Test public void partialOrOversizeFrameIsNeverWritten(){
        for(byte[] data:new byte[][]{{0,3,42},{16,1}}){
            boolean[] closed={false};
            SerialBridge.Port port=new SerialBridge.Port(){
                public int transfer(byte[] b,int n){throw new AssertionError();}
                public void close(){closed[0]=true;}
            };
            assertThrows(IOException.class,()->SerialBridge.run(port,new DataInputStream(new ByteArrayInputStream(data)),
                    new DataOutputStream(new ByteArrayOutputStream()),()->false));
            assertTrue(closed[0]);
        }
    }
}
