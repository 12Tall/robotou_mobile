package io.github.robotou.ssh;

import java.io.*;
import java.nio.charset.StandardCharsets;
import org.junit.Test;
import static org.junit.Assert.*;

public class ClipboardTextTest {
    @Test public void bothDirections() throws Exception {
        String text="👋 中文\n$'\"";
        byte[] bytes=ClipboardText.encode(text);
        assertEquals(text,ClipboardText.decode(bytes));
        assertArrayEquals(text.getBytes(StandardCharsets.UTF_8),bytes);
    }
    @Test public void rejectBeforeCopy(){
        for(byte[] data:new byte[][]{{},{0},{-1},new byte[ClipboardText.LIMIT+1]})
            assertThrows(IOException.class,()->ClipboardText.decode(data));
        for(String value:new String[]{"",null,"a\0b","汉".repeat(30000)})
            assertThrows(IOException.class,()->ClipboardText.encode(value));
    }
}
