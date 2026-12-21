package io.github.robotou.ssh;

import org.junit.Test;
import static org.junit.Assert.*;

public class FeatureTest {
    @Test public void literalSearchWrapsAndKeepsOriginalCase(){
        String text="中文 A.b [7]\naxb\n😃 a.B 中文";
        var match=new TranscriptMatches(text,"a.b");
        assertEquals(2,match.count);
        assertEquals(2,match.index);
        assertEquals("a.B",text.substring(match.offset,match.end()));
        match.step(true);
        assertEquals(1,match.index);
        assertEquals("A.b",text.substring(match.offset,match.end()));
        match.step(false);
        assertEquals(2,match.index);
        assertEquals(2,new TranscriptMatches(text,"中文").count);
        assertEquals(1,new TranscriptMatches(text,"[7]").count);
        assertEquals(0,new TranscriptMatches(text,"").count);
    }
    @Test public void missesAndDenseOutput(){
        var none=new TranscriptMatches("word","words");
        none.step(false);
        assertEquals(-1,none.offset);
        var matches=new TranscriptMatches("x".repeat(200000),"X");
        assertEquals(200000,matches.index);
        matches.step(true);
        assertEquals(0,matches.offset);
    }
    @Test public void progressAndEstimatedTime(){
        TransferMeter meter=new TransferMeter(100);
        assertFalse(meter.sample(150,100));
        assertTrue(meter.sample(600,2000));
        assertEquals(4000,meter.speed);
        assertEquals(20,meter.percent(10000));
        assertEquals(2,meter.seconds(10000));
        assertEquals(3,meter.seconds(10001));
        assertEquals(-1,meter.seconds(-1));
        assertEquals(-1,meter.percent(0));
        assertEquals(-1,meter.percent(1000));
        assertTrue(meter.sample(2600,10000));
        assertEquals(100,meter.percent(10000));
        assertEquals(-1,meter.seconds(10000));
    }
    @Test public void shortcutCodes(){
        assertEquals(0x106,QuickKeys.defaultChord(0,Keycaps.US));
        assertEquals(0x11c,QuickKeys.defaultChord(2,Keycaps.DE));
        assertEquals(0x114,QuickKeys.defaultChord(4,Keycaps.FR));
        assertEquals(0x42b,QuickKeys.defaultChord(5,Keycaps.US));
        assertTrue(QuickKeys.valid(0x806));
        assertFalse(QuickKeys.valid(0x100));
        assertFalse(QuickKeys.valid(0x1006));
        assertFalse(QuickKeys.valid(-1));
    }
}
