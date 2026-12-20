package io.github.robotou.ssh;

import org.junit.Test;
import static org.junit.Assert.*;

public class InputDeviceTest {
    @Test public void usKeyMap(){
        for(char c=32;c<127;c++){
            int key=HidKeyboard.encode(c);
            assertTrue("printable "+c,key>0);
            if(c!=' ')assertEquals(String.valueOf(Character.toUpperCase(c)),HidKeyboard.label(key,false));
        }
        assertEquals(256+31,HidKeyboard.encode('@'));
        assertEquals(256+47,HidKeyboard.encode('{'));
        assertEquals(256+53,HidKeyboard.encode('~'));
        assertEquals(56,HidKeyboard.encode('/'));
        assertEquals(0,HidKeyboard.encode('\n'));
        assertEquals(0,HidKeyboard.encode('中'));
    }
    @Test public void rolloverAndRelease(){
        HidKeyboard k=new HidKeyboard();
        k.down(-1);
        for(int i=4;i<10;i++)assertTrue(k.down(i));
        assertFalse(k.down(10));
        assertArrayEquals(new byte[]{1,0,4,5,6,7,8,9},k.report());
        k.up(5);
        assertArrayEquals(new byte[]{1,0,4,6,7,8,9,0},k.report());
        for(int i=4;i<10;i++)k.up(i);
        assertArrayEquals(new byte[8],k.report());
    }
    @Test public void firstTickAndRemainder(){
        ScrollWheel wheel=new ScrollWheel();
        assertEquals(0,wheel.step(4));
        assertEquals(1,wheel.step(2));
        assertEquals(2,wheel.step(23));
        assertEquals(-1,wheel.step(-12));
        wheel.reset();
        assertEquals(-1,wheel.step(-5));
    }
    @Test public void hostSelectionAndLeds(){
        HidHosts<String> hosts=new HidHosts<>();
        hosts.join("A");hosts.leds("A",(byte)2);hosts.join("B");
        assertEquals("A",hosts.target());assertEquals(2,hosts.size());
        hosts.select("B");assertEquals(0,hosts.leds("B"));
        assertEquals(2,hosts.leds("A"));
        hosts.leave("B");assertNull(hosts.target());
        assertTrue(hosts.connected("A"));
        hosts.select("A");assertEquals("A",hosts.target());
    }
    @Test public void dualStickAndButtons(){
        assertArrayEquals(new byte[]{1,-128,127,-127,30,-19},HidReports.gamepad(0x8001,140,-128,30,-19));
        assertArrayEquals(new byte[6],HidReports.gamepad(0,0,0,0,0));
    }
}
