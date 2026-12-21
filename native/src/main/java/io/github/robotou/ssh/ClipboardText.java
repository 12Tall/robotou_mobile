package io.github.robotou.ssh;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

/** Bounded UTF-8 clipboard text for SSH sessions. */
final class ClipboardText {
    static final int LIMIT=65536;
    static byte[] encode(String text) throws IOException {
        if(text==null||text.isEmpty()||text.length()>LIMIT||text.indexOf(0)>=0)throw new IOException();
        byte[] bytes=text.getBytes(StandardCharsets.UTF_8);
        if(bytes.length>LIMIT||!text.equals(new String(bytes,StandardCharsets.UTF_8)))throw new IOException();
        return bytes;
    }
    static String decode(byte[] data) throws IOException {
        if(data.length==0||data.length>LIMIT)throw new IOException();
        String s=StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(data)).toString();
        if(s.indexOf(0)>=0)throw new IOException();
        return s;
    }
}
