package io.github.robotou.ssh;

import java.util.Arrays;
import static io.github.robotou.ssh.HidReports.*;

/** One HID connection. A host can ask for initial reports before STATE_CONNECTED arrives. */
final class HidSession<T> {
    private T peer,next;
    private boolean connected,boot,disconnecting;
    private byte leds;
    private byte[] keys=new byte[8];
    private byte buttons;

    T target(){return connected?peer:null;}
    boolean accepts(T device){return !disconnecting&&device!=null&&(peer==null||device.equals(peer));}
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
    boolean disconnecting(){return disconnecting;}
    // Stop forwarding immediately, but wait for the old host's disconnect callback.
    void disconnectTo(T replacement){
        // Keeping the same peer requests one phone-initiated reconnect after it leaves.
        if(!connected)throw new IllegalStateException("No connected HID host");
        connected=false;disconnecting=true;next=replacement;
    }
    T leave(T device){
        if(device==null||!device.equals(peer))return null;
        T replacement=next;
        clear();
        peer=replacement;
        return replacement;
    }
    void clear(){
        peer=next=null;disconnecting=connected=boot=false;leds=0;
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
