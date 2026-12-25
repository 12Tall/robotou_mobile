package io.github.robotou.ssh;

import com.jcraft.jsch.ChannelExec;
import com.jcraft.jsch.Session;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** SSH control requests and PTY selection for the released robotou server. */
final class RobotouServer {
    interface Dialogs {
        InputStream approveInstall(String arch, String asset) throws IOException;
        String choose(List<Entry> entries, String fresh);
        void selected(String name, String alias);
        void installing();
        default boolean confirmCreate(String status) { return true; }
        default void listed(List<Entry> entries) {}
        default void workspaceQuery(java.util.concurrent.Callable<String> read) {}
    }

    static final class Entry {
        final String name, directory;
        final int clients;
        String alias;
        String displayDirectory(){
            StringBuilder label=new StringBuilder();
            directory.codePoints().limit(160).forEach(c->label.appendCodePoint(Character.isISOControl(c)
                    || Character.getType(c)==Character.FORMAT || c==0x2028 || c==0x2029 ? 0xfffd : c));
            if(label.length()<directory.length())label.append('…');
            return label.toString();
        }
        Entry(String name, int clients, String directory) {
            this.name = name; this.clients = clients; this.directory = directory;
        }
    }

    static final class Failure extends Exception {
        final String state;
        Failure(String state) { super(state); this.state = state; }
    }

    // Do not evaluate paths or commands returned by the server. Only use fixed
    // commands, fixed release payloads and strictly validated terminal names.
    static final String FIND = """
            r="$HOME/.robotou/bin/robotou"
            if [ ! -x "$r" ]; then
              r=$(command -v robotou 2>/dev/null) || r=
              case "$r" in /*) ;; *) r= ;; esac
            fi
            """;
    static final String PROBE = FIND + """
            if [ -n "$r" ]; then
              "$r" server status >/dev/null 2>&1; status=$?
              case "$status" in 0) echo robotou:active;; 3) echo robotou:ready;; *) exit 93;; esac
            elif [ "$(uname -s)" = Linux ]; then
              case "$(uname -m)" in
                x86_64|amd64) echo robotou:x86_64;;
                aarch64|arm64) echo robotou:aarch64;;
                *) exit 94;;
              esac
            else exit 94; fi
            """;
    static final String LIST = FIND + "exec \"$r\" server list";
    static final String WORKSPACES = FIND + "exec \"$r\" session list --json";
    static final String X86 = "665383a3b62adec42f10be8c0f3a2e96dbd4b54ec74fefa8b5959e73426fd325";
    static final String ARM = "b8df0e1208a32909423043d5ad4978449ed61fe3e744cd2b89385fbee0b20807";

    static String asset(String arch) {
        if (!arch.equals("x86_64") && !arch.equals("aarch64")) throw new IllegalArgumentException();
        return "robotou-" + arch + "-unknown-linux-musl.tar.gz";
    }

    static String install(String arch) {
        String file = asset(arch);
        String digest = arch.equals("x86_64") ? X86 : ARM;
        return """
                set -eu
                umask 077
                case "$HOME" in /*) ;; *) exit 95;; esac
                root="$HOME/.robotou"
                dir="$root/bin"
                [ ! -L "$root" ] && [ ! -L "$dir" ] || exit 95
                mkdir -p "$dir"
                cd "$dir"
                [ ! -e robotou ] && [ ! -L robotou ] || exit 95
                stage=$(mktemp -d .android-XXXXXXXX)
                trap 'rm -f "$stage/archive" "$stage/robotou"; rmdir "$stage"' EXIT
                cat > "$stage/archive"
                sum=$(sha256sum "$stage/archive")
                [ "${sum%% *}" = 'DIGEST' ] || exit 95
                tar -xOzf "$stage/archive" 'MEMBER/robotou' > "$stage/robotou"
                chmod 700 "$stage/robotou"
                "$stage/robotou" server status >/dev/null 2>&1 || [ "$?" = 3 ]
                ln -T "$stage/robotou" robotou
                echo robotou:installed
                """.replace("DIGEST", digest).replace("MEMBER", file.substring(0, file.length()-7));
    }

    static boolean valid(String name) {
        return name != null && name.matches("[A-Za-z0-9_][A-Za-z0-9_.:@+-]{0,511}");
    }

    private static Entry parseRow(String line) {
        String[] fields = line.split("\t", 5);
        if (fields.length != 5 || !valid(fields[3]) || !fields[0].matches("[0-9]{1,8}")
                || !fields[1].matches("[0-9]+")) return null;
        return new Entry(fields[3], Integer.parseInt(fields[0]), fields[4]);
    }

    // SFTP needs only a path hint. Discovery must never silently drop a bad row.
    static List<Entry> entries(String text) {
        List<Entry> result = new ArrayList<>();
        for (String line : text.split("\n")) {
            Entry entry=parseRow(line);
            if(entry!=null)result.add(entry);
        }
        return result;
    }

    static List<Entry> snapshot(String text) throws Failure {
        List<Entry> result=new ArrayList<>();
        if(text.isEmpty())return result;
        java.util.Set<String> names=new java.util.HashSet<>();
        String body=text.endsWith("\n")?text.substring(0,text.length()-1):text;
        for(String line:body.split("\n",-1)){
            Entry entry=parseRow(line);
            if(entry==null||!names.add(entry.name))throw new Failure("badList");
            result.add(entry);
        }
        return result;
    }

    private List<Entry> list() throws Exception {
        try { return snapshot(execute(LIST,null)); }
        catch(InterruptedException cancelled){throw cancelled;}
        catch(Failure failure){
            if("badList".equals(failure.state))throw failure;
            throw new Failure("listFailed");
        }
        catch(Exception unavailable){throw new Failure("listFailed");}
    }

    static String attach(String name, boolean existing) {
        if (!valid(name)) throw new IllegalArgumentException("session name");
        // v0.8.1 only uses --shell when creating a session. If it vanished
        // after the list request, an impossible path prevents a replacement.
        return FIND + "exec \"$r\" server attach '" + name + "'"
                + (existing ? " --shell /dev/null/robotou-resume-only" : "");
    }

    private final Session ssh;
    private final Dialogs dialogs;

    RobotouServer(Session ssh, Dialogs dialogs) { this.ssh = ssh; this.dialogs = dialogs; }

    String prepare(String id, String previous, boolean resume) throws Exception {
        if (!id.matches("[a-f0-9]{32}")) throw new Failure("missing");
        String probe = execute(PROBE, null);
        boolean live = probe.equals("robotou:active");
        if(!live && resume)throw new Failure("missing");
        if(!resume && (live || probe.equals("robotou:ready")))
            dialogs.workspaceQuery(()->execute(ssh,WORKSPACES,null,10));
        if (!live && !probe.equals("robotou:ready")) {
            if (!probe.equals("robotou:x86_64") && !probe.equals("robotou:aarch64"))
                throw new Failure("unsupported");
            if(!dialogs.confirmCreate("absent"))throw new Failure("cancelled");
            String arch = probe.substring("robotou:".length());
            try (InputStream archive = dialogs.approveInstall(arch, asset(arch))) {
                if (archive == null) throw new Failure("cancelled");
                dialogs.installing();
                if (!execute(install(arch), archive).equals("robotou:installed"))
                    throw new Failure("installFailed");
            } catch (Failure e) { throw e; }
            catch (Exception e) { throw new Failure("installFailed"); }
        }
        List<Entry> entries = live ? list() : new ArrayList<>();
        if(!resume && entries.isEmpty() && (live || probe.equals("robotou:ready"))
                && !dialogs.confirmCreate(live?"empty":"idle"))throw new Failure("cancelled");
        if (!resume && !entries.isEmpty()) SessionLabels.load(ssh, entries);
        String fresh = "robotou-phone-" + id;
        if(!resume && entries.stream().anyMatch(e->e.name.equals(fresh)))throw new Failure("badList");
        String name = resume ? previous : entries.isEmpty() ? fresh : dialogs.choose(entries, fresh);
        if (name == null) throw new Failure("cancelled");
        boolean existing = resume || !name.equals(fresh);
        Entry selected = entries.stream().filter(e -> e.name.equals(name)).findFirst().orElse(null);
        if (existing && selected == null) throw new Failure("missing");
        // A picker can stay open for two minutes. Re-check before attaching.
        // The resume-only shell below guards the remaining list/attach race.
        if (existing && !resume && list().stream().noneMatch(e->e.name.equals(name)))
            throw new Failure("missing");
        // Resume skips the picker. Refresh its saved name even if a live watcher is unavailable.
        if (resume) SessionLabels.load(ssh, java.util.Collections.singletonList(selected));
        if(live)dialogs.listed(entries);
        dialogs.selected(name, selected == null ? null : selected.alias);
        return attach(name, existing);
    }

    private String execute(String command, InputStream payload) throws Exception {
        return execute(ssh, command, payload, payload == null ? 20 : 240);
    }

    static String execute(Session ssh, String command, InputStream payload, int timeout) throws Exception {
        ChannelExec channel = (ChannelExec) ssh.openChannel("exec");
        ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor();
        try {
            timer.schedule(channel::disconnect, timeout, TimeUnit.SECONDS);
            channel.setCommand(command);
            if (payload != null) channel.setInputStream(payload, true);
            InputStream from = channel.getInputStream();
            channel.connect(15000);
            ByteArrayOutputStream response = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int n;
            while ((n = from.read(buffer)) >= 0) {
                if (response.size() + n > 256 * 1024) throw new Failure("probeFailed");
                response.write(buffer, 0, n);
            }
            for (int i=0; i<100 && !channel.isClosed() && channel.getExitStatus()<0; ++i)
                Thread.sleep(15);
            int status = channel.getExitStatus();
            if (status == 94) throw new Failure("unsupported");
            if (status != 0) throw new Failure(payload == null ? "probeFailed" : "installFailed");
            String responseText = new String(response.toByteArray(), StandardCharsets.UTF_8);
            return command.equals(LIST) ? responseText : responseText.trim();
        } finally {
            timer.shutdownNow();
            channel.disconnect();
        }
    }
}
