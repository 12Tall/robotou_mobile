package io.github.robotou.ssh;

import android.graphics.*;
import android.util.JsonReader;
import android.util.JsonToken;
import com.jcraft.jsch.ChannelExec;
import com.jcraft.jsch.Session;
import org.json.*;
import java.io.*;
import java.util.concurrent.*;
import static io.github.robotou.ssh.ImageTiles.*;
import static io.github.robotou.ssh.ImageWire.require;

/** Optional scoped preview. Only the existing, authenticated SSH transport is used. */
final class RemoteImage implements AutoCloseable {
    static final String COMMAND=RobotouServer.FIND+"exec \"$r\" server stdio";
    private final ChannelExec exec;
    private final String root,path;
    private ImageWire wire;
    private final byte[] buffer=new byte[ImageWire.MAX_TILE];
    private boolean pan,scaledPan;
    private int id,width,height;
    private Version version;
    private volatile boolean closed;
    private static final ScheduledThreadPoolExecutor timers=new ScheduledThreadPoolExecutor(1);
    static {timers.setRemoveOnCancelPolicy(true);}
    static final class Changed extends IOException {}
    record Frame(View view,Shape shape,Box grid,Bitmap bitmap,int bytes,boolean reused){
        RectF bounds(){
            // Only scaled-pan servers anchor their sampling grid to the entire image.
            // Mapping that bitmap to the rounded crop would make pixels jump while panning.
            if(grid!=null){
                float inverse=1000f/view.zoom();
                return new RectF(grid.x()*inverse,grid.y()*inverse,grid.right()*inverse,grid.bottom()*inverse);
            }
            Box crop=shape.crop();
            return new RectF(crop.x(),crop.y(),crop.right(),crop.bottom());
        }
    }
    private record Version(long size,long time,String hash){
        // A protocol u64 hash must never pass through JSONObject's double conversion.
        String json(){
            return "{\"size\":"+size+",\"mtime\":"+(time<0?"null":time)+",\"hash\":"+hash+"}";
        }
    }
    RemoteImage(Session session,String home,String absolute)throws Exception{
        root=home;
        path=relative(home,absolute);
        exec=(ChannelExec)session.openChannel("exec");
    }
    static String relative(String home,String absolute)throws IOException{
        require(home.startsWith("/")&&!home.endsWith("/")&&absolute.startsWith(home+"/")
                &&!RemoteFiles.unsafe(absolute)&&absolute.indexOf('\\')<0);
        for(String part:absolute.substring(1).split("/",-1))require(RemoteFiles.valid(part));
        return absolute.substring(home.length()+1);
    }
    private static boolean has(JSONArray can,String name){
        if(can!=null)for(int i=0;i<can.length();i++)if(name.equals(can.optString(i)))return true;
        return false;
    }
    private void connect()throws Exception{
        exec.setCommand(COMMAND);
        wire=new ImageWire(exec.getInputStream(),exec.getOutputStream());
        exec.connect(8000);
        if(closed)throw new InterruptedIOException();
        JSONObject welcome=new JSONObject(wire.exchange(1,"{\"version\":2,\"token\":\"\",\"parts\":false}"));
        require(welcome.isNull("error"));
        JSONArray can=welcome.optJSONArray("can");
        if(welcome.getInt("version")!=2||!has(can,"scoped-files")||!has(can,"image-preview-v1"))
            throw new PreviewContent.TooLarge();
        // Do not confuse an SFTP virtual path with an unrelated host path.
        require(root.equals(welcome.getJSONObject("info").getString("home")));
        pan=has(can,"image-pan-v1");
        scaledPan=has(can,"image-pan-scaled-v1");
    }
    private static Version version(JsonReader reader)throws IOException{
        long size=-1,time=-1;
        String hash=null;
        reader.beginObject();
        while(reader.hasNext()){
            switch(reader.nextName()){
                case "size" -> size=reader.nextLong();
                case "mtime" -> {
                    if(reader.peek()==JsonToken.NULL)reader.nextNull();
                    else time=reader.nextLong();
                }
                case "hash" -> hash=reader.nextString();
                default -> reader.skipValue();
            }
        }
        reader.endObject();
        require(size>0&&size<=64L<<20&&time>=-1&&time<=0xffffffffL&&hash!=null
                &&hash.matches("0|[1-9][0-9]{0,19}")&&(hash.length()<20||hash.compareTo("18446744073709551615")<=0));
        return new Version(size,time,hash);
    }
    private record Opened(int channel,boolean reused){}
    private Opened opened(String json)throws IOException{
        long channel=-1,reply=-1;
        int w=0,h=0;
        boolean reused=false;
        Version next=null;
        try(JsonReader r=new JsonReader(new StringReader(json))){
            r.beginObject();
            while(r.hasNext()){
                switch(r.nextName()){
                    case "id" -> reply=r.nextLong();
                    case "error" -> throw new IOException("Scoped preview refused");
                    case "ok" -> {
                        r.beginObject();
                        while(r.hasNext()){
                            switch(r.nextName()){
                                case "channel" -> channel=r.nextLong();
                                case "source" -> {r.beginArray();w=r.nextInt();h=r.nextInt();r.endArray();}
                                case "version" -> next=version(r);
                                case "reused" -> reused=r.nextBoolean();
                                default -> r.skipValue();
                            }
                        }
                        r.endObject();
                    }
                    default -> r.skipValue();
                }
            }
            r.endObject();
            require(r.peek()==JsonToken.END_DOCUMENT);
        }
        require(reply==id&&channel>=0&&channel<=0xffffffffL&&next!=null);
        if(version!=null&&(!version.equals(next)||w!=width||h!=height))throw new Changed();
        width=w;height=h;version=next;
        return new Opened((int)channel,reused);
    }
    private static String encode(View view)throws JSONException{
        return new JSONObject().put("width",view.width()).put("height",view.height()).put("zoom",view.zoom())
                .put("center",view.zoom()==0?JSONObject.NULL:new JSONArray().put(view.cx()).put(view.cy())).toString();
    }
    private String request(View view,Frame old)throws JSONException{
        return "{\"op\":\"scoped_image\",\"id\":"+(++id)+",\"root\":"+JSONObject.quote(root)
                +",\"path\":"+JSONObject.quote(path)+",\"view\":"+encode(view)
                +(old==null?"":",\"previous\":{\"view\":"+encode(old.view)+",\"version\":"+version.json()+"}")+"}";
    }
    Frame read(View view,Frame previous)throws Exception{
        if(closed||Thread.currentThread().isInterrupted())throw new InterruptedIOException();
        ScheduledFuture<?> timeout=timers.schedule(this::close,20,TimeUnit.SECONDS);
        try{
            if(wire==null)connect();
            Frame old=previous!=null&&view.canReuse(previous.view,pan,scaledPan)?previous:null;
            Opened response=opened(wire.exchange(3,request(view,old)));
            Shape shape=view.shape(width,height);
            Box grid=shape.grid(width,height,view.zoom());
            Box shared=null;
            Bitmap result=Bitmap.createBitmap(shape.width(),shape.height(),Bitmap.Config.ARGB_8888);
            Canvas canvas=new Canvas(result);
            if(response.reused){
                require(old!=null);
                Box from=old.grid!=null?old.grid:old.shape.crop();
                shared=grid.intersect(from);
                require(shared!=null);
                canvas.drawBitmap(old.bitmap,from.x()-grid.x(),from.y()-grid.y(),null);
            }
            ImageWire.Download stream=wire.new Download(response.channel);
            DataInputStream data=new DataInputStream(stream);
            missing(grid,shared,(x,y,w,h)->tile(canvas,data,buffer,x,y,w,h));
            JSONObject close=new JSONObject(stream.finish());
            require(close.isNull("error")&&close.optInt("code",0)==0&&!closed);
            Box anchored=scaledPan&&view.zoom()!=0&&view.zoom()!=1000?grid:null;
            return new Frame(view,shape,anchored,result,stream.bytes,response.reused);
        }catch(Exception failure){
            close();throw failure;
        }finally{
            timeout.cancel(false);
            if(closed)exec.disconnect();
        }
    }
    private static void tile(Canvas canvas,DataInputStream data,byte[] buffer,int x,int y,int w,int h)throws IOException{
        int len=data.readInt();
        require(len>=24&&len<=buffer.length);
        data.readFully(buffer,0,len);
        BitmapFactory.Options opts=new BitmapFactory.Options();
        opts.inJustDecodeBounds=true;
        BitmapFactory.decodeByteArray(buffer,0,len,opts);
        require("image/png".equals(opts.outMimeType)&&opts.outWidth==w&&opts.outHeight==h);
        opts.inJustDecodeBounds=false;
        Bitmap tile=BitmapFactory.decodeByteArray(buffer,0,len,opts);
        require(tile!=null&&tile.getWidth()==w&&tile.getHeight()==h);
        try{canvas.drawBitmap(tile,x,y,null);}finally{tile.recycle();}
    }
    @Override public void close(){closed=true;exec.disconnect();}
}
