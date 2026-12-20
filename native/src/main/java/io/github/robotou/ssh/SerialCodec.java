package io.github.robotou.ssh;

import java.nio.*;
import java.nio.charset.*;
import java.util.Arrays;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Keep partial UTF-8 sequences across reads. Serial read boundaries are not line boundaries. */
final class SerialCodec {
    private static final String HEX="0123456789ABCDEF";
    private final CharsetDecoder decoder=UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPLACE)
            .onUnmappableCharacter(CodingErrorAction.REPLACE);
    private byte[] rest=new byte[0];
    static byte[] encode(String value,boolean hex,String suffix){
        if(!hex)return (value+suffix).getBytes(UTF_8);
        String digits=value.replaceAll("\\s+","");
        if(!digits.matches("([0-9a-fA-F]{2})+"))throw new IllegalArgumentException();
        byte[] data=new byte[digits.length()/2];
        for(int i=0;i<data.length;i++)data[i]=(byte)Integer.parseInt(digits.substring(2*i,2*i+2),16);
        return data;
    }
    String decode(byte[] data,boolean hex){
        if(hex){
            rest=new byte[0];
            StringBuilder s=new StringBuilder(data.length*3);
            for(byte b:data)s.append(HEX.charAt((b&255)>>4)).append(HEX.charAt(b&15)).append(' ');
            return s.toString();
        }
        ByteBuffer bytes=ByteBuffer.allocate(rest.length+data.length);
        bytes.put(rest).put(data).flip();
        CharBuffer chars=CharBuffer.allocate(bytes.remaining());
        decoder.decode(bytes,chars,false);
        rest=Arrays.copyOfRange(bytes.array(),bytes.position(),bytes.limit());
        return chars.flip().toString();
    }
}
