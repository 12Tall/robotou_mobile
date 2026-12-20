package io.github.robotou.ssh;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

/** One request per authenticated RFCOMM connection. Only length-prefixed UTF-8 text. */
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
    static String exchange(InputStream input,OutputStream output,byte[] outbound) throws IOException {
        DataOutputStream out=new DataOutputStream(output);
        DataInputStream in=new DataInputStream(input);
        out.writeBytes(outbound==null?"RTC1G":"RTC1P");out.flush();
        if(in.readUnsignedByte()!='Y')throw new IOException();
        if(outbound!=null){
            out.writeInt(outbound.length);out.write(outbound);out.flush();
            if(in.readUnsignedByte()!='K')throw new IOException();
            return null;
        }
        int length=in.readInt();
        if(length<=0||length>LIMIT)throw new IOException();
        byte[] data=new byte[length];in.readFully(data);
        String text=decode(data);
        out.writeByte('K');out.flush();
        return text;
    }
}
