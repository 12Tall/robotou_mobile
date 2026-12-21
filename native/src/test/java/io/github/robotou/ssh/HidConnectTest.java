package io.github.robotou.ssh;

import org.junit.Test;
import static org.junit.Assert.*;
import static android.bluetooth.BluetoothDevice.*;
import static android.bluetooth.BluetoothProfile.*;
import static io.github.robotou.ssh.HidConnect.Step.*;

public class HidConnectTest {
    private final HidConnect<String> request=new HidConnect<>(false);

    @Test public void onlyDialAnIdleBondedComputerOnce(){
        request.queue("win");
        assertEquals(IGNORE,request.take("other",BOND_BONDED,STATE_DISCONNECTED));
        assertEquals(CONNECT,request.take("win",BOND_BONDED,STATE_DISCONNECTED));
        assertEquals(IGNORE,request.take("win",BOND_BONDED,STATE_DISCONNECTED));
    }
    @Test public void gamepadStillLetsTheHostReconnect(){
        HidConnect<String> request=new HidConnect<>(true);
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

    @Test public void keyboardRejectsInboundAndRechecksBeforeOnePhoneDial(){
        for(int state:new int[]{STATE_CONNECTING,STATE_CONNECTED,STATE_DISCONNECTING}){
            request.clear();
            assertFalse(request.accepts("desk",null));
            request.queue("desk");
            assertFalse(request.hostConnecting("desk"));
            assertEquals(state==STATE_DISCONNECTING?WAIT:DISCONNECT,request.take("desk",BOND_BONDED,state));
            assertFalse(request.accepts("desk",null));
            assertEquals(WAIT,request.take("desk",BOND_BONDED,state));
            assertEquals(IGNORE,request.take("other",BOND_BONDED,STATE_DISCONNECTED));
            assertEquals(CONNECT,request.take("desk",BOND_BONDED,STATE_DISCONNECTED));
            assertTrue(request.accepts("desk",null));
            assertFalse(request.accepts("other",null));
            assertEquals(IGNORE,request.take("desk",BOND_BONDED,STATE_DISCONNECTED));
            request.clear();
            assertTrue(request.accepts("desk","desk"));
            assertFalse(request.accepts("desk",null));
        }
    }

    @Test public void onlySelectedPairingCanAdvanceAndCancellationBlocksLateReports(){
        request.pair("linux");
        assertFalse(request.pairing("other"));
        assertTrue(request.pairing("linux"));
        assertFalse(request.accepts("linux",null));
        request.queue("linux");
        assertFalse(request.pairing("linux"));
        assertEquals(DISCONNECT,request.take("linux",BOND_BONDED,STATE_CONNECTED));
        assertEquals(CHECK_BOND,request.take("linux",BOND_NONE,STATE_DISCONNECTED));
        assertFalse(request.accepts("linux",null));
        request.queue("linux");
        assertEquals(CONNECT,request.take("linux",BOND_BONDED,STATE_DISCONNECTED));
        request.clear();
        assertFalse(request.accepts("linux",null));
        assertFalse(request.initiated("linux"));
    }
}
