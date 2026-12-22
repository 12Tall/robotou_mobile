package io.github.robotou.ssh;

import com.jcraft.jsch.Session;
import java.net.URI;
import java.nio.charset.StandardCharsets;

/** Snapshot taken on the UI thread. Resolve it afresh on the SFTP worker. */
record Workspace(String mode,String id,String remote,String hint) {
    static Workspace of(NativeActivity.Tab tab){
        return new Workspace(tab.mode,tab.id,tab.remote,tab.signals.directory);
    }
    static String directory(String path){
        if(path==null||!path.startsWith("/")||path.length()>4096||RemoteFiles.unsafe(path))return null;
        if(path.equals("/"))return path;
        if(path.endsWith("/"))path=path.substring(0,path.length()-1);
        for(String part:path.substring(1).split("/",-1))if(!RemoteFiles.valid(part))return null;
        return path;
    }
    // OSC 7 is only a path hint for the same SFTP transport, never a URL to open.
    static String osc(String bytes){
        try{
            URI uri=URI.create(new String(bytes.getBytes(StandardCharsets.ISO_8859_1),StandardCharsets.UTF_8));
            if(!"file".equalsIgnoreCase(uri.getScheme())||uri.getRawQuery()!=null||uri.getRawFragment()!=null
                    ||uri.getRawUserInfo()!=null||uri.getPort()!=-1)return null;
            return directory(uri.getPath());
        }catch(IllegalArgumentException invalid){return null;}
    }
    String current(Session session)throws InterruptedException{
        try{
            if("robotou".equals(mode)&&RobotouServer.valid(remote)){
                String rows=RobotouServer.execute(session,RobotouServer.LIST,null,5);
                for(RobotouServer.Entry entry:RobotouServer.entries(rows)){
                    if(!remote.equals(entry.name))continue;
                    String path=directory(entry.directory);
                    if(path!=null)return path;
                }
            }else if("tmux".equals(mode)&&id.matches("[a-f0-9]{32}")){
                String cmd="tmux display-message -p -t '=robotou-"+id+":' '#{pane_current_path}'";
                String path=directory(RobotouServer.execute(session,cmd,null,5));
                if(path!=null)return path;
            }
        }catch(InterruptedException cancelled){throw cancelled;}
        catch(Exception unavailable){/* Optional control channel. SFTP may still work. */}
        return directory(hint);
    }
}
