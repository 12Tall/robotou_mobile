package io.github.robotou.ssh;

import java.net.*;
import java.util.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class AutoRoutingTest {
    private static InetAddress ip(String s){
        InetAddress address=AddressInventory.parseNumericIp(s);
        assertNotNull(s,address);
        return address;
    }
    private static final InetAddress A=ip("192.0.2.1"),B=ip("192.0.2.2"),C=ip("fd00::12");

    @Test public void remoteRowsCanOnlyNarrowLocalDns(){
        var dns=new ArrayList<>(List.of(A,B,B,C));
        for(String excluded:List.of("::","::1","127.0.0.4","169.254.0.1","fe80::1","ff02::1","2001:db8::4",
                "0.1.2.3","255.255.255.255","224.0.0.1","2002::1"))dns.add(ip(excluded));
        var remote=new ArrayList<>(dns);
        remote.add(ip("192.0.2.9"));
        assertEquals(List.of(B,C),RouteDecision.candidates(A,dns,remote,0));
        assertTrue(RouteDecision.candidates(A,List.of(B),remote,0).isEmpty());
        assertTrue(RouteDecision.candidates(A,dns,List.of(A),0).isEmpty());
        assertTrue(RouteDecision.candidates(A,List.of(A),remote,0).isEmpty());
        assertTrue(RouteDecision.candidates(ip("::1"),dns,remote,0).isEmpty());
    }

    @Test public void atMostFourAlternativesPerRound(){
        var addresses=new ArrayList<>(List.of(A));
        for(int i=2;i<10;i++)addresses.add(ip("192.0.2."+i));
        var first=RouteDecision.candidates(A,addresses,addresses,0);
        assertEquals(4,first.size());
        Collections.reverse(addresses);
        assertEquals(first,RouteDecision.candidates(A,addresses,addresses,2));
        assertTrue(Collections.disjoint(first,RouteDecision.candidates(A,addresses,addresses,3)));
    }

    @Test public void thresholdsStreakExpiryAndSilence(){
        RouteDecision d=new RouteDecision();
        var win=new RouteDecision.Win(B,100,70);
        for(int i=0;i<4;i++){
            assertFalse(d.record(new RouteDecision.Win(C,100,71),i));
            assertFalse(d.record(new RouteDecision.Win(C,30,11),i));
        }
        assertFalse(d.record(win,10));
        assertFalse(d.record(win,20));
        assertFalse(d.record(null,30));
        assertFalse(d.record(win,40));
        assertFalse(d.record(new RouteDecision.Win(C,30,10),50));
        assertFalse(d.record(win,60));
        assertFalse(d.record(win,70));
        assertNull(d.best(70));
        assertTrue(d.record(win,80));
        assertEquals(win,d.best(660079));
        assertNull(d.best(660080));
        assertFalse(d.record(null,660081));
        assertFalse(d.record(win,700000));
        assertFalse(d.record(win,700001));
        assertFalse(d.record(win,700002));
        assertEquals(win,d.best(700002));
        assertFalse(d.record(win,86_400_078));
        assertFalse(d.record(win,86_400_079));
        assertTrue(d.record(win,86_400_080));
        d.record(null,86_400_081);
        assertNull(d.best(86_400_081));
    }

    @Test public void stalePreferenceCannotAddADestination(){
        InetAddress[] dns={A,B,C};
        assertFalse(SshRoute.prioritize(dns,ip("192.0.2.3")));
        assertArrayEquals(new InetAddress[]{A,B,C},dns);
        assertTrue(SshRoute.prioritize(dns,C));
        assertArrayEquals(new InetAddress[]{C,A,B},dns);
    }

    @Test public void numericAddressesOnlyAndBoundedRows()throws Exception{
        for(String invalid:List.of("host.invalid","1.2.3.04","::1%abc","fe80::1%wlan0","1:::1",
                "::ffff:127.0.0.1","::ffff:7f00:1","1:2:3:4:5:6:7:8:9","256.1.1.1","192.0.2.1:22","::1\n"))
            assertNull(invalid,AddressInventory.parseNumericIp(invalid));
        AddressInventory inventory=new AddressInventory();
        inventory.legacy("eth0 192.0.2.1\neth1 bad.host\nlo ::1\nbad\u202e 192.0.2.2");
        assertEquals(2,inventory.entries().size());
        JSONArray rows=new JSONArray();
        for(int i=0;i<300;i++)rows.put(new JSONArray().put("eth"+i).put("fd00::12"));
        inventory.update(new JSONObject().put("network_addresses",rows));
        assertEquals(256,inventory.entries().size());
        assertEquals(C,inventory.entries().get(0).address());
    }

    @Test public void inventoryRefreshUsesLosslessUnsignedTokens()throws Exception{
        AddressInventory inventory=new AddressInventory();
        assertEquals("0",inventory.request(10));
        JSONObject request=new JSONObject().put("id",1);
        inventory.update(new JSONObject("{\"network_addresses\":[[\"eth0\",\"192.0.2.1\"]]}"));
        assertNull(inventory.request(60009));
        assertEquals(request.toString(),MetricSource.withToken(request,null));
        String token=inventory.request(60010);
        assertEquals("9808017947864152005",token);
        assertTrue(MetricSource.withToken(request,token).endsWith("\"known_addresses\":9808017947864152005}"));
        inventory.update(new JSONObject());
        assertEquals(A,inventory.entries().get(0).address());
        inventory.update(new JSONObject("{\"network_addresses\":[[\"eth0\",\"192.0.2.1\"],[\"桥/1\",\"fd00::1\"]]}"));
        assertEquals("5313434882762706843",inventory.request(120010));
        inventory.update(new JSONObject().put("network_addresses",new JSONArray()));
        assertTrue(inventory.entries().isEmpty());
        assertEquals("5716138445788391948",inventory.request(180010));
    }

    @Test public void defaultRouteReportsActualPeer(){
        try(ServerSocket listener=new ServerSocket(0,1,InetAddress.getLoopbackAddress());
            SshRoute route=SshRoute.system(()->B);
            Socket socket=route.createSocket(listener.getInetAddress().getHostAddress(),listener.getLocalPort())){
            assertTrue(route.system());
            assertEquals(listener.getInetAddress(),route.peer());
            assertEquals(route.peer(),socket.getInetAddress());
        }catch(Exception error){throw new AssertionError(error);}
    }
}
