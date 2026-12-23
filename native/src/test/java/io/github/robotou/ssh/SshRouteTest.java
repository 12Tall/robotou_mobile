package io.github.robotou.ssh;

import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.Test;
import org.apache.sshd.server.SshServer;
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider;
import static android.net.NetworkCapabilities.*;
import static org.junit.Assert.*;

public class SshRouteTest {
    @Test public void upstreamWeightsExpiryAndLoad(){
        var h=new SshRoute.History();
        assertEquals(50,h.stats("a",1,0).score());
        h.record("a",1,1,10);
        assertEquals(110,h.stats("a",1,1).score());
        assertEquals(150,h.stats("b",1,1).score());
        h.release(1);
        h.record("a",1,2,-1);
        assertEquals(4010,h.stats("a",1,3).score());
        assertEquals(50,h.stats("b",1,3).score());
        h.record("a",1,4,50);
        assertEquals(new SshRoute.Stats(20,0,1),h.stats("a",1,4));
        assertEquals(120,h.stats("a",1,600003).score());
        assertEquals(150,h.stats("a",1,600004).score());
        h.release(1);
        assertEquals(50,h.stats("a",1,600005).score());
        assertEquals(33000,new SshRoute.Stats(5000,10,120).score());
    }
    static class Fake implements SshRoute.Link {
        final long id;
        int attempts;
        boolean fail;
        Fake(long id,boolean fail){this.id=id;this.fail=fail;}
        public String label(){return "test"+id;}
        public long handle(){return id;}
        public InetAddress[] resolve(String host)throws IOException{
            assertEquals("nonexistent.invalid",host);
            return new InetAddress[]{InetAddress.getLoopbackAddress()};
        }
        public void bind(Socket socket)throws IOException{
            assertFalse(socket.isConnected());
            attempts++;
            if(fail)throw new IOException();
        }
    }
    @Test public void selectedOnlyAndReuseWinner()throws Exception{
        Fake first=new Fake(100,true),second=new Fake(101,false);
        try(ServerSocket server=new ServerSocket(0,5,InetAddress.getLoopbackAddress())){
            int port=server.getLocalPort();
            String endpoint=SshConnection.endpoint("nonexistent.invalid",port);
            try(SshRoute route=new SshRoute(()->List.of(first,second));
                Socket socket=route.createSocket("nonexistent.invalid",port);
                Socket peer=server.accept()){
                assertEquals("test101",route.label());
                assertEquals(1,first.attempts);
                assertEquals(1,second.attempts);
                assertEquals(1,SshRoute.history.stats(endpoint,101,SshRoute.now()).active());
                try(SshRoute check=route.sameNetwork();Socket other=check.createSocket("nonexistent.invalid",port)){
                    assertTrue(other.isConnected());
                }
                route.getOutputStream(socket).write(7);
                assertEquals(7,peer.getInputStream().read());
            }
            assertEquals(0,SshRoute.history.stats(endpoint,101,SshRoute.now()).active());
            try(SshRoute route=new SshRoute(()->List.of(first,second));
                Socket again=route.createSocket("nonexistent.invalid",port)){
                assertTrue(again.isConnected());
                assertEquals(1,first.attempts);
                assertEquals(3,second.attempts);
            }
            try(SshRoute route=new SshRoute(()->List.of(first))){
                assertThrows(IOException.class,()->route.createSocket("nonexistent.invalid",port));
                assertTrue(route.unavailable());
                assertEquals(3,second.attempts);
            }
            try(SshRoute route=new SshRoute(List::of)){
                assertThrows(IOException.class,()->route.createSocket("127.0.0.1",port));
            }
        }
    }
    @Test public void cancelDuringDnsNeverDials()throws Exception{
        CountDownLatch resolving=new CountDownLatch(1);
        Fake link=new Fake(102,false){
            public InetAddress[] resolve(String host)throws IOException{
                resolving.countDown();
                try{Thread.sleep(8000);}catch(InterruptedException ignored){}
                return super.resolve(host);
            }
        };
        SshRoute route=new SshRoute(()->List.of(link));
        FutureTask<Socket> task=new FutureTask<>(()->route.createSocket("nonexistent.invalid",22));
        new Thread(task).start();
        assertTrue(resolving.await(1,TimeUnit.SECONDS));
        route.close();
        assertThrows(ExecutionException.class,()->task.get(1,TimeUnit.SECONDS));
        assertEquals(0,link.attempts);
    }

    @Test public void vpnAndTransportRestrictions(){
        int wifi=1<<TRANSPORT_WIFI,cell=1<<TRANSPORT_CELLULAR,vpn=1<<TRANSPORT_VPN;
        assertTrue(NetworkRoutes.eligible(wifi,TRANSPORT_WIFI,false));
        assertFalse(NetworkRoutes.eligible(wifi,TRANSPORT_CELLULAR,false));
        assertTrue(NetworkRoutes.eligible(wifi|cell,TRANSPORT_CELLULAR,false));
        assertFalse(NetworkRoutes.eligible(wifi|vpn,TRANSPORT_WIFI,true));
        assertTrue(NetworkRoutes.eligible(wifi|vpn,TRANSPORT_VPN,true));
        assertFalse(NetworkRoutes.eligible(wifi,TRANSPORT_VPN,true));
    }

    @Test public void neverRetrySshRejectionOnAnotherLink()throws Exception{
        SshServer server=SshServer.setUpDefaultServer();
        server.setHost("127.0.0.1");server.setPort(0);
        server.setKeyPairProvider(new SimpleGeneratorHostKeyProvider());
        server.setPasswordAuthenticator((user,password,session)->false);
        server.start();
        try{
            for(String expected:List.of("untrusted","authFailed","noRoute")){
                Fake first=new Fake(103,false),other=new Fake(104,false);
                List<String> states=new ArrayList<>();
                int port=server.getPort();
                SshConnection ssh=new SshConnection("nonexistent.invalid",port,"fixture",new SshConnection.Events(){
                    public boolean trust(String endpoint,String key){
                        assertEquals("[nonexistent.invalid]:"+port,endpoint);
                        return !expected.equals("untrusted");
                    }
                    public void state(String value){states.add(value);}
                    public void output(byte[] data){fail();}
                },new SshRoute(()->expected.equals("noRoute")?List.of():List.of(first,other)));
                ssh.run(new byte[]{1},null,null,false);
                assertEquals(List.of("connecting",expected),states);
                assertEquals(0,other.attempts);
                assertEquals(0,SshRoute.history.stats("[nonexistent.invalid]:"+port,103,SshRoute.now()).active());
            }
        }finally{server.stop(true);}
    }
}
