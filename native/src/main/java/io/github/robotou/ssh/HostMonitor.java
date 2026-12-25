package io.github.robotou.ssh;

import android.content.SharedPreferences;
import android.net.Network;
import android.os.SystemClock;
import java.net.InetAddress;
import java.util.*;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.*;
import com.jcraft.jsch.Session;
import static io.github.robotou.ssh.NativeActivity.Tab;

/** UI-thread owner. A source belongs to one verified transport, even across reconnects. */
final class HostMonitor {
    private final NativeActivity a;
    private final SharedPreferences store;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final Runnable timer=this::refresh;
    private TextView strip;
    private HostInfo details;
    private Tab tab;
    private SshConnection ssh;
    private MetricSource source;
    private HostMetrics snapshot;
    private boolean foreground,busy,failed,lastVisible;
    private RouteProbe probe;
    private List<AddressInventory.Entry> rows=Collections.emptyList();

    // Kept across tab switches, reset on SSH login, policy change or network change.
    static final class Comparison {
        final Network network;
        final RouteDecision decision=new RouteDecision();
        long next;
        int round;
        Comparison(Network network){this.network=network;}
    }
    private boolean visible(){return pinned()||details!=null;}
    private boolean compare(Tab t,SshConnection connection){
        return connection!=null&&connection.route!=null&&connection.route.system()&&a.routes.automatic(t.host);
    }
    void policyChanged(){stop();sync();}
    void networkChanged(){
        if(tab!=null&&tab.comparison!=null&&!tab.comparison.network.equals(a.routes.currentNetwork())){
            tab.comparison=null;
            a.routes.reset(tab.host.optString("id"));
            policyChanged();
        }
    }

    HostMonitor(NativeActivity a,SharedPreferences store){this.a=a;this.store=store;}
    void attach(TextView view){strip=view;}
    void foreground(boolean visible){foreground=visible;sync();}
    void details(HostInfo info){details=info;sync();}
    void dismiss(HostInfo info){if(details==info)details(null);}
    private int interval(){return Math.max(1,Math.min(60,store.getInt("metricSeconds",2)));}
    private boolean pinned(){return store.getBoolean("metricStrip",false);}
    void settings(){
        int[] seconds={1,2,5,10,15,30,60};
        String[] labels=new String[seconds.length];
        int selected=0;
        for(int i=0;i<seconds.length;i++){
            labels[i]=seconds[i]+" s";
            if(seconds[i]==interval())selected=i;
        }
        LinearLayout body=a.box(false);
        body.setPadding(a.dp(18),a.dp(8),a.dp(18),a.dp(8));
        CheckBox pin=new CheckBox(a);
        pin.setText(R.string.show_metrics);pin.setChecked(pinned());body.addView(pin);
        body.addView(a.text(a.getString(R.string.monitor_help),14,NativeActivity.palette.mute));
        Spinner period=a.choices(labels,selected);
        body.addView(period);
        new HandedDialog(a).setTitle(R.string.host_monitor).setView(body)
                .setNegativeButton(android.R.string.cancel,null)
                .setPositiveButton(R.string.save,(d,w)->{
                    store.edit().putBoolean("metricStrip",pin.isChecked())
                            .putInt("metricSeconds",seconds[period.getSelectedItemPosition()]).apply();
                    sync();
                    if(source!=null&&!busy)refresh();
                }).show();
    }
    void detach(){
        strip=null;
        if(details!=null)details.close();
        details=null;
        stop();
    }
    private void stop(){
        handler.removeCallbacks(timer);
        if(probe!=null){probe.close();probe=null;}
        rows=Collections.emptyList();
        MetricSource old=source;
        source=null;tab=null;ssh=null;snapshot=null;busy=false;failed=false;
        if(old!=null)new Thread(old::close,"metrics-close").start();
    }
    void sync(){
        Tab current=a.current;
        SshConnection connection=current==null?null:a.connection(current.id);
        if(details!=null&&!details.matches(current,connection)){
            details.close();
            details=null;
        }
        boolean online=foreground&&current!=null&&a.matches(current,connection);
        if(strip!=null)strip.setVisibility(online&&pinned()?View.VISIBLE:View.GONE);
        if(!online||!visible()&&!compare(current,connection)){
            stop();
            if(details!=null)details.unavailable();
            return;
        }
        if(tab!=current||connection!=ssh){
            stop();
            tab=current;ssh=connection;
            lastVisible=visible();
            refresh();
        }else{
            boolean show=visible();
            boolean changed=lastVisible!=show;
            lastVisible=show;
            if(changed&&show&&!busy)refresh();
            else render();
        }
    }
    private void render(){
        if(strip!=null)strip.setText(snapshot==null?a.getString(failed?R.string.system_info_unavailable:R.string.loading):snapshot.summary());
        if(details!=null){
            details.render(snapshot,busy,failed);
            details.network(rows,tab.comparison==null?null:tab.comparison.decision.best(SystemClock.elapsedRealtime()));
        }
    }
    void refresh(){
        if(tab==null||busy||!foreground)return;
        if(!a.matches(tab,ssh)||!visible()&&!compare(tab,ssh)){sync();return;}
        handler.removeCallbacks(timer);
        Session session=ssh.onlineSession();
        if(session==null){stop();return;}
        if(source==null)source=new MetricSource(session,NativeActivity.ROBOTOU.equals(tab.mode));
        MetricSource active=source;
        String directory=Workspace.directory(tab.signals.directory);
        boolean counters=visible();
        busy=true;
        render();
        new Thread(()->{
            HostMetrics result=null;
            boolean error=false;
            try{result=active.sample(directory,counters);}catch(Exception ignored){error=true;active.close();}
            HostMetrics reading=result;
            boolean unavailable=error;
            handler.post(()->{
                if(source!=active)return;
                if(!a.matches(tab,ssh)||!visible()&&!compare(tab,ssh)){sync();return;}
                busy=false;
                snapshot=reading;
                failed=unavailable;
                if(failed)source=null;
                rows=failed?Collections.emptyList():active.inventory.entries();
                if(compare(tab,ssh))compareRoutes();
                if(!counters&&visible()&&!failed){refresh();return;}
                render();
                int seconds=visible()?interval():60;
                handler.postDelayed(timer,1000L*(failed?Math.max(15,seconds):seconds));
            });
        },"host-metrics").start();
    }

    private boolean contains(InetAddress ip){
        for(AddressInventory.Entry entry:rows)if(ip.equals(entry.address()))return true;
        return false;
    }
    private void compareRoutes(){
        Network network=a.routes.currentNetwork();
        if(network==null)return;
        if(tab.comparison==null||!network.equals(tab.comparison.network))tab.comparison=new Comparison(network);
        Comparison state=tab.comparison;
        long now=SystemClock.elapsedRealtime();
        String profile=tab.host.optString("id");
        RouteDecision.Win win=state.decision.best(now);
        if(win!=null&&!contains(win.address())){
            state.decision.record(null,now);
            a.routes.reset(profile);
        }
        if(probe!=null||now<state.next)return;
        state.next=now+300_000;
        List<InetAddress> addresses=new ArrayList<>();
        InetAddress peer=ssh.route.peer();
        for(AddressInventory.Entry entry:rows)if(!entry.address().equals(peer))addresses.add(entry.address());
        if(addresses.isEmpty()){state.decision.record(null,now);return;}
        String host=ssh.route.dialHost==null?tab.host.optString("host"):ssh.route.dialHost;
        int port=tab.host.optInt("port"),round=state.round++;
        RouteProbe active=new RouteProbe(()->network.equals(a.routes.currentNetwork()));
        probe=active;
        new Thread(()->{
            RouteDecision.Win result=active.compare(host,port,peer,addresses,round);
            handler.post(()->{
                if(probe!=active)return;
                probe=null;
                if(!foreground||!a.matches(tab,ssh)||!compare(tab,ssh)||tab.comparison!=state
                        ||!network.equals(a.routes.currentNetwork()))return;
                RouteDecision.Win valid=result!=null&&contains(result.address())?result:null;
                boolean notify=state.decision.record(valid,SystemClock.elapsedRealtime());
                a.routes.prefer(tab.host,network,state.decision);
                if(notify)a.toast(tab.label()+" · "+HostInfo.suggestion(a,valid));
                render();
            });
        },"ssh-route-compare").start();
    }
}
