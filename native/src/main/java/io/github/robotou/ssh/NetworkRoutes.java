package io.github.robotou.ssh;

import android.content.SharedPreferences;
import android.net.*;
import android.widget.*;
import android.view.View;
import android.os.SystemClock;
import org.json.JSONObject;
import java.util.concurrent.ConcurrentHashMap;
import java.io.IOException;
import java.net.*;
import java.util.*;
import static android.net.NetworkCapabilities.*;
import static io.github.robotou.ssh.NativeActivity.palette;

/** Persist transport types, never transient Android network handles or SSIDs. */
final class NetworkRoutes {
    private static final int[] TYPES={TRANSPORT_WIFI,TRANSPORT_ETHERNET,TRANSPORT_CELLULAR,TRANSPORT_VPN};
    private static final String GLOBAL="sshNetworks";
    private static final int AUTO=-1,INHERIT=-2,SYSTEM=0,MANUAL=1;
    private record Preference(String target,Network network,RouteDecision decision){}
    private final Map<String,Preference> preferences=new ConcurrentHashMap<>();
    private final NativeActivity a;
    private final SharedPreferences store;
    private final ConnectivityManager manager;

    NetworkRoutes(NativeActivity a,SharedPreferences store){
        this.a=a;
        this.store=store;
        manager=a.getSystemService(ConnectivityManager.class);
    }
    private static String key(String profile){return profile==null?GLOBAL:GLOBAL+"."+profile;}
    void reset(String profile){
        if(profile==null)preferences.clear();else preferences.remove(profile);
    }
    void forget(String profile){reset(profile);store.edit().remove(key(profile)).apply();}
    private int policy(String profile){return store.getInt(key(profile),store.getInt(GLOBAL,AUTO));}
    boolean automatic(JSONObject host){
        String value=NativeActivity.dialHost(host);
        return policy(host.optString("id"))==AUTO&&value.indexOf(':')<0&&!value.matches("[0-9.]+")
                &&direct();
    }
    private boolean direct(){
        return manager.getDefaultProxy()==null&&System.getProperty("socksProxyHost","").isEmpty();
    }
    Network currentNetwork(){return manager.getActiveNetwork();}
    void prefer(JSONObject host,Network network,RouteDecision decision){
        String profile=host.optString("id");
        if(decision.best(SystemClock.elapsedRealtime())==null)reset(profile);
        else preferences.put(profile,new Preference(NativeActivity.address(host),network,decision));
    }
    private RouteDecision.Win preference(String profile,String target){
        Preference p=preferences.get(profile);
        if(p==null||!p.target.equals(target)||!p.network.equals(currentNetwork())||policy(profile)!=AUTO||!direct())return null;
        return p.decision.best(SystemClock.elapsedRealtime());
    }
    private String name(int type){
        return switch(type){
            case TRANSPORT_WIFI -> "Wi-Fi";
            case TRANSPORT_ETHERNET -> "Ethernet";
            case TRANSPORT_CELLULAR -> a.getString(R.string.cellular);
            default -> "VPN";
        };
    }
    static boolean eligible(int mask,int type,boolean activeVpn){
        return (mask&(1<<type))!=0&&(!activeVpn||type==TRANSPORT_VPN);
    }
    private static boolean usingVpn(ConnectivityManager manager){
        Network active=manager.getActiveNetwork();
        NetworkCapabilities caps=active==null?null:manager.getNetworkCapabilities(active);
        return caps!=null&&caps.hasTransport(TRANSPORT_VPN);
    }
    private record Link(ConnectivityManager manager,Network network,int type,String label) implements SshRoute.Link {
        public long handle(){return network.getNetworkHandle();}
        private void check()throws IOException{
            if(type!=TRANSPORT_VPN&&usingVpn(manager))throw new IOException("VPN active");
        }
        public InetAddress[] resolve(String host)throws IOException{
            check();
            return network.getAllByName(host);
        }
        public void bind(Socket socket)throws IOException{
            check();
            network.bindSocket(socket);
        }
    }

    // Include LAN-only links. A VPN can also advertise its underlying transports.
    @SuppressWarnings("deprecation")
    private List<Link> available(int mask){
        List<Link> found=new ArrayList<>();
        try{
            Network active=manager.getActiveNetwork();
            boolean vpn=usingVpn(manager);
            for(Network network:manager.getAllNetworks()){
                NetworkCapabilities caps=manager.getNetworkCapabilities(network);
                if(caps==null)continue;
                boolean tunnel=caps.hasTransport(TRANSPORT_VPN);
                for(int type:TYPES)if(eligible(mask,type,vpn)&&tunnel==(type==TRANSPORT_VPN)&&caps.hasTransport(type)){
                    LinkProperties props=manager.getLinkProperties(network);
                    String iface=props==null?null:props.getInterfaceName();
                    found.add(new Link(manager,network,type,name(type)+(iface==null?"":" · "+iface)));
                    break;
                }
            }
            found.sort(Comparator.comparing(link->!link.network.equals(active)));
        }catch(SecurityException denied){found.clear();}
        return found;
    }
    SshRoute create(String profile,String target){
        int mask=policy(profile);
        if(mask<=0)return SshRoute.system(()->{
            RouteDecision.Win win=preference(profile,target);
            return win==null?null:win.address();
        });
        return new SshRoute(()->new ArrayList<>(available(mask)));
    }
    String current(SshConnection ssh){
        if(ssh==null||ssh.route==null||ssh.route.peer()==null)return "—";
        String network=ssh.route.system()?a.getString(R.string.system_route):ssh.route.label();
        return network+" · "+ssh.route.peer().getHostAddress();
    }
    String next(String profile){
        int mask=policy(profile);
        StringJoiner labels=new StringJoiner(" + ");
        if(mask>0)for(int type:TYPES)if((mask&(1<<type))!=0)labels.add(name(type));
        String value=mask==AUTO?a.getString(R.string.route_auto):mask==SYSTEM?a.getString(R.string.system_route):labels.toString();
        return store.contains(key(profile))?value:a.getString(R.string.inherit_routes)+" · "+value;
    }
    void show(String profile,String endpoint,Runnable saved){
        int selected=store.getInt(key(profile),profile==null?AUTO:INHERIT);
        LinearLayout body=a.box(false);
        body.setPadding(a.dp(16),a.dp(8),a.dp(16),a.dp(8));
        if(profile!=null)body.addView(a.text(endpoint+"\n"+a.getString(R.string.next_route,next(profile)),14,palette.ink));
        int[] modes=profile==null?new int[]{AUTO,SYSTEM,MANUAL}:new int[]{INHERIT,AUTO,SYSTEM,MANUAL};
        String[] titles=new String[modes.length];
        int index=0;
        for(int i=0;i<modes.length;i++){
            titles[i]=a.getString(switch(modes[i]){
                case INHERIT -> R.string.inherit_routes;
                case AUTO -> R.string.route_auto;
                case SYSTEM -> R.string.system_route;
                default -> R.string.route_manual;
            });
            if(modes[i]==(selected>0?MANUAL:selected))index=i;
        }
        Spinner mode=a.choices(titles,index);
        body.addView(mode);
        TextView note=a.text(a.getString(R.string.auto_help),14,palette.mute);
        body.addView(note);
        LinearLayout manual=a.box(false);
        body.addView(manual);
        manual.addView(a.text(a.getString(R.string.route_help),14,palette.mute));
        List<Link> links=available(-1);
        List<CheckBox> options=new ArrayList<>();
        for(int type:TYPES){
            CheckBox option=new CheckBox(a);
            StringBuilder text=new StringBuilder(name(type));
            boolean present=false;
            for(Link link:links)if(link.type==type){
                present=true;
                SshRoute.Stats stats=SshRoute.history.stats(endpoint,link.handle(),SshRoute.now());
                text.append("\n").append(link.label).append("   × ").append(stats.active());
                if(stats.millis()>0)text.append("   ").append(stats.millis()).append(" ms");
                if(stats.failures()>0)text.append("   ⚠ ").append(stats.failures());
            }
            if(!present)text.append(" · ").append(a.getString(R.string.connection_unavailable));
            option.setText(text);
            option.setChecked(selected>0&&(selected&(1<<type))!=0);
            option.setMinHeight(a.dp(52));
            options.add(option);
            manual.addView(option);
        }
        ScrollView scroll=new ScrollView(a);scroll.addView(body);
        android.app.AlertDialog dialog=new HandedDialog(a).setTitle(R.string.ssh_routes).setView(scroll)
            .setNegativeButton(android.R.string.cancel,null).setPositiveButton(R.string.save,null).show();
        Runnable update=()->{
            int choice=modes[mode.getSelectedItemPosition()];
            manual.setVisibility(choice==MANUAL?View.VISIBLE:View.GONE);
            note.setVisibility(choice==AUTO?View.VISIBLE:View.GONE);
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setEnabled(
                    choice!=MANUAL||options.stream().anyMatch(CheckBox::isChecked));
        };
        for(CheckBox option:options)option.setOnCheckedChangeListener((v,on)->update.run());
        mode.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
            public void onItemSelected(AdapterView<?> parent,View view,int position,long id){update.run();}
            public void onNothingSelected(AdapterView<?> parent){}
        });
        update.run();
        dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            int choice=modes[mode.getSelectedItemPosition()];
            if(choice==MANUAL){
                choice=0;
                for(int i=0;i<TYPES.length;i++)if(options.get(i).isChecked())choice|=1<<TYPES[i];
                if(choice==0)return;
            }
            dialog.dismiss();
            if(choice==selected)return;
            if(choice==INHERIT)store.edit().remove(key(profile)).apply();
            else store.edit().putInt(key(profile),choice).apply();
            reset(profile);
            saved.run();
        });
    }
}
