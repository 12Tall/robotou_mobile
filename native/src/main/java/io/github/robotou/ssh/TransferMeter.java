package io.github.robotou.ssh;

/** Per-attempt progress using monotonic milliseconds and cumulative bytes. */
final class TransferMeter {
    private long lastTime,lastBytes;
    long speed;
    TransferMeter(long start){lastTime=start;}
    boolean sample(long now,long bytes){
        long elapsed=now-lastTime;
        if(elapsed<250)return false;
        long current=(long)((bytes-lastBytes)*1000d/elapsed);
        speed=speed==0?current:(long)(speed*0.65+current*0.35);
        lastTime=now;lastBytes=bytes;
        return true;
    }
    int percent(long size){
        if(size<=0||lastBytes>size)return -1;
        return lastBytes==size?100:Math.min(99,(int)(lastBytes*100d/size));
    }
    long seconds(long size){
        return speed>0&&size>lastBytes?1+(size-lastBytes-1)/speed:-1;
    }
}
