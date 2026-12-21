package io.github.robotou.ssh;

import org.junit.Test;
import static org.junit.Assert.*;

public class HoldPointerTest {
    private int travel(float distance,int speed,int interval){
        HoldPointer p=new HoldPointer();
        p.speed(speed);
        p.aim(distance,0,0);
        int total=0;
        for(int time=interval;time<=1000;time+=interval){
            p.advance(time);total+=p.takeX();
            assertEquals(0,p.takeY());
        }
        return total;
    }
    @Test public void holdsWithoutNewTouchEventsAndRespectsSpeed(){
        assertEquals(0,travel(6,100,10));
        assertTrue(travel(10,100,10)>0);
        assertEquals(225,travel(30,100,10));
        assertEquals(900,travel(54,100,10));
        assertEquals(900,travel(120,100,20));
        assertEquals(-450,travel(-54,50,10));
        assertEquals(1800,travel(54,250,10));
        assertEquals(225,travel(54,0,10));
    }
    @Test public void diagonalAndReturnToCenter(){
        HoldPointer p=new HoldPointer();
        p.aim(60,-80,10);
        p.advance(30);
        assertEquals(10,p.takeX());assertEquals(-14,p.takeY());
        p.aim(2,3,40);assertFalse(p.moving());
        p.advance(100);assertEquals(0,p.takeX());assertEquals(0,p.takeY());
        p.aim(-54,0,2000);
        p.advance(2010);assertEquals(-9,p.takeX());
        p.advance(4010);assertTrue(Math.abs(p.takeX())<32);
        p.stop();assertFalse(p.moving());
        p.advance(4020);assertEquals(0,p.takeX());
    }
}
