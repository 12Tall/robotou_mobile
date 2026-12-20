package io.github.robotou.ssh;

import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class KeyOrderTest {
    @Test public void savedOrderSurvivesNewKeys(){
        assertEquals(Arrays.asList("b","a","c"),KeyOrder.restore("a b c","b b removed a"));
        List<String> defaults=KeyOrder.restore(KeyOrder.KEYS,"");
        assertEquals(26,defaults.size());
        assertEquals(List.of("PgUp","PgDn","Home","End"),defaults.subList(3,7));
        List<String> previous=new ArrayList<>(defaults);
        previous.removeAll(List.of("Home","End"));
        Collections.reverse(previous);
        List<String> upgraded=KeyOrder.restore(KeyOrder.KEYS,String.join(" ",previous));
        assertEquals(previous,upgraded.subList(0,24));
        assertEquals(List.of("Home","End"),upgraded.subList(24,26));
    }
    @Test public void oldOrderKeepsCustomKeysWithoutDuplicatingFixedButtons(){
        List<String> keys=KeyOrder.restore(KeyOrder.KEYS,"Esc Paste Tab Shift Alt / Paste unknown Ctrl Pad");
        assertEquals(List.of("Paste","/","."),keys.subList(0,3));
        assertTrue(Collections.disjoint(keys,List.of("Esc","Tab","Ctrl","Shift","Alt","Pad")));
        assertEquals(KeyOrder.KEYS.split(" ").length,keys.size());
        assertEquals(keys,KeyOrder.restore(KeyOrder.KEYS,String.join(" ",keys)));
    }
    @Test public void defaultsAndDigitsAreIndependent(){
        assertEquals(List.of(".","/","Enter"),
                KeyOrder.restore(KeyOrder.KEYS,"").subList(0,3));
        assertEquals("0 1 2 3 4 5 6 7 8 9",
                String.join(" ",KeyOrder.restore(KeyOrder.DIGITS,"0 Esc 1 0 Tab")));
    }
}
