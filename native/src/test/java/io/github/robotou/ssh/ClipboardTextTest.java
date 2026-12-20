package io.github.robotou.ssh;

import java.io.*;
import java.nio.charset.StandardCharsets;
import org.junit.Test;
import static org.junit.Assert.*;

public class ClipboardTextTest {
    @Test public void bothDirections() throws Exception {
        String text="👋 中文\n$'\"";
        byte[] bytes=ClipboardText.encode(text);
        ByteArrayOutputStream frame=new ByteArrayOutputStream();
        DataOutputStream send=new DataOutputStream(frame);
        send.writeByte('Y');send.writeInt(bytes.length);send.write(bytes);
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        assertEquals(text,ClipboardText.exchange(new ByteArrayInputStream(frame.toByteArray()),out,null));
        assertEquals("RTC1GK",out.toString("UTF-8"));
        out.reset();
        assertNull(ClipboardText.exchange(new ByteArrayInputStream(new byte[]{'Y','K'}),out,bytes));
        DataInputStream response=new DataInputStream(new ByteArrayInputStream(out.toByteArray()));
        byte[] prefix=new byte[5];response.readFully(prefix);
        assertEquals("RTC1P",new String(prefix,StandardCharsets.US_ASCII));
        assertEquals(bytes.length,response.readInt());
        assertArrayEquals(bytes,response.readAllBytes());
    }
    @Test public void rejectBeforeCopy() throws Exception {
        for(byte[] data:new byte[][]{{'N'},{'Y',0,1,0,1},{'Y',-1,-1,-1,-1},{'Y',0,0,0,1,0},
                {'Y',0,0,0,1,-1},{'Y',0,0,0,2,42}}){
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            assertThrows(IOException.class,()->ClipboardText.exchange(new ByteArrayInputStream(data),out,null));
            assertEquals("RTC1G",out.toString("UTF-8"));
        }
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        assertThrows(IOException.class,()->ClipboardText.exchange(new ByteArrayInputStream(new byte[]{'N'}),out,new byte[]{1}));
        assertEquals("RTC1P",out.toString("UTF-8"));
        assertThrows(IOException.class,()->ClipboardText.encode("汉".repeat(30000)));
    }
}
