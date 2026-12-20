package io.github.robotou.ssh;

import org.junit.Test;
import static org.junit.Assert.*;

public class HidReportsTest {
    @Test public void keyboardModifiersAndRelease(){
        assertArrayEquals(new byte[]{3,0,6,0,0,0,0,0},HidReports.key(3,6));
        assertArrayEquals(new byte[8],HidReports.key(0,0));
    }
    @Test public void pointerDoesNotWrapOrLeakReservedBits(){
        assertArrayEquals(new byte[]{3,-127,127,-1},HidReports.mouse(11,-190,129,-1));
        assertArrayEquals(new byte[4],HidReports.mouse(0,0,0,0));
    }
    @Test public void descriptorMatchesReportLengths(){
        byte[] d=HidReports.DESCRIPTOR;
        int size=0,count=0,id=0,depth=0;
        int[] input=new int[4],output=new int[4];
        for(int i=0;i<d.length;){
            int tag=d[i++]&255;
            if(tag==0xc0){depth--;continue;}
            assertEquals(1,tag&3);
            int value=d[i++]&255;
            switch(tag){
                case 0x85->id=value;
                case 0xa1->depth++;
                case 0x75->size=value;
                case 0x95->count=value;
                case 0x81->input[id]+=size*count;
                case 0x91->output[id]+=size*count;
            }
        }
        assertEquals(0,depth);
        assertArrayEquals(new int[]{0,64,32,48},input);
        assertArrayEquals(new int[]{0,8,0,0},output);
    }
}
