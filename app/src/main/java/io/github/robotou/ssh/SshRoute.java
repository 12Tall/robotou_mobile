package io.github.robotou.ssh;

import com.jcraft.jsch.SocketFactory;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;

/** One dial per SSH transport. Only TCP setup can fall back, never SSH authentication. */
final class SshRoute implements SocketFactory, AutoCloseable {
    interface Link {
        long handle();
        String label();
        InetAddress[] resolve(String host) throws IOException;
        void bind(Socket socket) throws IOException;
    }

    record Stats(long millis,int failures,int active) {
        long score(){
            return (millis==0?50:Math.min(millis,3000))
                    +100L*Math.min(100,active)+4000L*Math.min(5,failures);
        }
    }

    // History is per destination and network. Load counts all live transports on the network.
    static final class History {
        private record Key(String endpoint,long handle){}
        private record Sample(long time,long millis,int failures){}
        private final Map<Key,Sample> recent=new HashMap<>();
        private final Map<Long,Integer> loads=new HashMap<>();

        synchronized Stats stats(String endpoint,long handle,long now){
            recent.values().removeIf(s->now-s.time>=600_000);
            Sample s=recent.get(new Key(endpoint,handle));
            return new Stats(s==null?0:s.millis,s==null?0:s.failures,loads.getOrDefault(handle,0));
        }
        synchronized void record(String endpoint,long handle,long now,long ms){
            Stats s=stats(endpoint,handle,now);
            long average=ms<0?s.millis:s.millis==0?ms:(3*s.millis+ms)/4;
            recent.put(new Key(endpoint,handle),new Sample(now,average,ms<0?s.failures+1:0));
            if(ms>=0)loads.put(handle,s.active+1);
        }
        synchronized void release(long handle){
            loads.computeIfPresent(handle,(k,v)->v<=1?null:v-1);
        }
    }

    static final History history=new History();
    private static final ExecutorService dns=new ThreadPoolExecutor(0,8,30,TimeUnit.SECONDS,
            new SynchronousQueue<>(),r->{Thread t=new Thread(r,"ssh-dns");t.setDaemon(true);return t;});
    private static final Link SYSTEM=new Link(){
        public long handle(){return 0;}
        public String label(){return "";}
        public InetAddress[] resolve(String host)throws IOException{return InetAddress.getAllByName(host);}
        public void bind(Socket socket){} // Respect the system default, including any VPN.
    };
    private final Supplier<List<Link>> candidates;
    private final Supplier<InetAddress> preferred;
    // The address hint is transport-only. JSch still checks the configured host and port.
    final String dialHost;
    private volatile InetAddress peer;
    private volatile boolean closed;
    private volatile Link chosen;
    private volatile Socket dialing;
    private volatile Future<?> resolving;
    private volatile boolean unavailable;

    SshRoute(Supplier<List<Link>> candidates){this(candidates,null);}
    private SshRoute(Supplier<List<Link>> candidates,Supplier<InetAddress> preferred){
        this(candidates,preferred,null);
    }
    private SshRoute(Supplier<List<Link>> candidates,Supplier<InetAddress> preferred,String dialHost){
        this.candidates=candidates;
        this.preferred=preferred;
        this.dialHost=dialHost;
    }
    SshRoute dial(String hint){
        if(hint==null||hint.isEmpty())return this;
        SshConnection.endpoint(hint,22);
        return new SshRoute(candidates,preferred,hint);
    }
    static SshRoute system(Supplier<InetAddress> preferred){
        return new SshRoute(()->Collections.singletonList(SYSTEM),preferred);
    }
    boolean system(){return chosen==SYSTEM;}
    InetAddress peer(){return peer;}

    // A preference only reorders a fresh DNS answer. JSch keeps the configured SSH identity.
    static boolean prioritize(InetAddress[] resolved,InetAddress winner){
        if(winner==null)return false;
        for(int i=0;i<resolved.length;i++)if(winner.equals(resolved[i])){
            System.arraycopy(resolved,0,resolved,1,i);
            resolved[0]=winner;
            return true;
        }
        return false;
    }
    String label(){return chosen==null?"":chosen.label();}
    boolean unavailable(){return unavailable;}
    SshRoute sameNetwork(){
        return (system()?system(()->peer):new SshRoute(()->Collections.singletonList(chosen))).dial(dialHost);
    }
    static long now(){return System.nanoTime()/1_000_000;}

    private InetAddress[] addresses(Link link,String host,long timeout)throws IOException{
        Future<InetAddress[]> future;
        try{future=dns.submit(()->link.resolve(host));}
        catch(RejectedExecutionException busy){throw new IOException(busy);}
        resolving=future;
        try{
            if(closed)throw new InterruptedIOException();
            return future.get(timeout,TimeUnit.MILLISECONDS);
        }catch(InterruptedException e){
            Thread.currentThread().interrupt();
            throw new InterruptedIOException();
        }catch(ExecutionException|CancellationException|TimeoutException e){
            throw new IOException(e);
        }finally{
            future.cancel(true);
            resolving=null;
        }
    }

    @Override public Socket createSocket(String host,int port)throws IOException{
        String endpoint=SshConnection.endpoint(host,port);
        long start=now(),deadline=start+20_000;
        List<Link> links=new ArrayList<>(candidates.get());
        links.sort(Comparator.comparingLong(link->history.stats(endpoint,link.handle(),start).score()));
        for(int i=0;i<links.size()&&!closed&&now()<deadline;i++){
            Link link=links.get(i);
            long begin=now(),until=begin+(deadline-begin)/(links.size()-i);
            try{
                InetAddress[] ips=addresses(link,dialHost==null?host:dialHost,Math.min(3000,until-begin));
                boolean reordered=preferred!=null&&prioritize(ips,preferred.get());
                for(int j=0;j<ips.length&&!closed&&now()<until;j++){
                    Socket socket=new Socket();
                    dialing=socket;
                    try{
                        if(closed)throw new InterruptedIOException();
                        link.bind(socket);
                        int timeout=(int)Math.max(1,(until-now())/(ips.length-j));
                        if(reordered&&j==0&&ips.length>1)timeout=Math.min(timeout,3000);
                        socket.connect(new InetSocketAddress(ips[j],port),timeout);
                        synchronized(this){
                            if(closed)throw new InterruptedIOException();
                            history.record(endpoint,link.handle(),now(),Math.max(1,now()-begin));
                            peer=socket.getInetAddress();
                            chosen=link;
                            return socket;
                        }
                    }catch(IOException|SecurityException failed){
                        socket.close();
                    }finally{dialing=null;}
                }
            }catch(IOException|SecurityException failed){/* Try only the remaining selected links. */}
            if(!closed)history.record(endpoint,link.handle(),now(),-1);
        }
        unavailable=preferred==null;
        throw new ConnectException("No selected route available");
    }
    @Override public InputStream getInputStream(Socket s)throws IOException{return s.getInputStream();}
    @Override public OutputStream getOutputStream(Socket s)throws IOException{return s.getOutputStream();}
    @Override public synchronized void close(){
        if(closed)return;
        closed=true;
        if(chosen!=null)history.release(chosen.handle());
        Future<?> future=resolving;
        if(future!=null)future.cancel(true);
        Socket socket=dialing;
        if(socket!=null)try{socket.close();}catch(IOException ignored){}
    }
}
