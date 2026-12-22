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
                // Only the device transfer test arms this one-shot interruption.
                if(Files.deleteIfExists(Path.of(home,".fail-next-sftp")))
                    return new ProcessShellFactory("/bin/false","/bin/false").createShell(channel);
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
                if(command.equals(RobotouServer.LIST)){
                    return new ProcessShellFactory("sh","sh","-c",
                            "printf '0\\t1\\tsh\\tother\\t/\\n1\\t2\\tsh\\tbest\\t%s\\n' \"$1\"",
                            "sh",home+"/? 目录*").createShell(channel);
                }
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
                Workspace ws=new Workspace("robotou","","best","/");
                assertEquals(dir,files.listAt(null,ws).path());
                assertEquals(home,files.listAt("",ws).path());
                assertEquals(home,files.listAt(null,new Workspace("robotou","","missing",null)).path());
                assertEquals(dir,files.listAt(null,new Workspace("plain","","",dir)).path());
                assertEquals(home,files.listAt(null,new Workspace("plain","","",dir+"/absent")).path());
                assertThrows(com.jcraft.jsch.SftpException.class,()->files.listAt(dir+"/absent",ws));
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
                long[] received={0};
                files.download(path,copy,(n,size)->{
                    assertTrue(n>received[0]&&n<=size);
                    assertEquals(expected.length,size);received[0]=n;
                });
                assertEquals(expected.length,received[0]);
                assertArrayEquals(expected,copy.toByteArray());
                assertArrayEquals(expected,files.preview(path));
                assertArrayEquals(expected,files.inlineImage(home+"/",path,expected.length));
                assertThrows(PreviewContent.TooLarge.class,()->files.inlineImage(home+"/",path,expected.length-1));
                assertThrows(IOException.class,()->files.inlineImage(home+"/docs/",path,expected.length));
                Path alias=Files.createSymbolicLink(Path.of(home,"linked"),Path.of(dir));
                try{
                    assertThrows(IOException.class,()->files.inlineImage(home+"/",alias+"/"+name,expected.length));
                }finally{Files.delete(alias);}
                assertArrayEquals(expected,files.preview("~"+path.substring(home.length())));
                assertThrows(IOException.class,()->files.preview(dir));
                assertThrows(IOException.class,()->files.preview("unknown.png"));
                Path oversized=Path.of(home,"oversized.png");
                try(RandomAccessFile file=new RandomAccessFile(oversized.toFile(),"rw")){
                    file.setLength(PreviewContent.LIMIT+1);
                }
                assertThrows(PreviewContent.TooLarge.class,()->files.preview(oversized.toString()));
                ByteArrayOutputStream bounded=new ByteArrayOutputStream();
                assertThrows(PreviewContent.TooLarge.class,()->files.download(oversized.toString(),
                        bounded,(bytes,size)->fail("unexpected progress"),PreviewContent.LIMIT));
                assertEquals(0,bounded.size());
                Files.delete(oversized);
                Path note=Path.of(dir,"notes ?*.txt");
                Files.write(note,"\ufeffone\r\n二\r\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
                Files.setPosixFilePermissions(note,java.nio.file.attribute.PosixFilePermissions.fromString("rw-r-----"));
                RemoteDocument doc=files.document(note.toString());
                assertEquals("one\n二\n",doc.text);
                assertTrue(doc.changes("one\nthree\n").contains("− 二\n+ three\n"));
                files.replace(doc,"one\nthree\n");
                assertEquals("\ufeffone\r\nthree\r\n",new String(Files.readAllBytes(note),java.nio.charset.StandardCharsets.UTF_8));
                assertEquals("rw-r-----",java.nio.file.attribute.PosixFilePermissions.toString(Files.getPosixFilePermissions(note)));
                Files.setPosixFilePermissions(note,java.nio.file.attribute.PosixFilePermissions.fromString("r--r-----"));
                RemoteDocument readOnly=files.document(note.toString());
                assertThrows(RemoteDocument.Unsupported.class,()->files.replace(readOnly,"overwrite"));
                Files.setPosixFilePermissions(note,java.nio.file.attribute.PosixFilePermissions.fromString("rw-r-----"));
                RemoteDocument previous=files.document(note.toString());
                var stamp=Files.getLastModifiedTime(note);
                Files.write(note,"\ufeffone\r\nother\r\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
                Files.setLastModifiedTime(note,stamp);
                assertThrows(RemoteDocument.Conflict.class,()->files.replace(previous,"overwritten"));
                assertEquals("\ufeffone\r\nother\r\n",new String(Files.readAllBytes(note),java.nio.charset.StandardCharsets.UTF_8));
                Files.write(note,"".getBytes(java.nio.charset.StandardCharsets.UTF_8));
                files.replace(files.document(note.toString()),"中文");
                assertEquals("中文",new String(Files.readAllBytes(note),java.nio.charset.StandardCharsets.UTF_8));
                assertThrows(PreviewContent.TooLarge.class,()->files.replace(files.document(note.toString()),"中".repeat(50000)));
                Files.write(note,"a\r\nb\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
                assertThrows(RemoteDocument.Unsupported.class,()->files.document(note.toString()));
                Files.write(note,new byte[]{0,1,-1});
                assertThrows(IOException.class,()->files.document(note.toString()));
                Path linked=Files.createSymbolicLink(Path.of(dir,"shortcut"),note);
                assertThrows(RemoteDocument.Unsupported.class,()->files.document(linked.toString()));
                Files.delete(linked);
                Files.delete(note);
                assertEquals(1,files.list(dir).size());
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
