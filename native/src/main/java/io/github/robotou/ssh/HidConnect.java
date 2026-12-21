package io.github.robotou.ssh;

import static android.bluetooth.BluetoothDevice.*;
import static android.bluetooth.BluetoothProfile.*;

/** A keyboard may exchange reports only after our connect command for this peer.
 * The gamepad still permits the host to start the connection. */
final class HidConnect<T> {
    static final long GAMEPAD_GRACE_MS=1500;
    enum Step { IGNORE, CHECK_BOND, ADOPT, WAIT, CONNECT, DISCONNECT, BUSY }
    private final boolean gamepad;
    private T queued,initiated,pairing;
    private boolean draining;

    HidConnect(boolean gamepad){this.gamepad=gamepad;}
    void clear(){queued=initiated=pairing=null;draining=false;}
    void pair(T device){clear();pairing=device;}
    boolean pairing(T device){return pairing!=null&&pairing.equals(device);}
    void queue(T device){clear();queued=device;}
    boolean waiting(T device){return queued!=null&&queued.equals(device);}
    boolean initiated(T device){return initiated!=null&&initiated.equals(device);}
    boolean accepts(T device,T current){
        return device!=null&&(gamepad||device.equals(current)||initiated(device));
    }
    boolean hostConnecting(T device){
        if(!gamepad||!waiting(device))return false;
        clear();
        return true;
    }

    Step take(T device,int bond,int state){
        if(!waiting(device))return Step.IGNORE;
        if(bond!=BOND_BONDED){clear();return Step.CHECK_BOND;}
        if(state==STATE_DISCONNECTED){
            clear();
            initiated=device;
            return Step.CONNECT;
        }
        if(gamepad){
            clear();
            return switch(state){
                case STATE_CONNECTED -> Step.ADOPT;
                case STATE_CONNECTING -> Step.WAIT;
                default -> Step.BUSY;
            };
        }
        // A pre-existing link is inbound. Drain it once, then recheck bond and state.
        if(draining)return Step.WAIT;
        draining=true;
        return switch(state){
            case STATE_DISCONNECTING -> Step.WAIT;
            case STATE_CONNECTED,STATE_CONNECTING -> Step.DISCONNECT;
            default -> Step.BUSY;
        };
    }
}
