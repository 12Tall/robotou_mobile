package io.github.robotou.ssh;

import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class KeyOrderTest {
    @Test public void savedOrderSurvivesNewKeys(){
        assertEquals(Arrays.asList("b","a","c"),KeyOrder.restore("a b c","b b removed a"));
        List<String> defaults=KeyOrder.restore(KeyOrder.KEYS,"");
        assertEquals(22,defaults.size());
        assertEquals(List.of("PgUp","PgDn"),defaults.subList(2,4));
        List<String> previous=new ArrayList<>(defaults);
        Collections.reverse(previous);
        assertEquals(previous,KeyOrder.restore(KeyOrder.KEYS,"End "+String.join(" ",previous)+" Home Enter"));
    }
    @Test public void oldOrderKeepsCustomKeysWithoutDuplicatingFixedButtons(){
        List<String> keys=KeyOrder.restore(KeyOrder.KEYS,"Esc Home Files Enter End Paste Tab Shift Alt / Paste unknown Ctrl Pad");
        assertEquals(List.of("Paste","/","."),keys.subList(0,3));
        assertTrue(Collections.disjoint(keys,List.of("Files","Esc","Enter","Home","End","Tab","Ctrl","Shift","Alt","Pad")));
        assertEquals(KeyOrder.KEYS.split(" ").length,keys.size());
        assertEquals(keys,KeyOrder.restore(KeyOrder.KEYS,String.join(" ",keys)));
    }
    @Test public void defaultsAndDigitsAreIndependent(){
        assertEquals(List.of(".","/","PgUp"),
                KeyOrder.restore(KeyOrder.KEYS,"").subList(0,3));
        assertEquals("0 1 2 3 4 5 6 7 8 9",
                String.join(" ",KeyOrder.restore(KeyOrder.DIGITS,"0 Esc 1 0 Tab")));
    }
}
