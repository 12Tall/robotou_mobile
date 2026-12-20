package io.github.robotou.ssh;

/** Distance in dp. Cross a shorter threshold once per gesture, retaining sub-step travel. */
final class ScrollWheel {
    private float distance;
    private boolean started;
    void reset(){distance=0;started=false;}
    int step(float delta){
        distance+=delta;
        int ticks=0;
        if(!started){
            if(Math.abs(distance)<5)return 0;
            ticks=distance>0?1:-1;
            distance-=ticks*5;
            started=true;
        }
        int more=(int)(distance/12);
        distance-=more*12;
        return ticks+more;
    }
}
