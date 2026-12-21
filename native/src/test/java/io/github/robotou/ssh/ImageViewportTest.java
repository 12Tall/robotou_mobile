package io.github.robotou.ssh;
import org.junit.Test;
import static org.junit.Assert.*;

public class ImageViewportTest {
    @Test public void tapPreservesPointAndPanStopsAtEdges(){
        ImageViewport v=new ImageViewport(3840,2160);
        v.resize(960,540);
        assertEquals(.25f,v.scale,0);
        v.toggle(160,300);
        assertEquals(1f,v.scale,0);
        assertEquals(new ImageViewport.Region(480,900,1440,1440,1),v.region());
        v.move(-10000,10000);
        assertEquals(new ImageViewport.Region(2880,0,3840,540,1),v.region());
        v.toggle(10,10);
        assertEquals(new ImageViewport.Region(0,0,3840,2160,4),v.region());
    }
    @Test public void sampleRespectsBoundsEvenForUltraWideSources(){
        ImageViewport v=new ImageViewport(32768,1152);
        assertNull(v.region());
        v.resize(8192,8192);
        assertTrue(v.region().sample()>=8);
        v.toggle(4096,4096);
        assertEquals(1,v.scale,0);
        assertTrue(v.region().sample()>=2);
        v.resize(360,720);
        assertTrue(v.top>0);
    }
    @Test public void smallImageStaysCentered(){
        ImageViewport v=new ImageViewport(120,65);
        v.resize(600,600);
        v.move(400,-400);
        assertEquals(240,v.left,0);assertEquals(267.5f,v.top,0);
        v.toggle(30,30);assertEquals(2.5f,v.scale,0);
    }
}
