package io.github.robotou.ssh;

/** Relative HID units per second, independent of density and screen refresh rate. */
final class HoldPointer {
    static final int MIN=25,MAX=200,DEFAULT=100,STEP=5;
    static final int DEFAULT_LOW=5,DEFAULT_HIGH=75;
    static final float DEAD_ZONE=6, FULL_SPEED=54;
    private double vx,vy,rx,ry;
    private long last;
    private int speed=DEFAULT,low=DEFAULT_LOW,high=DEFAULT_HIGH;

    int speed(){return speed;}
    int low(){return low;}
    int high(){return high;}
    int speed(int percent){return speed=Math.max(MIN,Math.min(MAX,percent));}
    int low(int percent){return low=Math.max(0,Math.min(high,percent));}
    int high(int percent){return high=Math.max(Math.max(STEP,low),Math.min(MAX,percent));}

    void stop(){vx=vy=rx=ry=0;}
    void aim(float x,float y,long now){
        double radius=Math.hypot(x,y);
        if(radius<=DEAD_ZONE){stop();return;}
        if(vx==0&&vy==0)last=now;
        double fraction=Math.min(1,(radius-DEAD_ZONE)/(FULL_SPEED-DEAD_ZONE));
        // Bound the magnitude before resolving axes so diagonals have the same limits.
        double percent=Math.max(low,Math.min(high,speed*fraction*fraction));
        double scale=900*(percent/100.0)/radius;
        vx=x*scale;vy=y*scale;
    }
    boolean moving(){return vx!=0||vy!=0;}
    void advance(long now){
        // Drop time spent stalled instead of jumping across the desktop.
        double elapsed=Math.max(0,Math.min(32,now-last))/1000.0;
        last=now;
        rx+=vx*elapsed;ry+=vy*elapsed;
    }
    int takeX(){int n=(int)rx;rx-=n;return n;}
    int takeY(){int n=(int)ry;ry-=n;return n;}
}
