package io.github.robotou.ssh;

import com.jcraft.jsch.JSch;
import com.jcraft.jsch.Session;
import java.io.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.sshd.server.SshServer;
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider;
import org.apache.sshd.server.shell.ProcessShellFactory;
import org.json.JSONObject;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class HostMetricsTest {
    @Rule public TemporaryFolder tmp=new TemporaryFolder();

    @Test public void ratesRequireTwoMonotonicSamples(){
        String report="cpu=1000 400 4\nnet=200 300\nio=10 23\nmem=124 256\ndisk=45 78 32\n";
        HostMetrics first=HostMetrics.shell(report,null,100,10);
        assertEquals("—",HostMetrics.percent(first.cpu));
        assertEquals(-1,first.rx);
        assertEquals(124*1024,first.mem);
        HostMetrics next=HostMetrics.shell("cpu=1100 420 4\nnet=400 310\nio=12 27",first,2100,42);
        assertEquals(80,next.cpu,0);
        assertEquals(100,next.rx);
        assertEquals(5,next.tx);
        assertEquals(512,next.read);
        assertEquals(1024,next.write);
        assertEquals(42,next.rtt);
        HostMetrics reset=HostMetrics.shell(report,next,2300,20);
        assertEquals(-1,reset.rx);
        assertEquals(-1,reset.write);
        assertEquals("—",HostMetrics.percent(reset.cpu));
        assertEquals(-1,HostMetrics.shell(report,first,130,1).tx);
    }
    @Test public void partialAndUnsafeReadings(){
        HostMetrics m=HostMetrics.shell("temp=1 82000\ntemp=3 60000\ntemp=3 65000\ntemp=2 90000\n"
                +"temp=3 200000\nhost=bad\u202ename\nmem=x\ndisk=xx\nbat=86 Charging",null,10,30);
        assertEquals("65 °C",m.temperature());
        assertNull(m.host);
        assertEquals("—",HostMetrics.usage(m.mem,m.total));
        assertTrue(m.charging);
        assertEquals("—",HostMetrics.percent(101));
        assertEquals("—",HostMetrics.speed(-1));
        assertEquals("0 B/s",HostMetrics.speed(0));
    }
    @Test public void v2OptionalFields()throws Exception{
        JSONObject fields=new JSONObject("{\"cpu_percent\":29.6,\"cpu_temp_c\":52,\"disk_read_bps\":1024,"
                +"\"workspace_disk\":{\"used\":123,\"total\":456,\"available\":300},\"net_tx_bps\":42}");
        HostMetrics m=HostMetrics.rpc(fields,"Linux","/work",57);
        assertEquals(456,m.capacity);
        assertEquals("/work",m.directory);
        assertEquals(300,m.available);
        assertEquals("52 °C",m.temperature());
        assertEquals(42,m.tx);
        assertEquals(-1,m.rx);
        assertTrue(m.summary().contains("CPU 30%"));
        assertEquals("—",HostMetrics.rpc(new JSONObject(),"",null,1).temperature());
    }

    @Test public void plainLinuxOverSharedTransport()throws Exception{loopback(null,false);}
    @Test public void previewServerOverSharedTransport()throws Exception{
        String binary=System.getenv("ROBOTOU_TEST_METRICS_SERVER");
        Assume.assumeTrue(binary!=null);
        loopback(binary,true);
    }
    @Test public void bundledServerUsesCachedSupplement()throws Exception{
        String binary=System.getenv("ROBOTOU_TEST_LEGACY_SERVER");
        Assume.assumeTrue(binary!=null);
        loopback(binary,false);
    }
    @Test public void releaseAddressProtocol()throws Exception{
        String binary=System.getenv("ROBOTOU_TEST_ADDRESS_SERVER");
        Assume.assumeTrue(binary!=null);
        loopback(binary,true,true);
    }
    private void loopback(String binary,boolean modern)throws Exception{loopback(binary,modern,false);}
    private void loopback(String binary,boolean modern,boolean addressCap)throws Exception{
        Assume.assumeTrue(new File("/proc/stat").isFile()&&new File("/usr/bin/env").canExecute());
        String home=tmp.getRoot().getAbsolutePath();
        CountDownLatch pending=new CountDownLatch(1);
        AtomicInteger probes=new AtomicInteger(),streams=new AtomicInteger(),inventories=new AtomicInteger();
        SshServer server=SshServer.setUpDefaultServer();
        server.setHost("127.0.0.1");server.setPort(0);
        server.setKeyPairProvider(new SimpleGeneratorHostKeyProvider());
        server.setPasswordAuthenticator((user,password,s)->"fixture".equals(user)&&"loop".equals(password));
        server.setCommandFactory((channel,command)->{
            if(command.equals(ServerWire.COMMAND)&&binary!=null){
                streams.incrementAndGet();
                return new ProcessShellFactory("env","/usr/bin/env","-i","HOME="+home,"PATH=/usr/bin:/bin",
                        "ROBOTOU_SERVER_DIR="+home+"/run",binary,"server","stdio").createShell(channel);
            }
            if(command.equals(MetricSource.ADDRESSES)){
                inventories.incrementAndGet();
                return new ProcessShellFactory("/bin/echo","/bin/echo","eth0 192.0.2.1").createShell(channel);
            }
            if(!command.equals(MetricSource.REPORT))throw new IOException();
            if(probes.incrementAndGet()==3&&binary==null){
                pending.countDown();
                return new ProcessShellFactory("/bin/sleep","/bin/sleep","12").createShell(channel);
            }
            return new ProcessShellFactory("env","/usr/bin/env","-i","HOME="+home,"/bin/sh","-c",command).createShell(channel);
        });
        server.start();
        Session ssh=new JSch().getSession("fixture","127.0.0.1",server.getPort());
        try{
            ssh.setConfig("StrictHostKeyChecking","no");
            ssh.setPassword("loop");ssh.connect(5000);
            var clock=new java.util.concurrent.atomic.AtomicLong(100);
            try(MetricSource source=new MetricSource(ssh,binary!=null,clock::get)){
                HostMetrics initial=source.sample(home);
                assertTrue(initial.total>0);
                var addresses=source.inventory.entries();
                assertFalse(addresses.isEmpty());
                if(addressCap)assertTrue(addresses.stream().anyMatch(row->row.address().isLoopbackAddress()));
                else assertEquals("eth0",addresses.get(0).name());
                Thread.sleep(250);
                // Cross the actual 60 s request boundary. An unchanged server must omit the rows.
                clock.addAndGet(60_000);
                HostMetrics m=source.sample(home);
                assertSame(addresses,source.inventory.entries());
                if(addressCap)assertNull(source.inventory.request(clock.get()));
                assertEquals(addressCap?0:1,inventories.get());
                assertTrue(m.os,m.os.contains("Linux"));
                assertTrue("CPU "+m.cpu,m.cpu>=0&&m.cpu<=100);
                assertTrue(m.cores>0);
                assertTrue(m.capacity>0);
                assertEquals(modern?home:null,m.directory);
                assertEquals(binary==null?0:1,streams.get());
                assertEquals(binary==null?2:modern?0:1,probes.get());
            }
            if(binary==null){
                MetricSource cancelled=new MetricSource(ssh,false);
                FutureTask<HostMetrics> inFlight=new FutureTask<>(()->cancelled.sample(home));
                new Thread(inFlight).start();
                assertTrue(pending.await(3,TimeUnit.SECONDS));
                cancelled.close();
                assertThrows(ExecutionException.class,()->inFlight.get(3,TimeUnit.SECONDS));
            }
            assertTrue(ssh.isConnected());
            assertTrue(RobotouServer.execute(ssh,MetricSource.REPORT,null,5).contains("os=Linux"));
        }finally{
            ssh.disconnect();
            server.stop(true);
            if(binary!=null){
                ProcessBuilder stop=new ProcessBuilder(binary,"server","stop");
                stop.environment().put("HOME",home);
                stop.environment().put("ROBOTOU_SERVER_DIR",home+"/run");
                stop.start().waitFor();
            }
        }
    }
}
