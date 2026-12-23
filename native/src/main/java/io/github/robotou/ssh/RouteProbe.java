package io.github.robotou.ssh;

import java.io.*;
import java.net.*;
import java.util.*;
import java.util.function.BooleanSupplier;

/** A cancellable comparison for the already authenticated SSH host and port only. */
final class RouteProbe implements AutoCloseable {
    private volatile boolean closed;
    private volatile Socket active;
    private final BooleanSupplier sameNetwork;

    RouteProbe(BooleanSupplier sameNetwork){this.sameNetwork=sameNetwork;}

    RouteDecision.Win compare(String host,int port,InetAddress peer,List<InetAddress> inventory,int round){
        try{
            if(closed||!sameNetwork.getAsBoolean())return null;
            List<InetAddress> dns=Arrays.asList(InetAddress.getAllByName(host));
            List<InetAddress> candidates=RouteDecision.candidates(peer,dns,inventory,round);
            if(candidates.isEmpty())return null;
            long current=elapsed(peer,port);
            if(current<0)return null;
            RouteDecision.Win best=null;
            for(InetAddress ip:candidates){
                long ms=elapsed(ip,port);
                if(ms>=0&&(best==null||ms<best.candidateMs()))best=new RouteDecision.Win(ip,current,ms);
            }
            return best;
        }catch(IOException|SecurityException unavailable){return null;}
    }
    private long elapsed(InetAddress ip,int port){
        try(Socket socket=new Socket()){
            active=socket;
            if(closed||!sameNetwork.getAsBoolean())return -1;
            long start=SshRoute.now();
            socket.connect(new InetSocketAddress(ip,port),900);
            return Math.max(1,SshRoute.now()-start);
        }catch(IOException unavailable){return -1;}
        finally{active=null;}
    }
    @Override public void close(){
        closed=true;
        Socket s=active;
        if(s!=null)try{s.close();}catch(IOException ignored){}
    }
}
