package io.github.robotou.ssh;

import java.io.*;
import org.junit.Test;
import static org.junit.Assert.*;
import static io.github.robotou.ssh.ImageTiles.*;

public class ImageTilesTest {
    @Test public void sizesAndPaths()throws Exception{
        assertEquals("a/图 one.png",RemoteImage.relative("/home/test","/home/test/a/图 one.png"));
        for(String path:new String[]{"/home/test/../file","/home/test/a//b","/home/test/.","/home/test1/file","/home/test/a\nb"})
            assertThrows(IOException.class,()->RemoteImage.relative("/home/test",path));
        View fit=View.fit(960,540);
        assertEquals(new Shape(new Box(0,0,3840,2160),960,540),fit.shape(3840,2160));
        assertEquals(1,fit.shape(1,30000).width());
        assertThrows(IOException.class,()->fit.shape(8192,8192));
        assertThrows(IOException.class,()->fit.shape(0,800));
        assertThrows(IOException.class,()->new View(4096,4096,1000,0,0).shape(4096,4096));
        ImageViewport vp=new ImageViewport(3840,2160);
        vp.resize(961,541);vp.toggle(120,30);vp.move(-9000,-9000);
        assertEquals(new Box(2879,1619,961,541),View.detail(vp.region()).shape(3840,2160).crop());
    }
    @Test public void reuseRequiresMatchingManualScaleAndCapability(){
        View fit=View.fit(960,540);
        View nativeSize=new View(960,540,1000,640,320);
        View half=new View(960,540,500,640,320);
        assertFalse(fit.canReuse(fit,true,true));
        assertFalse(half.canReuse(nativeSize,true,true));
        assertFalse(half.canReuse(half,true,false));
        assertFalse(nativeSize.canReuse(nativeSize,false,true));
        assertTrue(nativeSize.canReuse(nativeSize,true,false));
        assertTrue(half.canReuse(new View(480,270,500,900,500),false,true));
    }
    @Test public void scaledPanUsesOutputCoordinatesAndClampsToLastPixel()throws Exception{
        View start=new View(960,540,500,960,540);
        View next=new View(960,540,500,1344,540);
        Box a=start.shape(3840,2160).grid(3840,2160,500);
        Box b=next.shape(3840,2160).grid(3840,2160,500);
        assertEquals(new Box(192,0,768,540),a.intersect(b));
        int[] count={0};
        missing(b,a.intersect(b),(x,y,w,h)->{
            assertEquals(768,x);assertEquals(192,w);count[0]+=w*h;
        });
        assertEquals(192*540,count[0]);
        for(int z:new int[]{333,500,666,999,1000}){
            View edge=new View(103,71,z,371,251);
            Shape shape=edge.shape(371,251);
            Box grid=shape.grid(371,251,z);
            assertEquals((371*z+500)/1000,grid.right());
            assertEquals((251*z+500)/1000,grid.bottom());
        }
    }
    @Test public void panCoversEachNewPixelOnce()throws Exception{
        Box v=new Box(300,225,960,540);
        for(Box old:new Box[]{new Box(20,340,960,540),new Box(940,35,960,540),v,new Box(1650,250,960,540)}){
            boolean[] seen=new boolean[v.width()*v.height()];
            missing(v,v.intersect(old),(x,y,w,h)->{
                assertTrue(w<=512&&h<=512);
                for(int j=y;j<y+h;j++)for(int i=x;i<x+w;i++){
                    int k=j*v.width()+i;assertFalse(seen[k]);seen[k]=true;
                }
            });
            for(int j=0;j<v.height();j++)for(int i=0;i<v.width();i++)
                assertEquals(old.intersect(new Box(i+v.x(),j+v.y(),1,1))==null,seen[j*v.width()+i]);
        }
    }
    private ImageWire.Download frames(byte[] data,ByteArrayOutputStream sent){
        return new ImageWire(new ByteArrayInputStream(data),sent).new Download(9);
    }
    @Test public void creditsAndTruncation()throws Exception{
        ByteArrayOutputStream stream=new ByteArrayOutputStream(),sent=new ByteArrayOutputStream();
        DataOutputStream out=new DataOutputStream(stream);
        for(int i=0;i<6;i++){out.writeInt(65541);out.writeByte(8);out.writeInt(9);out.write(new byte[65536]);}
        out.writeInt(5);out.writeByte(10);out.writeInt(9);
        ImageWire.Download d=frames(stream.toByteArray(),sent);
        new DataInputStream(d).readFully(new byte[6*65536]);
        assertEquals("{}",d.finish());
        DataInputStream in=new DataInputStream(new ByteArrayInputStream(sent.toByteArray()));
        for(int i=0;i<5;i++){
            assertEquals(9,in.readInt());assertEquals(9,in.readByte());assertEquals(9,in.readInt());assertEquals(65536,in.readInt());
        }
        byte[] bad=stream.toByteArray();bad[8]=10;
        assertThrows(IOException.class,()->frames(bad,sent).read());
        bad[8]=9;bad[4]=10;
        assertThrows(IOException.class,()->frames(bad,sent).read());
        bad[4]=8;bad[1]=2;
        assertThrows(IOException.class,()->frames(bad,sent).read());
        assertThrows(IOException.class,()->frames(new byte[0],sent).finish());
        assertThrows(IOException.class,()->frames(stream.toByteArray(),sent).finish());
    }
}
