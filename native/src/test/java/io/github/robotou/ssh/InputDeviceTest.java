package io.github.robotou.ssh;

import org.junit.Test;
import static org.junit.Assert.*;

public class InputDeviceTest {
    @Test public void internationalKeycaps(){
        assertSame(Keycaps.US,Keycaps.saved("missing"));
        for(Keycaps layout:Keycaps.values()){
            assertSame(layout,Keycaps.saved(layout.name()));
            for(int k=4;k<=56;k++){
                if(k==50)continue;
                for(boolean shift:new boolean[]{true,false}){
                    String text=layout.label(k,shift,false,false);
                    assertFalse(text.trim().isEmpty());
                    if(layout==Keycaps.US)assertEquals(HidKeyboard.label(k,shift,false),text);
                }
            }
        }
        assertEquals("1ㄅ",Keycaps.ZHUYIN.label(30,false,false,false));
        assertEquals("qㄆ",Keycaps.ZHUYIN.label(20,false,false,false));
        assertEquals("/ㄥ",Keycaps.ZHUYIN.label(56,false,false,false));
        assertEquals("aち",Keycaps.KANA.label(4,false,false,false));
        assertEquals("z",Keycaps.DE.label(28,false,false,false));
        assertEquals("Z",Keycaps.DE.label(28,false,true,false));
        assertEquals(">",Keycaps.DE.label(100,true,false,false));
        assertEquals("a",Keycaps.FR.label(20,false,false,false));
        assertEquals("1",Keycaps.FR.label(30,true,false,false));
        assertEquals("ñ",Keycaps.ES.label(51,false,false,false));
        assertEquals("ç",Keycaps.PT.label(51,false,false,false));
        assertEquals("Я",Keycaps.RU.label(29,false,true,false));
        assertEquals("Ü",Keycaps.DE.label(HidKeyboard.encode('{'),false,false,true));
    }
    @Test public void usKeyMap(){
        for(char c=32;c<127;c++){
            int key=HidKeyboard.encode(c);
            assertTrue("printable "+c,key>0);
            if(c!=' ')assertEquals(String.valueOf(c),HidKeyboard.label(key,false,false));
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
        k.down(-1);k.up(-1);
        for(int i=4;i<10;i++)assertTrue(k.down(i));
        assertFalse(k.down(10));
        assertArrayEquals(new byte[]{1,0,4,5,6,7,8,9},k.report());
        k.up(5);
        assertArrayEquals(new byte[]{1,0,4,6,7,8,9,0},k.report());
        for(int i=4;i<10;i++)k.up(i);
        assertArrayEquals(new byte[8],k.report());
    }
    @Test public void capsLockOnlyChangesLetterCase(){
        assertEquals("a",HidKeyboard.label(4,false,false));
        assertEquals("A",HidKeyboard.label(4,false,true));
        assertEquals("A",HidKeyboard.label(4,true,false));
        assertEquals("a",HidKeyboard.label(4,true,true));
        assertEquals("1",HidKeyboard.label(30,false,true));
        assertEquals("!",HidKeyboard.label(30,true,true));
        HidKeyboard k=new HidKeyboard();
        k.down(HidKeyboard.CAPS);
        assertArrayEquals(HidReports.key(0,57),k.report());
        k.up(HidKeyboard.CAPS);
        assertArrayEquals(new byte[8],k.report());
    }
    @Test public void tappedHeldAndCancelledShift(){
        for(int shift:new int[]{-2,-32}){
            HidKeyboard k=new HidKeyboard();
            k.down(shift);k.up(shift);
            assertTrue(k.shift());
            k.down(4);
            assertArrayEquals(HidReports.key(-shift,4),k.report());
            k.up(4);
            assertFalse(k.shift());
            k.down(shift);
            for(int letter:new int[]{4,5}){
                k.down(letter);
                assertArrayEquals(HidReports.key(-shift,letter),k.report());
                k.up(letter);
                assertArrayEquals(HidReports.key(-shift,0),k.report());
            }
            k.up(shift);
            assertArrayEquals(new byte[8],k.report());
            k.down(shift);k.up(shift,false);
            assertFalse(k.shift());
            k.down(shift);k.up(shift);k.down(shift);k.up(shift);
            assertFalse(k.shift());
            k.down(shift);k.down(4);k.reset();
            assertArrayEquals(new byte[8],k.report());
        }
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
}
