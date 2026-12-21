package io.github.robotou.ssh;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** One editable, byte-for-byte comparable SFTP snapshot. */
final class RemoteDocument {
    static final class Conflict extends IOException {}
    static final class Unsupported extends IOException {}
    final String path,text;
    final int owner,group,mode,modified;
    private final byte[] source;
    private final String newline;
    private final boolean bom;

    RemoteDocument(String path,byte[] bytes,int owner,int group,int mode,int modified)throws IOException{
        this.path=path;this.owner=owner;this.group=group;this.mode=mode;this.modified=modified;
        this.source=bytes;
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
    boolean same(RemoteDocument next){
        return owner==next.owner&&group==next.group&&mode==next.mode&&modified==next.modified
                &&Arrays.equals(source,next.source);
    }
    // Retain line endings in each line, including a missing final newline.
    String changes(String edited){
        String[] before=text.split("(?<=\\n)"),after=edited.split("(?<=\\n)");
        int first=0,i=before.length,j=after.length;
        while(first<i&&first<j&&before[first].equals(after[first]))first++;
        while(i>first&&j>first&&before[i-1].equals(after[j-1])){i--;j--;}
        StringBuilder out=new StringBuilder("@@ -").append(first+1).append(',').append(i-first)
                .append(" +").append(first+1).append(',').append(j-first).append(" @@\n");
        append(out,before,first,i,"− ");
        append(out,after,first,j,"+ ");
        return out.toString();
    }
    private static void append(StringBuilder out,String[] lines,int start,int end,String prefix){
        for(int i=start;i<end;i++){
            if(lines[i].isEmpty())continue;
            out.append(prefix).append(lines[i]);
            if(!lines[i].endsWith("\n"))out.append(" ⏎̸\n");
        }
    }
}
