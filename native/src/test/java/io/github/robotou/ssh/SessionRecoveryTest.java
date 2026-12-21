package io.github.robotou.ssh;

import org.junit.Test;
import static org.junit.Assert.*;

public class SessionRecoveryTest {
    @Test public void onlyMissingPersistentRecordsOfferANewSession(){
        for(String mode:new String[]{"robotou","tmux","plain"}){
            NativeActivity.Tab tab=new NativeActivity.Tab(null,"1".repeat(32),mode);
            tab.state="missing";
            assertFalse(tab.canStartNew());
            tab.started=true;
            assertEquals(!mode.equals("plain"),tab.canStartNew());
            for(String state:new String[]{"waiting","connecting","online","offline","authFailed",
                    "changed","noTmux","probeFailed","exhausted","cancelled","ending"}){
                tab.state=state;
                assertFalse(state,tab.canStartNew());
            }
        }
    }
}
