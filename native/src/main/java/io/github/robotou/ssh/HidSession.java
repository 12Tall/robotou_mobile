package io.github.robotou.ssh;

import java.util.Arrays;
import static io.github.robotou.ssh.HidReports.*;

/** One HID connection. A host can ask for initial reports before STATE_CONNECTED arrives. */
final class HidSession<T> {
    private T peer;
    private boolean connected,boot;
    private byte leds;
    private byte[] keys=new byte[8];
    private byte buttons;

    T target(){return connected?peer:null;}
    boolean accepts(T device){return device!=null&&(peer==null||device.equals(peer));}
    boolean begin(T device){
        if(!accepts(device))return false;
        peer=device;
        return true;
    }
    boolean join(T device){
        if(!begin(device))return false;
        connected=true;
        return true;
    }
    void leave(T device){
        if(device==null||!device.equals(peer))return;
        clear();
    }
    void clear(){
        peer=null;connected=false;boot=false;leds=0;
        keys=new byte[8];buttons=0;
    }
    void protocol(T device,boolean bootMode){
        if(begin(device))boot=bootMode;
    }
    byte leds(){return leds;}
    boolean updateLeds(T device,int id,byte[] data){
        if(id!=KEYBOARD||data==null||data.length!=1||!begin(device))return false;
        leds=data[0];
        return true;
    }
    byte[] input(int id){
        if(id==KEYBOARD)return keys.clone();
        if(id!=MOUSE)return null;
        // GET_REPORT must never replay relative movement or scroll.
        return packet(MOUSE,mouse(buttons,0,0,0));
    }
    byte[] packet(int id,byte[] data){
        if(id==KEYBOARD&&data.length==8)return data;
        if(id==MOUSE&&data.length==4)return boot?Arrays.copyOf(data,3):data;
        throw new IllegalArgumentException("Invalid HID input");
    }
    void sent(int id,byte[] data){
        if(id==KEYBOARD)keys=data.clone();
        else if(id==MOUSE)buttons=data[0];
    }
}
