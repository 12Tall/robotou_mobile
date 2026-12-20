package io.github.robotou.ssh;

import java.io.*;
import java.net.HttpURLConnection;
import java.net.URI;
import com.termux.view.PreviewTarget;
import java.util.Locale;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.regex.*;

/** Bounded in-memory reads. Nothing in a preview is executed or written to disk. */
final class PreviewContent {
    static final int LIMIT=6*1024*1024;
    static final int TEXT_LIMIT=128*1024;
    private static final Pattern TITLE=Pattern.compile("(?is)<title(?:\\s[^>]{0,256})?>([^<]{1,1024})</title\\s*>");
    private static final Pattern META=Pattern.compile("(?is)<meta\\s+([^>]{1,2048})>");
    private static final Pattern ATTR=Pattern.compile("(?is)\\b(name|property|content)\\s*=\\s*([\"'])(.*?)\\2");
    static final class Redirect extends IOException {
        final String target;
        Redirect(String target){this.target=target;}
    }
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
        int status=conn.getResponseCode();
        if(status==301||status==302||status==303||status==307||status==308){
            String location=conn.getHeaderField("Location");
            if(location!=null&&!location.isEmpty()&&location.length()<=4096){
                try{
                    URI next=URI.create(conn.getURL().toString()).resolve(location);
                    if("https".equalsIgnoreCase(next.getScheme())&&PreviewTarget.web(next.toString()))
                        throw new Redirect(next.toString());
                }catch(IllegalArgumentException malformed){throw new IOException(malformed);}
            }
        }
        if(status!=200)throw new IOException();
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
        String html=new String(data,StandardCharsets.UTF_8);
        Matcher title=TITLE.matcher(html);
        String heading=title.find()?clean(title.group(1)):"",description="";
        Matcher meta=META.matcher(html);
        while(meta.find()&&(heading.isEmpty()||description.isEmpty())){
            Matcher attr=ATTR.matcher(meta.group(1));
            String key="",content="";
            while(attr.find()){
                if(attr.group(1).equalsIgnoreCase("content"))content=attr.group(3);
                else key=attr.group(3).toLowerCase(Locale.ROOT);
            }
            if(heading.isEmpty()&&key.equals("og:title"))heading=clean(content);
            if(description.isEmpty()&&(key.equals("description")||key.equals("og:description")))
                description=clean(content);
        }
        if(heading.isEmpty()&&description.isEmpty())throw new IOException();
        return heading.isEmpty()?description:description.isEmpty()?heading:heading+"\n\n"+description;
    }
    private static String clean(String input){
        String value=input.replaceAll("\\s+"," ").trim()
                .replace("&quot;","\"").replace("&#39;","'").replace("&lt;","<")
                .replace("&gt;",">").replace("&amp;","&");
        return RemoteFiles.unsafe(value)?"":value;
    }
}
