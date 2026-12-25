package io.github.robotou.ssh;

import android.app.AlertDialog;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.widget.*;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.util.*;
import java.util.function.Consumer;
import static android.view.ViewGroup.LayoutParams.*;

/** One foreground DNS-SD browse. Advertisements are address suggestions only. */
final class LanDiscovery implements NsdManager.DiscoveryListener {
    static final String TYPE="_ssh._tcp.";
    record Host(String name,String ip,int port){
        String endpoint(){return (ip.contains(":")?"["+ip+"]":ip)+":"+port;}
        @Override public String toString(){return name+"\n"+endpoint();}
    }

    static Host candidate(String name,InetAddress address,int port){
        if(name==null || address==null || address.isLoopbackAddress() || address.isAnyLocalAddress()
                || address.isMulticastAddress() || (address instanceof Inet6Address v6
                && v6.isLinkLocalAddress() && v6.getScopeId()==0))return null;
        String ip=address.getHostAddress();
        if(ip==null || "255.255.255.255".equals(ip))return null;
        try{SshConnection.endpoint(ip,port);}catch(IllegalArgumentException invalid){return null;}
        String label=name.replaceAll("[\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}]"," ").trim();
        if(label.isEmpty()||label.length()>128)return null;
        return new Host(label,ip,port);
    }

    // Keep each service separately so that losing one alias cannot hide a live endpoint.
    static List<Host> distinct(Collection<Host> results,int port){
        Map<String,Host> unique=new LinkedHashMap<>();
        for(Host h:results)if(port==0||h.port==port)unique.putIfAbsent(h.endpoint(),h);
        return new ArrayList<>(unique.values());
    }

    private final NativeActivity activity;
    private final NsdManager manager;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final int port;
    private final Consumer<Host> pick;
    private final Map<String,NsdServiceInfo> seen=new HashMap<>();
    private final Map<String,Host> results=new LinkedHashMap<>();
    private final ArrayDeque<NsdServiceInfo> pending=new ArrayDeque<>();
    private NsdManager.ResolveListener resolving;
    private final ArrayAdapter<Host> entries;
    private final TextView note;
    final AlertDialog dialog;
    private boolean stopped,registered;
    private final Runnable timeout=()->finish(false);

    LanDiscovery(NativeActivity activity,int port,Consumer<Host> pick,Runnable manual,Runnable refresh){
        this.activity=activity;
        this.port=port;
        this.pick=pick;
        manager=activity.getSystemService(NsdManager.class);
        LinearLayout body=activity.box(false);
        body.setPadding(activity.dp(12),0,activity.dp(12),0);
        note=activity.text("",14,NativeActivity.palette.mute);
        body.addView(note);
        ListView list=new ListView(activity);
        entries=new ArrayAdapter<>(activity,android.R.layout.simple_list_item_1);
        list.setAdapter(entries);
        body.addView(list,new LinearLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT));
        dialog=new HandedDialog(activity).setTitle(R.string.discover_hosts).setView(body)
                .setNegativeButton(android.R.string.cancel,null)
                .setNeutralButton(R.string.lan_manual,(d,w)->manual.run())
                .setPositiveButton(R.string.refresh,(d,w)->refresh.run()).create();
        dialog.setOnDismissListener(d->{stop();if(activity.discovery==this)activity.discovery=null;});
        list.setOnItemClickListener((parent,v,i,id)->{
            Host host=entries.getItem(i);
            if(host==null || !dialog.isShowing())return;
            close();
            this.pick.accept(host);
        });
    }

    void show(){
        dialog.show();
        render(R.string.lan_searching);
        if(manager==null){finish(true);return;}
        try{
            manager.discoverServices(TYPE,NsdManager.PROTOCOL_DNS_SD,this);
            registered=true;
            main.postDelayed(timeout,15000);
        }catch(RuntimeException unavailable){finish(true);}
    }

    private void render(int status){
        String text=activity.getString(status);
        if(port!=0)text+=" · "+activity.getString(R.string.lan_port,port);
        note.setText(text);
        entries.setNotifyOnChange(false);
        entries.clear();
        entries.addAll(distinct(results.values(),port));
        entries.notifyDataSetChanged();
    }

    void close(){stop();dialog.dismiss();}
    private void stop(){
        if(stopped)return;
        stopped=true;
        main.removeCallbacks(timeout);
        if(registered)try{manager.stopServiceDiscovery(this);}catch(RuntimeException ignored){}
        if(Build.VERSION.SDK_INT>=34 && resolving!=null)
            try{manager.stopServiceResolution(resolving);}catch(RuntimeException ignored){}
        resolving=null;pending.clear();seen.clear();
    }
    private void finish(boolean error){
        if(stopped)return;
        stop();
        render(error?R.string.lan_failed:entries.isEmpty()?R.string.lan_empty:R.string.lan_done);
    }
    @Override public void onDiscoveryStarted(String type){}
    @Override public void onStartDiscoveryFailed(String type,int code){main.post(()->finish(true));}
    @Override public void onStopDiscoveryFailed(String type,int code){main.post(()->finish(true));}
    @Override public void onDiscoveryStopped(String type){main.post(()->finish(false));}
    private static String key(NsdServiceInfo service){
        return (Build.VERSION.SDK_INT>=33?service.getNetwork()+"|":"")+service.getServiceName();
    }
    @Override public void onServiceFound(NsdServiceInfo service){
        main.post(()->{
            if(stopped || seen.size()>=64 || service.getServiceName()==null)return;
            if(seen.putIfAbsent(key(service),service)!=null)return;
            pending.add(service);
            resolveNext();
        });
    }
    @Override public void onServiceLost(NsdServiceInfo service){
        main.post(()->{
            if(stopped)return;
            String key=key(service);
            pending.remove(seen.remove(key));
            if(results.remove(key)!=null)render(R.string.lan_searching);
        });
    }

    // Before Android 14 the resolver permits just one request at a time.
    @SuppressWarnings("deprecation")
    private void resolveNext(){
        if(stopped || resolving!=null || pending.isEmpty())return;
        NsdServiceInfo request=pending.remove();
        resolving=new NsdManager.ResolveListener(){
            @Override public void onResolveFailed(NsdServiceInfo info,int error){complete(null);}
            @Override public void onServiceResolved(NsdServiceInfo info){complete(info);}
            private void complete(NsdServiceInfo info){
                main.post(()->{
                    if(stopped||resolving!=this)return;
                    resolving=null;
                    String key=key(request);
                    if(info!=null && seen.get(key)==request){
                        Host host=null;
                        List<InetAddress> addresses=Build.VERSION.SDK_INT>=34
                                ?info.getHostAddresses():Collections.singletonList(info.getHost());
                        for(InetAddress address:addresses){
                            Host usable=candidate(request.getServiceName(),address,info.getPort());
                            if(usable==null)continue;
                            host=usable;
                            if(!(address instanceof Inet6Address))break;
                        }
                        if(host!=null){
                            results.put(key,host);
                            render(R.string.lan_searching);
                        }
                    }
                    resolveNext();
                });
            }
        };
        try{manager.resolveService(request,resolving);}
        catch(RuntimeException unavailable){finish(true);}
    }
}
