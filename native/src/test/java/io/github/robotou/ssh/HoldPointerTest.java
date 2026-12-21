package io.github.robotou.ssh;

import org.junit.Test;
import static org.junit.Assert.*;

public class HoldPointerTest {
    private int travel(float distance,int speed,int interval){
        HoldPointer p=new HoldPointer();
        p.speed(speed);
        p.high(200);
        p.low(0);
        return travel(p,distance,interval);
    }
    private int travel(HoldPointer p,float distance,int interval){
        p.stop();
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
    @Test public void limitsOnlyApplyOutsideTheDeadZone(){
        HoldPointer p=new HoldPointer();
        assertEquals(0,travel(p,6,10));
        assertEquals(45,travel(p,6.1f,20),1);
        assertEquals(-45,travel(p,-7,10),1);
        assertEquals(225,travel(p,30,10));
        assertEquals(675,travel(p,54,20));
        p.speed(200);
        assertEquals(675,travel(p,120,10));
        assertEquals(450,travel(p,30,10));
        p.low(0);
        assertEquals(0,travel(p,6.1f,10));
    }
    @Test public void limitsCannotCrossAndCanGiveConstantSpeed(){
        HoldPointer p=new HoldPointer();
        assertEquals(75,p.low(150));
        assertEquals(75,p.high(15));
        assertEquals(675,travel(p,7,10));
        assertEquals(675,travel(p,100,10));
        assertEquals(0,p.low(-5));
        assertEquals(5,p.high(0));
        assertEquals(200,p.high(250));
        assertEquals(200,p.low(250));
        assertEquals(0,travel(p,0,10));
    }
    @Test public void diagonalLimitsUseMagnitudeAndKeepDirection(){
        for(int radius:new int[]{10,100}){
            HoldPointer p=new HoldPointer();
            p.low(20);p.high(50);
            p.aim(radius*0.6f,-radius*0.8f,0);
            int x=0,y=0;
            for(int t=10;t<=1000;t+=10){
                p.advance(t);x+=p.takeX();y+=p.takeY();
            }
            int speed=radius==10?180:450;
            assertEquals(speed*0.6,x,1);
            assertEquals(-speed*0.8,y,1);
            p.aim(0,0,1000);p.advance(1020);
            assertEquals(0,p.takeX());assertEquals(0,p.takeY());
        }
    }
    @Test public void diagonalAndReturnToCenter(){
        HoldPointer p=new HoldPointer();
        p.high(100);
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
