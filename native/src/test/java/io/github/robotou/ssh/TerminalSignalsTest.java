package io.github.robotou.ssh;

import org.junit.Test;
import java.nio.charset.StandardCharsets;
import static io.github.robotou.ssh.TerminalSignals.Signal.*;
import static org.junit.Assert.*;

public class TerminalSignalsTest {
    private final TerminalSignals parser=new TerminalSignals();
    private TerminalSignals.Signal feed(String value){return parser.read(value.getBytes(StandardCharsets.UTF_8));}
    @Test public void splitControls(){
        assertEquals(NONE,feed("\033]133;"));
        assertEquals(RUNNING,feed("C\007"));
        assertEquals(NONE,feed("\033]133;D;0\033"));
        assertEquals(DONE,feed("\\"));
        assertEquals(FAILED,feed("\033]633;D;1\007"));
        assertEquals(ATTENTION,feed("\033]777;notify;title;message\007"));
        assertEquals(NONE,feed("\033]9;4;1;100\007"));
        assertEquals(NONE,feed("\033]0;[Y/n]\007"));
    }
    @Test public void workspaceFromSplitOsc(){
        feed("\033]7;file://host/work/a%20b/");
        feed("中文\033");feed("\\");
        assertEquals("/work/a b/中文",parser.directory);
        feed("\033]7;file:///tmp/a+b\007");
        assertEquals("/tmp/a+b",parser.directory);
        for(String bad:new String[]{"https://host/test","file:///a/%2E%2E/b","file:///tmp%0A","file:///a#b",
                "file:///bad%zz","file://host/tmp/"+"z".repeat(9000)}){
            feed("\033]7;"+bad+"\007");
            assertNull(parser.directory);
        }
    }
    @Test public void ordinaryShell(){
        assertFalse(parser.command("continue?"));
        assertTrue(parser.command("me@host:~$ sleep 5"));
        assertFalse(parser.returned("me@host:~$ sleep 5"));
        assertTrue(parser.returned("me@host:~$"));
        assertFalse(parser.returned("me@host:~$"));
        assertTrue(parser.command("# whoami"));
        assertEquals(FAILED,feed("\033]133;D;9\007"));
        assertFalse(parser.watching());
    }
    @Test public void interactivePrompt(){
        assertEquals(NONE,feed("log: [y/n] accepted\n"));
        assertEquals(NONE,feed("Run? \033[31m[Y"));
        assertEquals(ATTENTION,feed("/n]\033[0m "));
        assertEquals(NONE,feed(" \r\n"));
        assertEquals(ATTENTION,feed("accept (yes/no)? "));
    }
}
