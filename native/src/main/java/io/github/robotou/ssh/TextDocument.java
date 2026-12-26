package io.github.robotou.ssh;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;

/** UTF-8 text normalized for editing, with the original byte format for saving. */
class TextDocument {
    static final class Unsupported extends IOException {}
    final String path,text;
    private final String newline;
    private final boolean bom;

    TextDocument(){
        path="note.txt";text="";newline="\n";bom=false;
    }
    TextDocument(String path,byte[] bytes)throws IOException{
        this.path=path;
        String decoded=bytes.length==0?"":PreviewContent.text(bytes);
        bom=decoded.startsWith("\ufeff");
        if(bom)decoded=decoded.substring(1);
        newline=decoded.contains("\r\n")?"\r\n":"\n";
        text=decoded.replace("\r\n","\n");
        if(text.contains("\r")||!text.replace("\n",newline).equals(decoded))throw new Unsupported();
    }
    byte[] encode(String value)throws IOException{
        if(value.contains("\r"))throw new Unsupported();
        String full=(bom?"\ufeff":"")+value.replace("\n",newline);
        ByteBuffer data=StandardCharsets.UTF_8.newEncoder().encode(CharBuffer.wrap(full));
        if(data.remaining()>PreviewContent.TEXT_LIMIT)throw new PreviewContent.TooLarge();
        byte[] bytes=new byte[data.remaining()];
        data.get(bytes);
        if(bytes.length>0)PreviewContent.text(bytes);
        return bytes;
    }
}
