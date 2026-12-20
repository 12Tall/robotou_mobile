package io.github.robotou.ssh;

import java.util.LinkedHashMap;
import java.util.Map;

/** A newly connected second host must never capture input meant for the first. */
final class HidHosts<T> {
    private final Map<T,Byte> leds=new LinkedHashMap<>();
    private T selected;
    T target(){return selected;}
    boolean connected(T device){return leds.containsKey(device);}
    int size(){return leds.size();}
    void join(T device){
        if(leds.isEmpty())selected=device;
        leds.putIfAbsent(device,(byte)0);
    }
    void select(T device){
        if(!connected(device))throw new IllegalArgumentException();
        selected=device;
    }
    void leave(T device){
        leds.remove(device);
        if(device.equals(selected))selected=null;
    }
    void leds(T device,byte value){if(connected(device))leds.put(device,value);}
    byte leds(T device){return leds.getOrDefault(device,(byte)0);}
}
