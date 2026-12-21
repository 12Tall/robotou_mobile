package io.github.robotou.ssh;

/** Relative HID units per second, independent of density and screen refresh rate. */
final class HoldPointer {
    static final int MIN=25,MAX=200,DEFAULT=100;
    static final float DEAD_ZONE=6, FULL_SPEED=54;
    private double vx,vy,rx,ry;
    private long last;
    private int speed=DEFAULT;

    void speed(int percent){speed=Math.max(MIN,Math.min(MAX,percent));}
    int speed(){return speed;}

    void stop(){vx=vy=rx=ry=0;}
    void aim(float x,float y,long now){
        double radius=Math.hypot(x,y);
        if(radius<=DEAD_ZONE){stop();return;}
        if(vx==0&&vy==0)last=now;
        double fraction=Math.min(1,(radius-DEAD_ZONE)/(FULL_SPEED-DEAD_ZONE));
        double scale=900*(speed/100.0)*fraction*fraction/radius;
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
