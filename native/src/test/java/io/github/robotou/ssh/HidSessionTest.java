package io.github.robotou.ssh;

import org.junit.Test;
import static io.github.robotou.ssh.HidReports.*;
import static org.junit.Assert.*;

public class HidSessionTest {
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
}
