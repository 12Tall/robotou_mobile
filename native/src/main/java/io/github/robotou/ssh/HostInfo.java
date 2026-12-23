package io.github.robotou.ssh;

import android.app.AlertDialog;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import java.util.List;
import android.widget.*;
import java.text.DateFormat;
import java.util.Date;
import static io.github.robotou.ssh.NativeActivity.*;
import static io.github.robotou.ssh.HostMetrics.*;

final class HostInfo {
    private final NativeActivity a;
    private final Tab tab;
    private final SshConnection ssh;
    private final TextView stats,addresses,faster;
    private final Button reconnect;
    private List<AddressInventory.Entry> displayed;
    private RouteDecision.Win suggestion;
    private final AlertDialog dialog;
    private final Button refresh;
    private final HostMonitor monitor;

    HostInfo(NativeActivity a,Tab tab,SshConnection ssh,HostMonitor monitor,Runnable edit){
        this.a=a;this.tab=tab;this.ssh=ssh;this.monitor=monitor;
        ScrollView scroll=new ScrollView(a);
        LinearLayout box=a.box(false);scroll.addView(box);
        box.setPadding(a.dp(12),0,a.dp(12),0);
        int interval=tab.host.optInt("keepAlive",15);
        box.addView(a.text(address(tab.host),16,palette.highlight));
        box.addView(a.text(tab.mode+"   ·   "+a.getString(R.string.keepalive,interval==0?a.getString(R.string.off):interval+" s × 3"),14,palette.mute));
        box.addView(a.text(a.getString(R.string.current_route,a.routes.current(ssh))+"\n"
                +a.getString(R.string.next_route,a.routes.next(tab.host.optString("id"))),14,palette.ink));
        faster=a.text("",14,palette.highlight);faster.setVisibility(View.GONE);
        box.addView(faster);
        reconnect=a.button(a.getString(R.string.reconnect),this::reconnect);
        reconnect.setVisibility(View.GONE);box.addView(reconnect);
        LinearLayout actions=a.box(true);
        a.expand(actions,a.button(a.getString(R.string.ssh_routes),this::routes));
        a.expand(actions,a.button(a.getString(R.string.host_monitor),monitor::settings));
        box.addView(actions);
        addresses=a.text("—",14,palette.ink);
        addresses.setTextIsSelectable(true);
        addresses.setVisibility(View.GONE);
        Button toggle=a.button(a.getString(R.string.remote_addresses,"▸"),()->{});
        toggle.setOnClickListener(v->{
            boolean show=addresses.getVisibility()!=View.VISIBLE;
            toggle.setText(a.getString(R.string.remote_addresses,show?"▾":"▸"));
            addresses.setVisibility(show?View.VISIBLE:View.GONE);
        });
        box.addView(toggle);box.addView(addresses);
        stats=a.text("",15,palette.ink);box.addView(stats);
        dialog=new HandedDialog(a).setTitle(a.getString(R.string.connection_center)+" · "+tab.label()).setView(scroll)
            .setNeutralButton(a.getString(R.string.edit_host),(d,w)->edit.run())
            .setNegativeButton(android.R.string.cancel,null).setPositiveButton(a.getString(R.string.refresh),null).show();
        refresh=dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        refresh.setOnClickListener(v->monitor.refresh());
        dialog.setOnDismissListener(d->monitor.dismiss(this));
        dialog.setOnKeyListener((d,code,event)->{
            if(code==KeyEvent.KEYCODE_ESCAPE){dialog.dismiss();return true;}
            if(code!=KeyEvent.KEYCODE_F5)return false;
            if(event.getAction()==KeyEvent.ACTION_DOWN&&refresh.isEnabled())monitor.refresh();
            return true;
        });
        monitor.details(this);
    }
    static String suggestion(NativeActivity a,RouteDecision.Win win){
        return a.getString(R.string.faster_route,win.address().getHostAddress(),win.currentMs(),win.candidateMs());
    }
    private void reconnect(){
        if(suggestion==null||tab.comparison==null||tab.comparison.decision.best(SystemClock.elapsedRealtime())!=suggestion)return;
        close();
        a.confirmRoute(tab,ssh,suggestion(a,suggestion)+"\n"+a.getString(R.string.route_reconnect));
    }
    void network(List<AddressInventory.Entry> rows,RouteDecision.Win winner){
        suggestion=winner;
        faster.setVisibility(winner==null?View.GONE:View.VISIBLE);
        reconnect.setVisibility(winner!=null&&tab.persistent()?View.VISIBLE:View.GONE);
        if(winner!=null)faster.setText(suggestion(a,winner));
        if(displayed==rows)return;
        displayed=rows;
        StringBuilder lines=new StringBuilder();
        java.net.InetAddress peer=ssh.route==null?null:ssh.route.peer();
        boolean found=false;
        for(AddressInventory.Entry row:rows){
            boolean current=row.address().equals(peer);
            found|=current;
            lines.append(current?"●  ":"    ").append(row.name()).append("   ")
                    .append(row.address().getHostAddress()).append('\n');
        }
        if(!found&&peer!=null)lines.insert(0,"●  SSH   "+peer.getHostAddress()+"\n");
        addresses.setText(lines.length()==0?"—":lines.toString());
    }
    private void routes(){close();a.routeSettings(tab.host,tab);}
    boolean matches(Tab current,SshConnection connection){return current==tab&&connection==ssh;}
    void close(){dialog.dismiss();}
    void unavailable(){stats.setText(R.string.connection_unavailable);refresh.setEnabled(false);}
    private static void row(StringBuilder out,String label,String value){
        out.append("\n").append(label).append("    ").append(value==null?"—":value).append("\n");
    }
    void render(HostMetrics m,boolean busy,boolean failed){
        refresh.setEnabled(!busy);
        if(m==null){stats.setText(failed?R.string.system_info_unavailable:R.string.loading);return;}
        StringBuilder out=new StringBuilder(a.getString(R.string.connection_duration,((SystemClock.elapsedRealtime()-tab.since)/1000)+" s"));
        out.append("    ·    RTT  ").append(m.rtt).append(" ms\n");
        row(out,"CPU"+(m.cores>0?" × "+m.cores:""),percent(m.cpu)+"     "+m.temperature());
        row(out,a.getString(R.string.memory_used),usage(m.mem,m.total));
        row(out,m.directory==null?a.getString(R.string.home_disk_used):a.getString(R.string.workspace_disk)+" · "+m.directory,
                usage(m.used,m.capacity));
        row(out,a.getString(R.string.io_rates),"↓ "+speed(m.read)+"    ↑ "+speed(m.write));
        row(out,a.getString(R.string.net_rates),"↓ "+speed(m.rx)+"    ↑ "+speed(m.tx));
        row(out,a.getString(R.string.battery_level),percent(m.battery)+(m.charging?" ⚡":""));
        row(out,a.getString(R.string.load),m.load);
        row(out,a.getString(R.string.uptime),m.uptime<0?null:Long.toString(m.uptime/60));
        row(out,a.getString(R.string.hostname),m.host);
        row(out,a.getString(R.string.os),m.os);
        stats.setText(out.append("\n").append(DateFormat.getTimeInstance().format(new Date(m.collected))));
    }
}
