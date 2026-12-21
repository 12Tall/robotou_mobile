package io.github.robotou.ssh;

import org.junit.Test;
import static io.github.robotou.ssh.HidReports.*;
import static org.junit.Assert.*;

public class HidSessionTest {
    @Test public void phoneReconnectWaitsForSameHostAndStartsWithCleanReports(){
        var s=new HidSession<String>();
        assertThrows(IllegalStateException.class,()->s.disconnectTo("desk"));
        assertTrue(s.join("desk"));
        s.protocol("desk",true);
        s.updateLeds("desk",KEYBOARD,new byte[]{2});
        s.sent(KEYBOARD,key(2,4));
        s.sent(MOUSE,mouse(1,7,-4,0));

        s.disconnectTo("desk");
        assertNull(s.target());
        assertFalse(s.join("desk"));
        assertNull(s.leave("other"));
        assertTrue(s.disconnecting());
        assertEquals("desk",s.leave("desk"));
        assertFalse(s.disconnecting());
        assertFalse(s.join("other"));
        assertTrue(s.begin("desk"));
        assertNull(s.target());
        assertEquals(0,s.leds());
        assertArrayEquals(new byte[8],s.input(KEYBOARD));
        assertArrayEquals(new byte[4],s.input(MOUSE));
        assertTrue(s.join("desk"));
        assertEquals("desk",s.target());
        assertNull(s.leave("desk")); // No automatic reconnect loop.
    }

    @Test public void cancelledPhoneReconnectCannotRestartFromLateCallback(){
        var s=new HidSession<String>();
        s.join("desk");
        s.disconnectTo("desk");
        s.clear();
        assertNull(s.leave("desk"));
        assertNull(s.target());
        assertTrue(s.join("laptop"));
    }

    @Test public void switchingBlocksInputUntilBothCallbacksAndDiscardsOldState(){
        var s=new HidSession<String>();
        s.join("desk");
        s.protocol("desk",true);
        s.updateLeds("desk",KEYBOARD,new byte[]{2});
        s.sent(KEYBOARD,key(2,4));
        s.sent(MOUSE,mouse(1,0,0,0));
        s.disconnectTo("laptop");
        assertTrue(s.disconnecting());
        assertNull(s.target());
        assertNull(s.leave("other"));
        assertFalse(s.join("desk"));
        assertFalse(s.join("laptop"));
        assertFalse(s.updateLeds("desk",KEYBOARD,new byte[]{1}));
        assertEquals("laptop",s.leave("desk"));
        assertFalse(s.disconnecting());
        assertNull(s.target());
        assertFalse(s.join("desk"));
        assertFalse(s.join("other"));
        assertEquals(0,s.leds());
        assertArrayEquals(new byte[8],s.input(KEYBOARD));
        assertArrayEquals(new byte[4],s.input(MOUSE));
        assertTrue(s.join("laptop"));
        assertNull(s.leave("desk"));
        assertEquals("laptop",s.target());
    }
    @Test public void disconnectAndCancellationDoNotStartAnotherConnection(){
        var s=new HidSession<String>();
        s.join("desk");
        s.disconnectTo(null);
        assertNull(s.leave("desk"));
        assertNull(s.target());
        assertTrue(s.join("desk"));
        s.disconnectTo("laptop");
        s.clear();
        assertNull(s.leave("desk"));
        assertNull(s.target());
        assertTrue(s.join("other"));
    }
    @Test public void interruptedHandshakeDoesNotLeakIntoNextConnection(){
        var s=new HidSession<String>();
        s.protocol("old",true);
        assertTrue(s.updateLeds("old",KEYBOARD,new byte[]{2}));
        assertFalse(s.join("other"));
        s.leave("old");

        assertTrue(s.begin("linux"));
        s.protocol("old",true);
        assertFalse(s.updateLeds("old",KEYBOARD,new byte[]{2}));
        assertTrue(s.join("linux"));
        assertEquals(0,s.leds());
        assertArrayEquals(new byte[4],s.input(MOUSE));

        s.sent(KEYBOARD,key(2,4));
        s.sent(MOUSE,mouse(1,10,-5,1));
        s.clear();
        assertNull(s.target());
        assertTrue(s.join("other"));
        assertArrayEquals(new byte[8],s.input(KEYBOARD));
        assertArrayEquals(new byte[4],s.input(MOUSE));
    }

    @Test public void aPendingOrConnectedComputerCannotBeReplaced(){
        var s=new HidSession<String>();
        assertTrue(s.begin("linux"));
        assertNull(s.target());
        assertFalse(s.join("other"));
        assertTrue(s.join("linux"));
        assertFalse(s.join("other"));
        assertFalse(s.updateLeds("other",KEYBOARD,new byte[]{2}));
        s.leave("other");
        assertEquals("linux",s.target());
        s.leave("linux");
        assertNull(s.target());
        assertTrue(s.join("other"));
    }
    @Test public void respondsDuringInitializationAndResetsAtDisconnect(){
        var s=new HidSession<String>();
        assertArrayEquals(new byte[8],s.input(KEYBOARD));
        assertArrayEquals(new byte[4],s.input(MOUSE));
        assertNull(s.input(3));
        assertFalse(s.updateLeds("linux",MOUSE,new byte[]{2}));
        assertTrue(s.updateLeds("linux",KEYBOARD,new byte[]{2}));
        s.protocol("linux",true);
        assertNull(s.target());
        assertTrue(s.join("linux"));
        assertEquals(2,s.leds());
        assertArrayEquals(new byte[]{1,7,-8},s.packet(MOUSE,mouse(1,7,-8,1)));
        assertArrayEquals(new byte[8],s.packet(KEYBOARD,key(0,0)));
        s.sent(MOUSE,mouse(1,7,-8,1));
        s.sent(KEYBOARD,key(2,4));
        assertArrayEquals(new byte[]{1,0,0},s.input(MOUSE));
        assertArrayEquals(key(2,4),s.input(KEYBOARD));
        s.protocol("linux",false);
        assertArrayEquals(new byte[]{1,7,-8,1},s.packet(MOUSE,mouse(1,7,-8,1)));
        s.leave("linux");
        assertTrue(s.join("linux"));
        assertEquals(0,s.leds());
        assertArrayEquals(new byte[8],s.input(KEYBOARD));
        assertArrayEquals(new byte[4],s.input(MOUSE));
        assertThrows(IllegalArgumentException.class,()->s.packet(3,new byte[6]));
    }
    @Test public void gamepadHasOwnReportsAndClearsOnHostSwitch(){
        var pad=new HidSession<String>(true);
        assertNull(pad.input(KEYBOARD));
        assertNull(pad.input(MOUSE));
        assertFalse(pad.updateLeds("other",KEYBOARD,new byte[]{1}));
        assertArrayEquals(new byte[6],pad.input(GAMEPAD));
        assertTrue(pad.join("desktop"));
        assertThrows(IllegalArgumentException.class,()->pad.packet(KEYBOARD,new byte[8]));
        assertThrows(IllegalArgumentException.class,()->pad.packet(MOUSE,new byte[4]));
        assertThrows(IllegalArgumentException.class,()->pad.packet(GAMEPAD,new byte[5]));
        byte[] report=gamepad(0x8001,127,-127,1,2);
        assertArrayEquals(report,pad.packet(GAMEPAD,report));
        pad.sent(GAMEPAD,report);
        report[0]=0;
        pad.input(GAMEPAD)[1]=0;
        assertArrayEquals(new byte[]{1,-128,127,-127,1,2},pad.input(GAMEPAD));
        pad.disconnectTo("laptop");
        assertNull(pad.target());
        assertEquals("laptop",pad.leave("desktop"));
        assertTrue(pad.join("laptop"));
        assertArrayEquals(new byte[6],pad.input(GAMEPAD));
    }

    @Test public void gamepadDescriptorHasOneSixByteInputAndNoKeyboard(){
        byte[] d=GAMEPAD_DESCRIPTOR;
        assertArrayEquals(new byte[]{5,1,9,5,(byte)0xa1,1,(byte)0x85,GAMEPAD},java.util.Arrays.copyOf(d,8));
        int size=0,count=0,buttons=0,axes=0;
        for(int i=8;i<d.length-1;i+=2){
            int tag=d[i]&255,value=d[i+1]&255;
            switch(tag){
                case 0x85,0x91,0xa1->fail("unexpected report, output or collection");
                case 0x75->size=value;
                case 0x95->count=value;
                case 0x81->{
                    assertEquals(2,value);
                    if(size==1)buttons+=count;
                    else{assertEquals(8,size);axes+=count;}
                }
            }
        }
        assertEquals(16,buttons);
        assertEquals(4,axes);
        assertEquals(0xc0,d[d.length-1]&255);
    }
}
