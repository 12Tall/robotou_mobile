package io.github.robotou.remote;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageOutputStream;

/** Single-frame flow control keeps capture and encoding off the keyboard input thread. */
final class DesktopFrames implements AutoCloseable {
    record Frame(byte[] jpeg,int x,int y) {}
    interface Source { Frame capture() throws Exception; }
    private final Source source;
    private final DataOutputStream output;
    private final BooleanSupplier stopped;
    private final AtomicBoolean busy=new AtomicBoolean();
    private final ScheduledExecutorService encoder=Executors.newSingleThreadScheduledExecutor();
    private long last;
    private volatile boolean closed;

    DesktopFrames(Source source,DataOutputStream output,BooleanSupplier stopped){
        this.source=source;this.output=output;this.stopped=stopped;
    }
    synchronized void request() throws IOException {
        if(closed||!busy.compareAndSet(false,true))throw new IOException("Unexpected frame request");
        long now=System.nanoTime();
        long delay=last==0?0:Math.max(0,83000000L-(now-last));
        last=now+delay;
        encoder.schedule(()->{
            if(closed||stopped.getAsBoolean())return;
            try{
                Frame frame=source.capture();
                byte[] jpeg=frame.jpeg();
                if(jpeg.length==0||jpeg.length>Pairing.MAX_JPEG)throw new IOException("Oversized frame");
                synchronized(output){
                    if(closed||stopped.getAsBoolean())return;
                    output.writeByte(Pairing.FRAME);output.writeInt(jpeg.length);
                    output.writeShort(frame.x());output.writeShort(frame.y());
                    output.write(jpeg);
                    busy.set(false);
                    output.flush();
                }
            }catch(Exception failed){
                try{output.close();}catch(IOException ignored){}
            }
        },delay,TimeUnit.NANOSECONDS);
    }
    @Override public void close(){closed=true;encoder.shutdownNow();}

    static Source primary() throws AWTException {
        GraphicsDevice screen=GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice();
        Robot robot=new Robot(screen);
        return ()->{
            Rectangle area=screen.getDefaultConfiguration().getBounds();
            BufferedImage frame=robot.createScreenCapture(area);
            try{
                PointerInfo pointer=MouseInfo.getPointerInfo();
                Point p=pointer==null?null:pointer.getLocation();
                if(p!=null)p.translate(-area.x,-area.y);
                return encode(frame,p);
            }finally{frame.flush();}
        };
    }
    static Frame encode(BufferedImage frame,Point cursor) throws IOException {
        double scale=Math.min(1,Math.min((double)Pairing.MAX_WIDTH/frame.getWidth(),(double)Pairing.MAX_HEIGHT/frame.getHeight()));
        int w=Math.max(1,(int)Math.round(frame.getWidth()*scale)),h=Math.max(1,(int)Math.round(frame.getHeight()*scale));
        BufferedImage small=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);
        Graphics2D g=small.createGraphics();
        try{
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(frame,0,0,w,h,null);
            if(cursor!=null){
                g.translate(cursor.x*scale,cursor.y*scale);
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                Polygon pointer=new Polygon(new int[]{0,1,6,10,14,10,17},new int[]{0,19,14,23,21,13,13},7);
                g.setColor(Color.WHITE);g.fill(pointer);
                g.setColor(Color.BLACK);g.setStroke(new BasicStroke(1.6f));g.draw(pointer);
            }
        }finally{g.dispose();}
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        try(MemoryCacheImageOutputStream memory=new MemoryCacheImageOutputStream(bytes)){
            if(!ImageIO.write(small,"jpeg",memory))throw new IOException("JPEG unavailable");
        }finally{small.flush();}
        int x=cursor==null?w/2:Math.max(0,Math.min(w-1,(int)(cursor.x*scale)));
        int y=cursor==null?h/2:Math.max(0,Math.min(h-1,(int)(cursor.y*scale)));
        return new Frame(bytes.toByteArray(),x,y);
    }
}
