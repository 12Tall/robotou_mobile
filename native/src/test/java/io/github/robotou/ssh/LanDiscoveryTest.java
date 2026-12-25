package io.github.robotou.ssh;

import java.net.InetAddress;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class LanDiscoveryTest {
    @Test public void acceptsAddressHintsWithoutTrustingServiceNames()throws Exception{
        InetAddress ip=InetAddress.getByName("192.0.2.7");
        var host=LanDiscovery.candidate("lab\u202E\nssh",ip,2222);
        assertEquals("lab  ssh",host.name());
        assertEquals("192.0.2.7:2222",host.endpoint());
        assertTrue(LanDiscovery.candidate("v6",InetAddress.getByName("fd00::2"),22).endpoint().endsWith("]:22"));
        for(int port:List.of(0,65536,-1))assertNull(LanDiscovery.candidate("a",ip,port));
        for(String raw:List.of("127.0.0.1","::","::1","0.0.0.0","239.1.0.1","ff02::1","fe80::4","255.255.255.255"))
            assertNull(LanDiscovery.candidate("a",InetAddress.getByName(raw),22));
        assertNull(LanDiscovery.candidate("a",null,22));
        assertNull(LanDiscovery.candidate("\n\r",ip,22));
    }

    @Test public void aliasesCollapseByEndpointAndRelocationKeepsThePort()throws Exception{
        var office=InetAddress.getByName("192.0.2.10");
        var a=LanDiscovery.candidate("test",office,22);
        var alias=LanDiscovery.candidate("second",office,22);
        var custom=LanDiscovery.candidate("test",office,2200);
        var other=LanDiscovery.candidate("test",InetAddress.getByName("192.0.2.11"),22);
        var entries=List.of(a,alias,custom,other);
        assertEquals(List.of(a,custom,other),LanDiscovery.distinct(entries,0));
        assertEquals(List.of(a,other),LanDiscovery.distinct(entries,22));
        assertEquals(List.of(custom),LanDiscovery.distinct(entries,2200));
        assertEquals(List.of(alias),LanDiscovery.distinct(List.of(alias),22));
    }
}
