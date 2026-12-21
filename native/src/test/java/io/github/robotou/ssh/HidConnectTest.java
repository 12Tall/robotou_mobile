package io.github.robotou.ssh;

import org.junit.Test;
import static org.junit.Assert.*;
import static android.bluetooth.BluetoothDevice.*;
import static android.bluetooth.BluetoothProfile.*;
import static io.github.robotou.ssh.HidConnect.Step.*;

public class HidConnectTest {
    private final HidConnect<String> request=new HidConnect<>();

    @Test public void onlyDialAnIdleBondedComputerOnce(){
        request.queue("win");
        assertEquals(IGNORE,request.take("other",BOND_BONDED,STATE_DISCONNECTED));
        assertEquals(CONNECT,request.take("win",BOND_BONDED,STATE_DISCONNECTED));
        assertEquals(IGNORE,request.take("win",BOND_BONDED,STATE_DISCONNECTED));
    }
    @Test public void noPhoneDialWhenWindowsStartsFirst(){
        request.queue("win");
        assertFalse(request.hostConnecting("other"));
        assertTrue(request.waiting("win"));
        assertTrue(request.hostConnecting("win"));
        assertEquals(IGNORE,request.take("win",BOND_BONDED,STATE_DISCONNECTED));
        request.queue("win");
        assertEquals(WAIT,request.take("win",BOND_BONDED,STATE_CONNECTING));
        request.queue("win");
        assertEquals(ADOPT,request.take("win",BOND_BONDED,STATE_CONNECTED));
        request.queue("win");
        assertEquals(BUSY,request.take("win",BOND_BONDED,STATE_DISCONNECTING));
    }
    @Test public void bondLossOrCancellationNeverSchedulesAnotherAttempt(){
        for(int state:new int[]{BOND_NONE,BOND_BONDING}){
            request.queue("win");
            assertEquals(CHECK_BOND,request.take("win",state,STATE_DISCONNECTED));
            assertEquals(IGNORE,request.take("win",BOND_BONDED,STATE_DISCONNECTED));
        }
        request.queue("win");
        request.clear();
        assertFalse(request.waiting(null));
        assertEquals(IGNORE,request.take("win",BOND_BONDED,STATE_DISCONNECTED));
    }
}
