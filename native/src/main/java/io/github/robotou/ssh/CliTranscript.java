package io.github.robotou.ssh;

import android.util.JsonReader;
import android.util.JsonToken;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Only parses the user-selected JSONL tail. No file paths or URLs from a log are followed. */
final class CliTranscript {
    static final int LIMIT=12*1024*1024;
    private static final int MAX_IMAGES=12;
    private final ArrayList<byte[]> images=new ArrayList<>();
    private int remaining=PreviewContent.LIMIT;

    static List<byte[]> read(byte[] bytes)throws IOException{
        CliTranscript scan=new CliTranscript();
        int end=bytes.length;
        while(end>0&&scan.images.size()<MAX_IMAGES&&scan.remaining>0){
            int start=end;
            while(start>0&&bytes[start-1]!='\n')start--;
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
            if(end>start&&bytes[start]=='{'){
                try(JsonReader reader=new JsonReader(new InputStreamReader(
                        new ByteArrayInputStream(bytes,start,end-start),StandardCharsets.UTF_8))){
                    scan.visit(reader,0);
                }catch(IOException|IllegalStateException malformed){
                    // The tail can start mid-record, or end while the CLI is appending.
                }
            }
            end=start-1;
        }
        return scan.images;
    }
    private void visit(JsonReader in,int depth)throws IOException{
        if(depth>12||images.size()>=MAX_IMAGES){in.skipValue();return;}
        if(in.peek()==JsonToken.BEGIN_ARRAY){
            in.beginArray();
            while(in.hasNext())visit(in,depth+1);
            in.endArray();
            return;
        }
        if(in.peek()!=JsonToken.BEGIN_OBJECT){in.skipValue();return;}
        String type="",mime="",data=null,url=null,result=null;
        in.beginObject();
        while(in.hasNext()){
            String key=in.nextName();
            switch(key){
                case "payload","message","output","content","source"->visit(in,depth+1);
                case "type"->type=string(in);
                case "media_type","mimeType","mime_type"->mime=string(in);
                case "data"->data=string(in);
                case "image_url"->url=string(in);
                case "result"->result=string(in);
                default->in.skipValue();
            }
        }
        in.endObject();
        if(mime.startsWith("image/")&&(type.equals("base64")||type.equals("image")))add(data);
        else if(type.equals("image_generation_call"))add(result);
        else if(url!=null&&url.startsWith("data:image/")&&(type.equals("input_image")||type.equals("output_image")||type.equals("image_url"))){
            int marker=url.indexOf(";base64,");
            if(marker>10&&marker<48)add(url.substring(marker+8));
        }
    }
    private static String string(JsonReader reader)throws IOException{
        if(reader.peek()==JsonToken.STRING)return reader.nextString();
        reader.skipValue();
        return "";
    }
    private void add(String data){
        if(data==null||data.isEmpty()||data.length()>((remaining+2)/3)*4||images.size()>=MAX_IMAGES)return;
        try{
            byte[] image=Base64.getDecoder().decode(data);
            if(image.length==0||image.length>remaining)return;
            android.graphics.BitmapFactory.Options bounds=new android.graphics.BitmapFactory.Options();
            bounds.inJustDecodeBounds=true;
            android.graphics.BitmapFactory.decodeByteArray(image,0,image.length,bounds);
            if(bounds.outWidth<1||bounds.outHeight<1)return;
            images.add(image);
            remaining-=image.length;
        }catch(IllegalArgumentException ignored){}
    }
}
