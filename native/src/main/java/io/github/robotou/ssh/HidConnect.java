package io.github.robotou.ssh;

import static android.bluetooth.BluetoothDevice.BOND_BONDED;
import static android.bluetooth.BluetoothProfile.*;

/** One user-requested HID connection. Give a host reconnecting on its own first chance. */
final class HidConnect<T> {
    static final long GRACE_MS=1500;
    enum Step { IGNORE, CHECK_BOND, ADOPT, WAIT, CONNECT, BUSY }
    private T queued;

    void queue(T device){queued=device;}
    void clear(){queued=null;}
    boolean waiting(T device){return queued!=null&&queued.equals(device);}
    boolean hostConnecting(T device){
        if(!waiting(device))return false;
        clear();
        return true;
    }
    Step take(T device,int bond,int state){
        if(!waiting(device))return Step.IGNORE;
        clear();
        if(bond!=BOND_BONDED)return Step.CHECK_BOND;
        return switch(state){
            case STATE_CONNECTED -> Step.ADOPT;
            case STATE_CONNECTING -> Step.WAIT;
            case STATE_DISCONNECTED -> Step.CONNECT;
            default -> Step.BUSY;
        };
    }
}
