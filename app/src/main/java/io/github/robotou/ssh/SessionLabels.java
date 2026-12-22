package io.github.robotou.ssh;

import com.jcraft.jsch.ChannelExec;
import com.jcraft.jsch.Session;
import java.io.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.function.Consumer;
import static java.nio.charset.StandardCharsets.*;

/** Shared display names for kept terminals. Never change the PTY's attach name. */
final class SessionLabels {
    // The name and label travel via stdin, never interpolated into a command.
    // Old hosts lack server labels. Their private fallback records use a hash as the file name.
    private static final String HOST=RobotouServer.FIND+"""
        IFS= read -r remote || exit 1
        case "$remote" in ''|[-.]*|*[!a-zA-Z0-9_.:@+-]*) exit 1;; esac
        """;
    private static final String ROOT="""
        set -eu
        umask 077
        case "$HOME" in /*) ;; *) exit 1;; esac
        root="$HOME/.robotou"
        dir="$root/session-labels-v1"
        [ ! -L "$root" ] && [ ! -L "$dir" ] || exit 1
        valid() {
          [ "${#1}" -eq 64 ] || exit 1
          case "$1" in *[!0-9a-f]*) exit 1;; esac
        }
        """;
    static final String WRITE=HOST+"""
        IFS= read -r label || exit 1
        if "$r" server labels </dev/null >/dev/null 2>&1; then
          printf '%s\\n' "$label" | "$r" server label "$remote" || exit 1
          echo saved
          exit 0
        fi
        """+ROOT+"""
        IFS= read -r key
        valid "$key"
        IFS= read -r value
        mkdir -p "$dir"
        file="$dir/$key"
        [ ! -L "$file" ] && [ ! -d "$file" ] || exit 1
        tmp=$(mktemp "$dir/.label-XXXXXXXX")
        trap 'rm -f "$tmp"' EXIT
        printf '%s\\n' "$value" > "$tmp"
        mv -f "$tmp" "$file"
        echo saved
        """;
    private static final String READ_ONE=ROOT+"""
        read_label() {
          valid "$1"
          file="$dir/$1"
          value=
          if [ -f "$file" ] && [ ! -L "$file" ]; then
            value=$(head -c 300 "$file")
          fi
        }
        """;
    static final String READ=RobotouServer.FIND+"""
        if "$r" server labels </dev/null 2>/dev/null; then exit 0; fi
        """+READ_ONE+"""
        while IFS= read -r key; do
          read_label "$key"
          if [ -n "$value" ]; then printf '%s %s\\n' "$key" "$value"; fi
        done
        echo done
        """;
    // The heartbeat also ends a remote watcher if its SSH channel disappears.
    static final String WATCH=HOST+"""
        if "$r" server labels </dev/null >/dev/null 2>&1; then
          exec "$r" server watch-label "$remote"
        fi
        """+READ_ONE+"""
        IFS= read -r key
        last=
        tick=0
        while :; do
          read_label "$key"
          if [ "$value" != "$last" ] || [ "$tick" -eq 0 ]; then
            printf 'label %s\\n' "$value" || exit
            last=$value
          fi
          tick=$(( (tick+1) % 6 ))
          sleep 2
        done
        """;

    static String key(String name) {
        if(!RobotouServer.valid(name))throw new IllegalArgumentException();
        try{
            byte[] hash=MessageDigest.getInstance("SHA-256").digest(name.getBytes(UTF_8));
            StringBuilder text=new StringBuilder();
            for(byte b:hash)text.append(String.format(Locale.ROOT,"%02x",b&255));
            return text.toString();
        }catch(java.security.NoSuchAlgorithmException impossible){throw new AssertionError(impossible);}
    }
    static boolean valid(String name){
        return name.length()<=64 && name.codePoints().noneMatch(c->Character.isISOControl(c)
                || Character.getType(c)==Character.FORMAT || c==0x2028 || c==0x2029 || c==0xfffd);
    }
    static String decode(String wire){
        if(!wire.startsWith("v1:") || wire.length()>259)return null;
        try{
            String name=new String(Base64.getDecoder().decode(wire.substring(3)),UTF_8);
            return valid(name)?name:null;
        }catch(IllegalArgumentException bad){return null;}
    }
    static ByteArrayInputStream input(String text){return new ByteArrayInputStream(text.getBytes(UTF_8));}
    static String payload(String remote,String name){
        if(!valid(name))throw new IllegalArgumentException();
        return remote+"\n"+name+"\n"+key(remote)+"\nv1:"+Base64.getEncoder().encodeToString(name.getBytes(UTF_8))+"\n";
    }
    static void write(Session ssh,String remote,String name) throws Exception {
        if(!"saved".equals(RobotouServer.execute(ssh,WRITE,input(payload(remote,name)),8)))
            throw new IOException("label not saved");
    }
    static void load(Session ssh,List<RobotouServer.Entry> entries){
        Map<String,RobotouServer.Entry> keys=new HashMap<>();
        for(RobotouServer.Entry entry:entries){
            if(keys.size()>=512)break;
            keys.put(key(entry.name),entry);
        }
        try{
            String lines=RobotouServer.execute(ssh,READ,input(String.join("\n",keys.keySet())+"\n"),5);
            if(lines.equals("robotou:labels-v1")||lines.startsWith("robotou:labels-v1\n")){
                Map<String,String> names=new HashMap<>();
                for(String line:lines.split("\n")){
                    int tab=line.indexOf('\t');
                    if(tab>0&&valid(line.substring(tab+1)))names.put(line.substring(0,tab),line.substring(tab+1));
                }
                // The server lists only named terminals. An omitted name in a successful
                // snapshot means reset. On a failed read the caller keeps its local cache.
                for(RobotouServer.Entry entry:entries)entry.alias=names.getOrDefault(entry.name,"");
                return;
            }
            for(String line:lines.split("\n")){
                if(line.length()<68||line.charAt(64)!=' ')continue;
                RobotouServer.Entry entry=keys.get(line.substring(0,64));
                if(entry!=null)entry.alias=decode(line.substring(65));
            }
        }catch(Exception unavailable){/* A host without metadata still supports attach. */}
    }

    private volatile ChannelExec channel;
    private volatile boolean stopped;
    void stop(){
        stopped=true;
        ChannelExec current=channel;
        if(current!=null)new Thread(current::disconnect,"stop-label-watch").start();
    }
    void watch(Session ssh,String remote,Consumer<String> changed,Runnable ended){
        new Thread(()->{
            try{
                ChannelExec c=(ChannelExec)ssh.openChannel("exec");
                channel=c;
                if(stopped)return;
                c.setCommand(WATCH);
                c.setInputStream(input(remote+"\n"+key(remote)+"\n"),true);
                InputStream in=c.getInputStream();
                c.connect(8000);
                ByteArrayOutputStream line=new ByteArrayOutputStream();
                String last=null;
                while(!stopped){
                    int b=in.read();
                    if(b<0 || line.size()>280)break;
                    if(b!='\n'){line.write(b);continue;}
                    String message=line.toString("UTF-8");
                    line.reset();
                    String value;
                    if(message.startsWith("display\t"))value=message.substring(8);
                    else if(message.startsWith("label "))value=decode(message.substring(6));
                    else continue;
                    if(value!=null&&!valid(value))continue;
                    if(value!=null&&!value.equals(last)){last=value;changed.accept(value);}
                }
            }catch(Exception unavailable){/* Keep terminal I/O independent. */}
            finally{
                if(channel!=null)channel.disconnect();
                if(!stopped)ended.run();
            }
        },"session-label-watch").start();
    }
}
