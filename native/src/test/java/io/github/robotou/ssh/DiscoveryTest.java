package io.github.robotou.ssh;

import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.sshd.server.SshServer;
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class DiscoveryTest {
    @Test public void onlyCompleteUnambiguousRowsAreUsableForRecovery() throws Exception {
        String row="2\t123\tsh\tbuild\t/work dir\n";
        assertTrue(RobotouServer.snapshot("").isEmpty());
        var rows=RobotouServer.snapshot(row+"0\t456\tsh\ttest\t/tmp\tfile");
        assertEquals(2,rows.size());
        assertEquals("build",rows.get(0).name);
        assertEquals(2,rows.get(0).clients);
        assertEquals("/work dir",rows.get(0).directory);
        assertEquals("/tmp\ufffdfile",rows.get(1).displayDirectory());
        for(String data:List.of("\n","garbage",row+"bad",row+row,row+"\n",
                row.replace("build","bad;id"),row.replace("123","-1"),"999999999"+row)){
            assertEquals("badList",assertThrows(RobotouServer.Failure.class,
                    ()->RobotouServer.snapshot(data)).state);
        }
        String path="/dir\u202e"+"x".repeat(400);
        var entry=new RobotouServer.Entry("a",0,path);
        assertFalse(entry.displayDirectory().contains("\u202e"));
        assertTrue(entry.displayDirectory().endsWith("…"));
        assertEquals(path,entry.directory);
    }

    private NativeActivity.Tab tab(JSONObject h,String mode,String name,String old) throws Exception {
        var t=new NativeActivity.Tab(h,UUID.randomUUID().toString().replace("-",""),mode);
        t.started=true;
        t.remote=name;
        if(old!=null)t.legacy=new JSONObject().put("host",h.getString("id")).put("mode",mode)
                .put("id",t.id).put("remote",name).put("alias",old);
        return t;
    }
    @Test public void migrationKeepsTmuxAndUnverifiedOrLocalOnlyLabels() throws Exception {
        var h=new JSONObject().put("id","a");
        var other=new JSONObject().put("id","b");
        var fresh=tab(h,"robotou","one",null);
        var tmux=tab(h,"tmux","",null);
        var old=tab(h,"robotou","one","shared");
        var local=tab(h,"robotou","two","local");
        var absent=tab(h,"robotou","gone","");
        var foreign=tab(other,"robotou","one","shared");
        var tabs=List.of(fresh,tmux,old,local,absent,foreign,tab(h,"plain","",null));
        assertEquals(5,NativeActivity.savedSessions(tabs).length());
        var rows=RobotouServer.snapshot("1\t1\tsh\tone\t/tmp\n1\t1\tsh\ttwo\t/tmp\n");
        NativeActivity.retireVerified(tabs,fresh,rows);
        assertNotNull(old.legacy);
        rows.get(0).alias="shared";
        for(int pass=0;pass<2;pass++){
            NativeActivity.retireVerified(tabs,fresh,rows);
            assertNull(old.legacy);
            var out=NativeActivity.savedSessions(tabs);
            assertEquals(4,out.length());
            assertEquals(tmux.id,out.getJSONObject(0).getString("id"));
            assertEquals("local",out.getJSONObject(1).getString("alias"));
            assertEquals(absent.id,out.getJSONObject(2).getString("id"));
            assertEquals("b",out.getJSONObject(3).getString("host"));
            assertFalse(out.toString().contains(fresh.id));
        }
    }
    @Test public void candidateDoesNotChangeCredentialIdentity() throws Exception {
        var h=new JSONObject().put("host","192.0.2.2").put("port",2222).put("user","me");
        String bound=CredentialStore.binding(h,"a",false);
        h.put("dial","station.lan");
        assertEquals("station.lan",NativeActivity.dialHost(h));
        assertEquals(bound,CredentialStore.binding(h,"a",false));
        assertNotEquals(bound,CredentialStore.binding(h,"b",false));
        assertNotEquals(bound,CredentialStore.binding(h.put("user","other"),"a",false));
        assertThrows(IllegalArgumentException.class,()->SshRoute.system(()->null).dial("host:22/path"));
    }

    @Test public void addressChangesOnlyTheSocketAndWrongKeyStopsBeforePassword()throws Exception{
        SshServer server=SshServer.setUpDefaultServer();
        server.setHost("127.0.0.1");server.setPort(0);
        server.setKeyPairProvider(new SimpleGeneratorHostKeyProvider());
        AtomicInteger auth=new AtomicInteger(),success=new AtomicInteger();
        server.setPasswordAuthenticator((user,password,session)->{auth.incrementAndGet();return true;});
        server.start();
        try{
            int port=server.getPort();
            String[] pin={null};
            for(boolean accept:List.of(false,true)){
                List<String> states=new ArrayList<>();
                var route=SshRoute.system(()->null).dial("127.0.0.1");
                var ssh=new SshConnection("old.invalid",port,"test",new SshConnection.Events(){
                    public boolean trust(String endpoint,String fingerprint){
                        assertEquals("[old.invalid]:"+port,endpoint);
                        if(pin[0]==null)pin[0]=fingerprint;
                        return accept&&pin[0].equals(fingerprint);
                    }
                    public void authenticated(){success.incrementAndGet();}
                    public boolean verifyOnly(){return true;}
                    public void state(String value){states.add(value);}
                    public void output(byte[] bytes){fail();}
                },route);
                ssh.run(new byte[]{1},null,null,false);
                assertEquals(accept?1:0,auth.get());
                assertEquals(auth.get(),success.get());
                assertEquals(List.of("connecting",accept?"verified":"untrusted"),states);
                assertEquals("127.0.0.1",route.sameNetwork().dialHost);
            }
        }finally{server.stop(true);}
    }
}
