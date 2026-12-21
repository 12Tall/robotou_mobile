package io.github.robotou.ssh;

import com.jcraft.jsch.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.apache.sshd.server.SshServer;
import org.apache.sshd.server.channel.ChannelSession;
import org.apache.sshd.server.command.Command;
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider;
import org.apache.sshd.server.shell.ProcessShellFactory;
import org.apache.sshd.server.subsystem.SubsystemFactory;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;
import static io.github.robotou.ssh.RemoteFiles.*;

public class RemoteFilesTest {
    @Rule public TemporaryFolder tmp=new TemporaryFolder();
    @Test public void filenamesAndPaths(){
        assertEquals("'/tmp/ab'\\'' cd'",quoted("/tmp/ab' cd"));
        for(String name:new String[]{"..",".","x/y","abc\r","a\nb","a\u001b[0m","a\u202eexe"," "})
            assertFalse(valid(name));
        assertThrows(IllegalArgumentException.class,()->quoted("/tmp/run\n"));
        assertEquals("/new",join("/","new"));
    }
    static final String SFTP="/usr/lib/openssh/sftp-server";
    static void fixture(SshServer server,String home){
        server.setSubsystemFactories(Collections.singletonList(new SubsystemFactory(){
            public String getName(){return "sftp";}
            public Command createSubsystem(ChannelSession channel) throws IOException {
                return new ProcessShellFactory(SFTP,SFTP,"-d",home).createShell(channel);
            }
        }));
    }
    @Test public void realTransfers() throws Exception {
        Assume.assumeTrue(new File(SFTP).canExecute());
        String home=tmp.getRoot().getCanonicalPath();
        String pass=UUID.randomUUID().toString();
        try(SshServer server=SshServer.setUpDefaultServer()){
            server.setHost("127.0.0.1");server.setPort(0);
            server.setKeyPairProvider(new SimpleGeneratorHostKeyProvider());
            server.setPasswordAuthenticator((u,p,s)->u.equals("fixture")&&p.equals(pass));
            fixture(server,home);
            // Model desktop commands inside the local SSH fixture, isolated from the real clipboard.
            Path clip=tmp.getRoot().toPath().resolve("clipboard");
            server.setCommandFactory((channel,command)->{
                String script;
                if(command.contains("exec pbcopy"))script="cat > \"$1\"";
                else if(command.contains("exec pbpaste"))script="cat \"$1\"";
                else throw new IOException("unexpected command");
                return new ProcessShellFactory("sh","sh","-c",script,"sh",clip.toString()).createShell(channel);
            });
            server.start();
            Session session=new JSch().getSession("fixture","127.0.0.1",server.getPort());
            session.setConfig("StrictHostKeyChecking","no");
            session.setPassword(pass);
            session.connect(8000);
            String sample="test 中文\n$()";
            assertNull(SshClipboard.exchange((ChannelExec)session.openChannel("exec"),ClipboardText.encode(sample)));
            assertEquals(sample,SshClipboard.exchange((ChannelExec)session.openChannel("exec"),null));
            Files.delete(clip);
            try(RemoteFiles files=new RemoteFiles(session)){
                files.connect();assertEquals(home,files.home());
                String dir=join(home,"? 目录*"),name="*? ' 图片\\ 1.png";
                files.mkdir(dir);
                String path=join(dir,name);
                byte[] expected=new byte[270001];new java.util.Random(0).nextBytes(expected);
                files.upload(dir,name,new ByteArrayInputStream(expected),n->{});
                assertEquals(1,files.list(dir).size());
                assertEquals(name,files.list(dir).get(0).name);
                assertThrows(FileAlreadyExistsException.class,()->files.upload(dir,name,new ByteArrayInputStream(new byte[0]),n->{}));
                assertThrows(IOException.class,()->files.upload(dir,"failed",new InputStream(){
                    public int read() throws IOException {throw new IOException();}
                },n->{}));
                assertEquals(1,files.list(dir).size());
                ByteArrayOutputStream copy=new ByteArrayOutputStream();
                files.download(path,copy,n->{});
                assertArrayEquals(expected,copy.toByteArray());
                assertArrayEquals(expected,files.preview(path));
                assertArrayEquals(expected,files.preview("~"+path.substring(home.length())));
                assertThrows(IOException.class,()->files.preview(dir));
                assertThrows(IOException.class,()->files.preview("unknown.png"));
                Path oversized=Path.of(home,"oversized.png");
                try(RandomAccessFile file=new RandomAccessFile(oversized.toFile(),"rw")){
                    file.setLength(PreviewContent.LIMIT+1);
                }
                assertThrows(PreviewContent.TooLarge.class,()->files.preview(oversized.toString()));
                assertThrows(IOException.class,()->files.sessionTail(oversized.toString()));
                Files.delete(oversized);
                Path log=Path.of(home,"selected.jsonl");
                try(RandomAccessFile file=new RandomAccessFile(log.toFile(),"rw")){
                    file.seek(123);
                    file.write(42);
                    file.seek(123+CliTranscript.LIMIT-1);
                    file.write(43);
                }
                byte[] tail=files.sessionTail("~/selected.jsonl");
                assertEquals(CliTranscript.LIMIT,tail.length);
                assertEquals(42,tail[0]);
                assertEquals(43,tail[tail.length-1]);
                Files.delete(log);
                assertThrows(SftpException.class,()->files.delete(dir,true));
                String next=join(dir,"renamed*");
                files.rename(path,next);
                assertEquals("renamed*",files.list(dir).get(0).name);
                files.delete(next,false);files.delete(dir,true);
                assertEquals(0,files.list(home).size());
            }finally{session.disconnect();}
        }
    }
}
