package io.github.robotou.ssh;

import com.jcraft.jsch.ChannelExec;
import com.jcraft.jsch.Session;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
import org.json.*;
import static io.github.robotou.ssh.ServerWire.has;

/** One worker and one optional Robotou v2 stream per monitored transport. */
final class MetricSource implements AutoCloseable {
    // Fixed, read-only Linux fallback. No terminal output or paths are interpolated.
    static final String REPORT="""
        export LC_ALL=C PATH=/usr/bin:/bin
        exec 2>/dev/null
        printf 'host=%s\\nos=%s\\n' "$(uname -n)" "$(uname -srm)"
        awk '{print "load=" $1 "  " $2 "  " $3}' /proc/loadavg
        awk '{print "up=" int($1)}' /proc/uptime
        awk '/^cpu /{for(i=2;i<=9;i++)t+=$i; idle=$5+$6} /^cpu[0-9]/{n++}
            END{if(t)printf "cpu=%.0f %.0f %d\\n",t,idle,n}' /proc/stat
        awk '/^MemTotal:/{t=$2} /^MemAvailable:/{a=$2;ok=1}
            END{if(t&&ok)printf "mem=%.0f %.0f\\n",t-a,t}' /proc/meminfo
        df -Pk "$HOME" | awk 'NR==2{for(i=5;i<=NF;i++)if($i~/^[0-9]+%$/){print "disk=" $(i-2),$(i-3),$(i-1);exit}}'
        awk '$3~/^(x?v?d[a-z]+|sd[a-z]+|hd[a-z]+|nvme[0-9]+n[0-9]+|mmcblk[0-9]+)$/ {r+=$6;w+=$10;n++}
            END{if(n)printf "io=%.0f %.0f\\n",r,w}' /proc/diskstats
        awk 'NR>2&&$1!="lo:"{r+=$2;w+=$10;n++} END{if(n)printf "net=%.0f %.0f\\n",r,w}' /proc/net/dev
        for d in /sys/class/hwmon/hwmon*; do
          read -r chip < "$d/name" || continue
          case "$chip" in coretemp|k10temp|k8temp|zenpower|cpu_thermal|cpu-thermal|peci_cputemp) ;; *) continue ;; esac
          for f in "$d"/temp*_input; do
            read -r t < "$f" || continue
            label=
            read -r label < "${f%_input}_label"
            case "$label" in "Package id"*|Tdie|Package|Die) echo "temp=3 $t";; ""|Tctl|Core*|Tccd*|CPU*) echo "temp=2 $t";; esac
          done
        done
        for d in /sys/class/thermal/thermal_zone*; do
          read -r chip < "$d/type" || continue
          case "$chip" in x86_pkg_temp|cpu-thermal*|cpu_thermal*|cpu[0-9]*thermal*|cpu-big-*|cpu-little-*)
            read -r t < "$d/temp" && echo "temp=1 $t";; esac
        done
        for d in /sys/class/power_supply/*; do
          read -r kind < "$d/type" && [ "$kind" = Battery ] || continue
          read -r b < "$d/capacity" && read -r status < "$d/status" && echo "bat=$b $status" && break
        done
        exit 0
        """;
    private static final ScheduledThreadPoolExecutor timers=new ScheduledThreadPoolExecutor(1);
    static {timers.setRemoveOnCancelPolicy(true);}
    static final String ADDRESSES="""
        export LC_ALL=C PATH=/usr/sbin:/usr/bin:/sbin:/bin
        if command -v ip >/dev/null 2>&1; then
            ip -o addr show 2>/dev/null | awk '$3=="inet"||$3=="inet6"{split($4,a,"/");print $2,a[1];if(++n>=256)exit}'
        else
            hostname -I 2>/dev/null | awk '{for(i=1;i<=NF && i<=256;i++)print "IP",$i}'
        fi
        """;
    final AddressInventory inventory=new AddressInventory();
    private boolean addressCap,legacyChecked;
    private final Session session;
    private final java.util.function.LongSupplier clock;
    private volatile ChannelExec stream,probe;
    private volatile boolean closed;
    private boolean robotou,workspace,legacyLinux;
    private String os,home;
    private ServerWire wire;
    private int id;
    private HostMetrics previous,supplement;
    private long nextProbe;

    MetricSource(Session session,boolean robotou){this(session,robotou,SshRoute::now);}
    MetricSource(Session session,boolean robotou,java.util.function.LongSupplier clock){
        this.session=session;
        this.robotou=robotou;
        this.clock=clock;
    }
    private ChannelExec open(String command)throws Exception{
        ChannelExec c=(ChannelExec)session.openChannel("exec");
        if(command.equals(ServerWire.COMMAND))stream=c;else probe=c;
        if(closed){c.disconnect();throw new InterruptedIOException();}
        c.setCommand(command);
        return c;
    }
    private void connect()throws Exception{
        ChannelExec c=open(ServerWire.COMMAND);
        wire=new ServerWire(c.getInputStream(),c.getOutputStream());
        c.connect(5000);
        if(closed)throw new InterruptedIOException();
        JSONObject hello=wire.hello();
        JSONArray can=hello.optJSONArray("can");
        if(hello.optInt("version")!=2||!hello.isNull("error")||!has(can,"metrics"))throw new IOException();
        workspace=has(can,"workspace_metrics");
        addressCap=workspace&&has(can,"network-addresses-v1");
        JSONObject info=hello.optJSONObject("info");
        if(info!=null){
            home=Workspace.directory(info.optString("home"));
            String system=info.optString("os");
            legacyLinux="linux".equals(system)&&!has(can,"workspace-metrics-v2");
            os=("linux".equals(system)?"Linux":system)+" "+info.optString("arch");
        }
    }
    private HostMetrics rpc(String directory)throws Exception{
        if(wire==null)connect();
        String root=workspace?(directory==null?home:directory):null;
        JSONObject request=new JSONObject().put("id",++id).put("op",root==null?"metrics":"workspace_metrics");
        if(root!=null)request.put("root",root);
        String token=root!=null&&addressCap?inventory.request(clock.getAsLong()):null;
        long start=SshRoute.now();
        JSONObject reply=new JSONObject(wire.exchange(3,withToken(request,token)));
        if(reply.optInt("id",-1)!=id||!reply.isNull("error"))throw new IOException();
        JSONObject data=reply.getJSONObject("ok");
        if(token!=null)inventory.update(data);
        HostMetrics m=HostMetrics.rpc(data,os,root,SshRoute.now()-start);
        if(legacyLinux&&(m.capacity<0||Double.isNaN(m.temp))){
            // Older daemons have live counters but no capacity or CPU sensors.
            if(SshRoute.now()>=nextProbe){
                nextProbe=SshRoute.now()+30_000;
                try{supplement=shell();}catch(Exception unavailable){supplement=null;}
            }
            if(supplement!=null){
                if(Double.isNaN(m.temp))m.temp=supplement.temp;
                if(m.capacity<0){
                    m.directory=null;
                    m.used=supplement.used;
                    m.capacity=supplement.capacity;
                    m.available=supplement.available;
                }
            }
        }
        return m;
    }
    // JSONObject would encode u64 values above Long.MAX_VALUE as a double or a string.
    static String withToken(JSONObject request,String token){
        String json=request.toString();
        if(token==null)return json;
        if(!token.matches("[0-9]{1,20}"))throw new IllegalArgumentException();
        return json.substring(0,json.length()-1)+",\"known_addresses\":"+token+"}";
    }

    HostMetrics sample(String directory)throws Exception{return sample(directory,true);}
    HostMetrics sample(String directory,boolean counters)throws Exception{
        ScheduledFuture<?> timeout=timers.schedule(this::close,8,TimeUnit.SECONDS);
        try{
            HostMetrics result=null;
            if(robotou&&(counters||!legacyChecked)){
                try{result=rpc(directory);}
                catch(Exception unsupported){
                    if(stream!=null)stream.disconnect();
                    robotou=false;
                    addressCap=false;
                    if(closed)throw unsupported;
                }
            }
            if(!robotou&&counters)result=shell();
            if(!legacyChecked&&(!addressCap||directory==null&&home==null)){
                legacyChecked=true;
                try{inventory.legacy(read(ADDRESSES));}catch(Exception ignored){/* Optional on older hosts. */}
            }
            if(closed)throw new InterruptedIOException();
            return result;
        }finally{timeout.cancel(false);}
    }
    private HostMetrics shell()throws Exception{
        long start=SshRoute.now();
        String report=read(REPORT);
        long now=SshRoute.now();
        HostMetrics m=HostMetrics.shell(report,previous,now,now-start);
        if(closed||m.os==null&&m.host==null&&m.total<0)throw new IOException();
        previous=m;
        return m;
    }
    private String read(String command)throws Exception{
        ChannelExec c=open(command);
        try{
            InputStream input=c.getInputStream();
            c.connect(5000);
            if(closed)throw new InterruptedIOException();
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            byte[] chunk=new byte[2048];
            int n;
            while((n=input.read(chunk))!=-1){
                if(bytes.size()+n>32768)throw new IOException();
                bytes.write(chunk,0,n);
            }
            return new String(bytes.toByteArray(),StandardCharsets.UTF_8);
        }finally{c.disconnect();probe=null;}
    }
    @Override public void close(){
        closed=true;
        ChannelExec c=stream;
        if(c!=null)c.disconnect();
        c=probe;
        if(c!=null)c.disconnect();
    }
}
