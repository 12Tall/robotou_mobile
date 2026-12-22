package io.github.robotou.ssh;

import java.io.*;
import java.util.Locale;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
/** Remote files only. Determine the viewer without ever resolving a URL. */
final class PreviewContent {
    static final int LIMIT=6*1024*1024;
    static final int TEXT_LIMIT=128*1024;
    static final int DOCUMENT_LIMIT=64*1024*1024;
    static final int MEDIA_LIMIT=256*1024*1024;
    static final class TooLarge extends IOException {}
    enum Kind { BASIC, HTML, MARKDOWN, PDF, AUDIO, VIDEO }
    static Kind kind(String path){
        return switch(path.substring(path.lastIndexOf('.')+1).toLowerCase(Locale.ROOT)){
            case "html","htm","xhtml" -> Kind.HTML;
            case "md","markdown","mdown" -> Kind.MARKDOWN;
            case "pdf" -> Kind.PDF;
            case "mp3","m4a","aac","ogg","oga","opus","flac","wav","amr" -> Kind.AUDIO;
            case "mp4","m4v","webm","mkv","3gp","mov","avi" -> Kind.VIDEO;
            default -> Kind.BASIC;
        };
    }

    static byte[] read(InputStream in,int limit,boolean prefix) throws IOException {
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        byte[] block=new byte[16384];
        while(out.size()<limit){
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
            int n=in.read(block,0,Math.min(block.length,limit-out.size()));
            if(n<0)return out.toByteArray();
            out.write(block,0,n);
        }
        if(!prefix&&in.read()!=-1)throw new TooLarge();
        return out.toByteArray();
    }
    static String text(byte[] data) throws IOException {
        if(data.length>TEXT_LIMIT)throw new TooLarge();
        String value=StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(data)).toString();
        if(value.isEmpty()||value.codePoints().anyMatch(c->Character.isISOControl(c)&&c!='\t'&&c!='\n'&&c!='\r'))
            throw new IOException();
        return value;
    }
}
