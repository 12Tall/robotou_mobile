package io.github.robotou.ssh;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.apache.sshd.server.SshServer;
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider;
import org.apache.sshd.server.shell.ProcessShellFactory;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

/** Opt in with ROBOTOU_TEST_AVD=emulator-PORT after installing both debug APKs. */
public class DeviceLoopTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    @Test public void manualResume() throws Exception { exercise(false,false); }
    @Test public void automaticResume() throws Exception { exercise(true,false); }

    @Test public void sustainedOutput() throws Exception { exercise(true,true); }

    private String readText(Path file) throws IOException {
        return new String(Files.readAllBytes(file),java.nio.charset.StandardCharsets.UTF_8);
    }

    @Test public void deviceKeyLogin() throws Exception { exercise(false,false,true); }

    private static void chunk(DataOutputStream out,String type,byte[] bytes)throws IOException{
        java.util.zip.CRC32 crc=new java.util.zip.CRC32();
        crc.update(type.getBytes(java.nio.charset.StandardCharsets.US_ASCII));crc.update(bytes);
        out.writeInt(bytes.length);out.writeBytes(type);out.write(bytes);out.writeInt((int)crc.getValue());
    }
    // A reproducible RGB test pattern without java.desktop in the Android test classpath.
    private static void testPng(Path path,int width,int height)throws IOException{
        try(DataOutputStream out=new DataOutputStream(Files.newOutputStream(path))){
            out.writeLong(0x89504e470d0a1a0aL);
            chunk(out,"IHDR",java.nio.ByteBuffer.allocate(13).putInt(width).putInt(height)
                    .put((byte)8).put((byte)2).array());
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            try(java.util.zip.DeflaterOutputStream z=new java.util.zip.DeflaterOutputStream(bytes)){
                byte[] row=new byte[1+width*3];
                for(int y=0;y<height;y++){
                    for(int x=0;x<width;x++){
                        int seed=(y*width+x)*0x45d9f3b;
                        int rgb=(seed^(seed>>>16))*0x45d9f3b;
                        if(width==240)rgb=y>height-10-(x/40+1)*8&&x%40>4?0x138a83:0xe7f2f4;
                        row[3*x+1]=(byte)(rgb>>16);row[3*x+2]=(byte)(rgb>>8);row[3*x+3]=(byte)rgb;
                    }
                    z.write(row);
                    if(bytes.size()>65536){chunk(out,"IDAT",bytes.toByteArray());bytes.reset();}
                }
            }
            chunk(out,"IDAT",bytes.toByteArray());chunk(out,"IEND",new byte[0]);
        }
    }

    private void exercise(boolean automatic,boolean sustained) throws Exception {
        exercise(automatic,sustained,false);
    }

    private static String adbCommand(String serial,String... args)throws Exception{
        List<String> command=new ArrayList<>(List.of("adb","-s",serial));
        command.addAll(Arrays.asList(args));
        Process adb=new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.INHERIT).start();
        try{
            assertTrue("adb "+args[0]+" timeout",adb.waitFor(15,TimeUnit.SECONDS));
            String reply=new String(adb.getInputStream().readAllBytes(),java.nio.charset.StandardCharsets.UTF_8).trim();
            assertEquals(reply,0,adb.exitValue());
            return reply;
        }finally{if(adb.isAlive())adb.destroy();}
    }

    private record ImagePort(String serial,String port) implements AutoCloseable {
        static ImagePort open(String serial,int port)throws Exception{
            adbCommand(serial,"wait-for-device");
            // Ask for the fixture's exact ephemeral port on both ends and never
            // replace an existing mapping. Avoid device-dependent tcp:0 handling.
            adbCommand(serial,"reverse","--no-rebind","tcp:"+port,"tcp:"+port);
            return new ImagePort(serial,Integer.toString(port));
        }
        @Override public void close()throws Exception{
            adbCommand(serial,"wait-for-device");
            adbCommand(serial,"reverse","--remove","tcp:"+port);
        }
    }

    private void exercise(boolean automatic,boolean sustained,boolean keyLogin) throws Exception {
        // Only the isolated image test build accepts a physical device. The usual
        // suite never delegates tests to whichever phone happens to be connected.
        boolean usb=BuildConfig.APPLICATION_ID.endsWith(".imagecheck.preview");
        String serial=System.getenv(usb?"ROBOTOU_TEST_IMAGE_DEVICE":"ROBOTOU_TEST_AVD");
        if(usb){
            Assume.assumeFalse(automatic||keyLogin);
            assertTrue("Specify ROBOTOU_TEST_IMAGE_DEVICE",serial!=null&&!serial.isBlank());
            assertNotNull("Specify ROBOTOU_TEST_IMAGE_SERVER",System.getenv("ROBOTOU_TEST_IMAGE_SERVER"));
            assertTrue("OpenSSH SFTP server required",Files.isExecutable(Path.of(RemoteFilesTest.SFTP)));
        }else Assume.assumeTrue(serial!=null && serial.matches("emulator-[0-9]+"));
        Path dir=tmp.getRoot().toPath();
        if(keyLogin){
            Files.write(Files.createDirectory(dir.resolve("docs")).resolve("guide.txt"),"leaf preview".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            Files.write(dir.resolve("report.md"),"""
                    # SFTP preview
                    **你好** · [Guide](docs/guide.txt)

                    | Task | State |
                    | --- | ---: |
                    | 构建 | OK |

                    ```sh
                    echo "hello"
                    ```

                    ![Plot](plot.png)
                    """.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            Files.write(dir.resolve("index.html"),"""
                    <style>h1 {background:#155e75;color:white;padding:8px}td{color:#085}</style>
                    <h1>Offline</h1><script>bad()</script><p>example · <a href="https://example.org/">Docs</a></p>
                    <table><tr><th>测试</th><th>Status</th></tr><tr><td>HTML</td><td>OK</td></tr></table>
                    <img src="./plot.png" alt="Plot">
                    """.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            for(String file:List.of("sample.pdf","ball.webm")){
                try(InputStream in=DeviceLoopTest.class.getResourceAsStream("/preview/"+file)){
                    Files.copy(Objects.requireNonNull(in),dir.resolve(file));
                }
            }
            // Four seconds of mono silence, so playback tests do not make noise.
            java.nio.ByteBuffer wav=java.nio.ByteBuffer.allocate(64044).order(java.nio.ByteOrder.LITTLE_ENDIAN);
            wav.putInt(0x46464952).putInt(64036).putInt(0x45564157).putInt(0x20746d66).putInt(16)
                    .putInt(0x00010001).putInt(8000).putInt(16000).putInt(0x00100002).putInt(0x61746164).putInt(64000);
            Files.write(dir.resolve("silent.wav"),wav.array());
            testPng(dir.resolve("plot.png"),240,72);
        }
        String imageServer=System.getenv("ROBOTOU_TEST_IMAGE_SERVER");
        boolean images=imageServer!=null&&!automatic&&!keyLogin;
        if(images){
            assertTrue(Files.isExecutable(Path.of(imageServer)));
            Files.write(dir.resolve("other.txt"),"switched document".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            Path png=dir.resolve("4k sample.png");
            testPng(png,3840,2160);
            assertTrue(Files.size(png)>PreviewContent.LIMIT);
            System.out.println("Image fixture bytes "+Files.size(png));
        }
        Path task=dir.resolve("task");
        Files.write(task, """
                #!/bin/sh
                cd "$HOME" || exit 1
                echo "test session $$"
                echo 'https://example.org/docs ~/report.md ~/plot.png'
                echo '[Image #1]'
                echo "$$" > "$HOME/pid"
                # util-linux script injects a Ctrl-D when the SSH pipe closes.
                # Keep the fixture shell alive across that single synthetic EOF.
                while read -r line || read -r line; do
                    case "$line" in
                        run) echo started; echo "$$" >> "$HOME/started"; sleep 7
                             echo "$$" > "$HOME/finished"; echo "finished $$";;
                        masked) stty -echo; printf 'test hidden input'; read -r answer; stty echo
                                if [ "$answer" = '中文42!' ]; then echo 'hidden input ok'; else echo 'unexpected input'; fi;;
                        check) echo "$$" > "$HOME/verified"; echo "connected $$";;
                        ws-docs) cd "$HOME/docs" && echo "workspace inside";;
                        ws-home) cd "$HOME" && echo "workspace outside";;
                        retry-upload) touch "$HOME/.fail-next-sftp"; echo "transfer fault armed";;
                        report)
                            printf '\\033[?1049h\\033[2J\\033[H\\033[1;32mandroid\\033[0m:\\033[36m~\\033[0m $ ./task report\\n\\n'
                            printf '\\033[1;36mAPI test results\\033[0m\\n'
                            printf '\\033[32mPASS\\033[0m    /status        12 ms\\n'
                            printf '\\033[32mPASS\\033[0m    /projects      21 ms\\n'
                            printf '\\033[32mPASS\\033[0m    /search        18 ms\\n\\n'
                            printf 'Summary    ~/report.md\\nChart      ~/plot.png\\nGuide      ~/docs/guide.txt\\n\\n'
                            printf '\\033[32mReport ready\\033[0m\\n'
                            read -r dismiss
                            printf '\\033[?1049l';;
                        stream) n=0
                            while [ "$n" -lt 120 ]; do
                                awk 'BEGIN {for(i=0;i<300;i++)print "terminal-row",i,"abcdefghij"}'
                                n=$((n+1))
                                echo "tick-$n"
                                sleep 1
                            done
                            echo "stream-complete";;
                        cut) echo "$$" > "$HOME/cut";;
                    esac
                done
                """.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertTrue(task.toFile().setExecutable(true,true));
        String home=dir.toString();
        SshServer server=SshServer.setUpDefaultServer();
        if((keyLogin||images) && new java.io.File(RemoteFilesTest.SFTP).canExecute())
            RemoteFilesTest.fixture(server,home);
        server.setHost("127.0.0.1");
        server.setPort(0);
        server.setKeyPairProvider(new SimpleGeneratorHostKeyProvider());
        String pass=UUID.randomUUID().toString().replace("-","");
        Path authorized=dir.resolve(".ssh/authorized_keys");
        AtomicInteger installed=new AtomicInteger(),passwordLogins=new AtomicInteger();
        server.setPasswordAuthenticator((u,p,s)->{
            passwordLogins.incrementAndGet();
            return u.equals("android") && p.equals(pass);
        });
        server.setPublickeyAuthenticator((u,k,s)->{
            // Reject the initial verification. Retry must use the previously saved key.
            if(!keyLogin || installed.get()<2 || !u.equals("android"))return false;
            try{
                String entry=org.apache.sshd.common.config.keys.PublicKeyEntry.toString(k);
                return Files.readAllLines(authorized).contains(entry+" robotou-android");
            }catch(IOException missing){return false;}
        });
        AtomicInteger shutdowns=new AtomicInteger(),imageStreams=new AtomicInteger();
        AtomicInteger attaches=new AtomicInteger(),deployments=new AtomicInteger();
        server.setCommandFactory((channel,command)->{
            if(images&&command.equals(ServerWire.COMMAND)){
                // One legacy daemon, one interrupted stream, then the image-capable fixture.
                int attempt=imageStreams.incrementAndGet();
                if(attempt==1)return new ProcessShellFactory("env",List.of("/usr/bin/env","-i","HOME="+home,
                        "ROBOTOU_SERVER_DIR="+home+"/run","PATH=/usr/bin:/bin","/bin/sh","-c",command)).createShell(channel);
                if(attempt==2)return new ProcessShellFactory("/bin/false","/bin/false").createShell(channel);
                return new ProcessShellFactory("env",List.of("/usr/bin/env","-i","HOME="+home,
                        "ROBOTOU_SERVER_DIR="+home+"/images","PATH=/usr/bin:/bin",imageServer,"server","stdio")).createShell(channel);
            }
            var match=java.util.regex.Pattern.compile("server attach '(robotou-phone-[a-f0-9]{32})'").matcher(command);
            boolean pty=match.find() && (command.equals(RobotouServer.attach(match.group(1),false)) ||
                command.equals(RobotouServer.attach(match.group(1),true)));
            var ending=java.util.regex.Pattern.compile("server kill '(robotou-phone-([a-f0-9]{32}))'").matcher(command);
            boolean kill=ending.find()&&command.equals(new SessionShutdown("robotou",ending.group(2),ending.group(1)).command());
            if(kill&&shutdowns.incrementAndGet()==1&&keyLogin)
                return new ProcessShellFactory("/bin/false","/bin/false").createShell(channel);
            boolean install=keyLogin && command.equals(DeviceIdentity.INSTALL);
            if(install)installed.incrementAndGet();
            if(command.equals(RobotouServer.install("x86_64")))deployments.incrementAndGet();
            boolean labels=command.equals(SessionLabels.READ)||command.equals(SessionLabels.WRITE)||command.equals(SessionLabels.WATCH);
            if(!labels && !pty && !kill && !install && !command.equals(MetricSource.ADDRESSES) && !command.equals(MetricSource.REPORT) && !command.equals(ServerWire.COMMAND) && !command.equals(RobotouServer.PROBE) && !command.equals(RobotouServer.LIST) && !command.equals(RobotouServer.WORKSPACES)
                    && !command.equals(RobotouServer.install("x86_64")))throw new IOException("Unexpected command");
            List<String> args=new ArrayList<>(List.of("/usr/bin/env","-i","HOME="+home,
                "ROBOTOU_SERVER_DIR="+home+"/run","TERM=xterm-256color","SHELL=/bin/sh","PATH=/usr/bin:/bin"));
            if(pty){
                attaches.incrementAndGet();
                args.addAll(List.of("/usr/bin/script","-qefc",
                    "stty rows 24 cols 80; export SHELL=\"$HOME/task\"; "+command,"/dev/null"));
            }else args.addAll(List.of("/bin/sh","-c",command));
            return new ProcessShellFactory("env",args).createShell(channel);
        });
        SshServer second=SshServer.setUpDefaultServer();
        if(keyLogin){
            second.setHost("127.0.0.1");second.setPort(0);
            second.setKeyPairProvider(new SimpleGeneratorHostKeyProvider());
            second.setPasswordAuthenticator((user,p,session)->"android".equals(user)&&p.equals(pass));
            // A full-screen conversation that has no local scrollback. Only the
            // expected SGR wheel-up report can reveal the earlier message.
            second.setShellFactory(new ProcessShellFactory("/bin/bash","/bin/bash","-c","""
                printf '\\033[?1049h\\033[?1000h\\033[?1006h\\033[H[Allow]'
                IFS= read -r -d M press || exit 10
                IFS= read -r -d m release || exit 11
                [[ "$press" == $'\\033[<0;2;1' && "$press" == "$release" ]] || exit 12
                printf '\\033[HLatest message'
                IFS= read -r -d M wheel || exit 1
                [[ "$wheel" == $'\\033[<64;'* ]] || exit 2
                printf '\\033[?1000l\\033[?1006l\\033[2J\\033[HEarlier message'
                IFS= read -r -d '~' page || exit 3
                [[ "$page" == $'\\033[6' ]] || exit 4
                printf '\\033[?1049l\\033[H1. Allow once'
                IFS= read -r -n 1 digit || exit 13
                [[ "$digit" == 1 ]] || exit 14
                printf '\\033[2J\\033[H\\033[36m$ tail -f api.log\\033[0m\\n\\n'
                printf '14:02:11  GET /status     200\\n14:02:12  GET /projects   200\\n14:02:13  GET /search     200\\n\\n'
                printf 'other session [Y/n] '
                dd bs=1 count=1 of=/dev/null 2>/dev/null
                exit 0
                """));
            second.start();
        }
        Process probe=null;
        server.start();
        try(ImagePort forwarded=usb?ImagePort.open(serial,server.getPort()):null){
            Path status=dir.resolve("status");
            probe=new ProcessBuilder("adb","-s",serial,"shell","am","instrument","-w","-r",
                "-e","port",usb?forwarded.port():Integer.toString(server.getPort()),"-e","testValue",pass,
                "-e","other",Integer.toString(second.getPort()),
                "-e","imageLoop",images?"yes":"no",
                "-e","keyLogin",keyLogin?"yes":"no",
                "-e","sftp",new java.io.File(RemoteFilesTest.SFTP).canExecute()?"yes":"no",
                "-e","capture","yes".equals(System.getenv("ROBOTOU_CAPTURE_FIXTURE"))?"yes":"no",
                "-e","auto",automatic?"yes":"no","-e","stream",sustained?"yes":"no",
                BuildConfig.APPLICATION_ID+".test/io.github.robotou.ssh.NativeSmoke")
                .redirectErrorStream(true).redirectOutput(status.toFile()).start();
            int cuts=0;
            long limit=System.nanoTime()+TimeUnit.SECONDS.toNanos(sustained?300:120);
            while(probe.isAlive()&&System.nanoTime()<limit){
                if(automatic && cuts<2 && Files.exists(dir.resolve(cuts==0?"started":"cut"))){
                    Thread.sleep(500);
                    server.getActiveSessions().forEach(s->s.close(true));
                    cuts++;
                }
                Thread.sleep(100);
            }
            String result=readText(status);
            if(images||keyLogin)result.lines().filter(line->line.contains("image loop")||line.contains("failure=")).forEach(System.out::println);
            String stage=result.lines().filter(line->line.startsWith("INSTRUMENTATION_STATUS: stage="))
                .reduce((a,b)->b).orElse("no stage");
            assertFalse(stage,probe.isAlive());
            assertTrue(stage,result.contains("INSTRUMENTATION_RESULT: native=ok"));
            if(automatic)assertTrue(stage,result.contains("INSTRUMENTATION_RESULT: automatic="));
            String pid=readText(dir.resolve("pid"));
            assertEquals(pid,readText(dir.resolve("started")));
            assertEquals(pid,readText(dir.resolve("finished")));
            assertEquals(pid,readText(dir.resolve("verified")));
            if(keyLogin){
                if(new java.io.File(RemoteFilesTest.SFTP).canExecute())
                    assertArrayEquals(new byte[]{0,1,2,3,-1},Files.readAllBytes(dir.resolve("sample image.png")));
                assertEquals(3,installed.get());
                assertEquals(1,passwordLogins.get());
                assertEquals(1,Files.readAllLines(authorized).size());
                assertEquals("rw-------",java.nio.file.attribute.PosixFilePermissions.toString(Files.getPosixFilePermissions(authorized)));
            }
            assertEquals(automatic?0:keyLogin?2:1,shutdowns.get());
            if(!automatic){
                ProcessBuilder list=new ProcessBuilder(dir.resolve(".robotou/bin/robotou").toString(),"server","list");
                list.environment().put("HOME",home);list.environment().put("ROBOTOU_SERVER_DIR",home+"/run");
                Process live=list.start();
                assertTrue(live.waitFor(5,TimeUnit.SECONDS));
                assertEquals(0,live.exitValue());
                assertEquals("",new String(live.getInputStream().readAllBytes(),java.nio.charset.StandardCharsets.UTF_8).trim());
            }
            assertEquals(1,deployments.get());
            assertEquals(automatic?3:2,attaches.get());
            assertEquals(automatic?2:0,cuts);
        } finally {
            if(probe!=null && probe.isAlive())probe.destroy();
            if(keyLogin)second.stop(true);
            server.stop(true);
            if(images){
                ProcessBuilder stop=new ProcessBuilder(imageServer,"server","stop");
                stop.environment().put("HOME",home);
                stop.environment().put("ROBOTOU_SERVER_DIR",home+"/images");
                stop.start().waitFor(10,TimeUnit.SECONDS);
            }
            Path robotou=dir.resolve(".robotou/bin/robotou");
            if(Files.isExecutable(robotou)){
                ProcessBuilder stop=new ProcessBuilder(robotou.toString(),"server","stop");
                stop.environment().put("ROBOTOU_SERVER_DIR",home+"/run");
                stop.environment().put("HOME",home);
                stop.start().waitFor(10,TimeUnit.SECONDS);
            }
        }
    }
}
