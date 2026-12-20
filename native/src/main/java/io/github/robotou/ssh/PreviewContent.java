package io.github.robotou.ssh;

import java.io.*;
import java.net.HttpURLConnection;
import java.util.Locale;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.regex.*;

/** Bounded in-memory reads. Nothing in a preview is executed or written to disk. */
final class PreviewContent {
    static final int LIMIT=6*1024*1024;
    static final int TEXT_LIMIT=128*1024;
    private static final Pattern TITLE=Pattern.compile("(?is)<title(?:\\s[^>]{0,256})?>([^<]{1,1024})</title\\s*>");
    static final class TooLarge extends IOException {}
    final byte[] bytes;
    final String title;
    private PreviewContent(byte[] bytes,String title){this.bytes=bytes;this.title=title;}

    static PreviewContent fetch(HttpURLConnection conn) throws IOException {
        if(!"https".equalsIgnoreCase(conn.getURL().getProtocol()))throw new IOException();
        conn.setInstanceFollowRedirects(false);
        conn.setConnectTimeout(6000);
        conn.setReadTimeout(6000);
        conn.setUseCaches(false);
        if(conn.getResponseCode()!=200)throw new IOException();
        String type=String.valueOf(conn.getContentType()).toLowerCase(Locale.ROOT);
        boolean html=type.startsWith("text/html")||type.startsWith("application/xhtml+xml");
        if(!html&&conn.getContentLengthLong()>LIMIT)throw new TooLarge();
        try(InputStream in=conn.getInputStream()){
            if(html)return new PreviewContent(null,title(read(in,TEXT_LIMIT,true)));
            return new PreviewContent(read(in,LIMIT,false),null);
        }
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
    static String title(byte[] data) throws IOException {
        Matcher title=TITLE.matcher(new String(data,StandardCharsets.UTF_8));
        if(!title.find())throw new IOException();
        String value=title.group(1).replaceAll("\\s+"," ").trim()
                .replace("&quot;","\"").replace("&#39;","'").replace("&lt;","<")
                .replace("&gt;",">").replace("&amp;","&");
        if(value.isEmpty()||RemoteFiles.unsafe(value))throw new IOException();
        return value;
    }
}
