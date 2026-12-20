package io.github.robotou.ssh;

import org.junit.Test;
import static org.junit.Assert.*;
import static java.nio.charset.StandardCharsets.UTF_8;

public class SerialCodecTest {
    @Test public void textIsIncremental(){
        SerialCodec codec=new SerialCodec();
        assertEquals("",codec.decode(new byte[]{(byte)0xe4},false));
        assertEquals("中",codec.decode(new byte[]{(byte)0xb8,(byte)0xad},false));
        assertArrayEquals("状态\r\n".getBytes(UTF_8),SerialCodec.encode("状态",false,"\r\n"));
    }
    @Test public void hexIsExact(){
        byte[] data=SerialCodec.encode("00 ff A0",true,"\r\n");
        assertArrayEquals(new byte[]{0,-1,-96},data);
        assertEquals("00 FF A0 ",new SerialCodec().decode(data,true));
        for(String bad:new String[]{"A","GG","--"," "})
            assertThrows(IllegalArgumentException.class,()->SerialCodec.encode(bad,true,""));
    }
}
