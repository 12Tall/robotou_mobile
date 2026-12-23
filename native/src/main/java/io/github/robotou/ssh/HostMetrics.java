package io.github.robotou.ssh;

import java.util.Locale;
import org.json.*;

/** A remote snapshot. Missing fields and counters without a baseline stay unknown. */
final class HostMetrics {
    final long collected=System.currentTimeMillis();
    String host,os,load,directory;
    long uptime=-1,cores=-1,mem=-1,total=-1,used=-1,capacity=-1,available=-1;
    long read=-1,write=-1,rx=-1,tx=-1,battery=-1,rtt;
    boolean charging;
    double cpu=-1,temp=Double.NaN;
    private long ticks=-1,idle=-1,sectorsIn=-1,sectorsOut=-1,bytesIn=-1,bytesOut=-1,time;

    private static String safe(String s){
        return s==null||s.trim().isEmpty()||s.length()>140||RemoteFiles.unsafe(s)?null:s;
    }
    static HostMetrics rpc(JSONObject data,String system,String root,long elapsed){
        HostMetrics m=new HostMetrics();
        m.rtt=elapsed;
        m.host=safe(data.optString("hostname",""));
        m.os=safe(system);
        m.uptime=data.optLong("uptime_secs",-1);
        m.cores=data.optLong("cpu_cores",-1);
        m.cpu=data.optDouble("cpu_percent",-1);
        m.temp=data.optDouble("cpu_temp_c",Double.NaN);
        m.mem=data.optLong("mem_used_bytes",-1);
        m.total=data.optLong("mem_total_bytes",-1);
        m.read=data.optLong("disk_read_bps",-1);
        m.write=data.optLong("disk_write_bps",-1);
        m.rx=data.optLong("net_rx_bps",-1);
        m.tx=data.optLong("net_tx_bps",-1);
        m.battery=data.optLong("battery_percent",-1);
        m.charging=data.optBoolean("battery_charging");
        JSONArray loads=data.optJSONArray("load_avg");
        if(loads!=null&&loads.length()==3)m.load=safe(loads.optString(0)+"  "+loads.optString(1)+"  "+loads.optString(2));
        JSONObject disk=data.optJSONObject("workspace_disk");
        if(disk!=null){
            m.directory=root;
            m.used=disk.optLong("used",-1);
            m.capacity=disk.optLong("total",-1);
            m.available=disk.optLong("available",-1);
        }
        return m;
    }

    static HostMetrics shell(String report,HostMetrics last,long now,long elapsed){
        HostMetrics m=new HostMetrics();
        m.time=now;
        m.rtt=elapsed;
        int priority=0;
        for(String line:report.split("\n")){
            int split=line.indexOf('=');
            if(split<=0||line.length()>160)continue;
            String value=safe(line.substring(split+1));
            if(value==null)continue;
            String[] v=value.split(" +");
            try{
                switch(line.substring(0,split)){
                    case "host" -> m.host=value;
                    case "os" -> m.os=value;
                    case "load" -> m.load=value;
                    case "up" -> m.uptime=Long.parseLong(value);
                    case "cpu" -> {
                        m.ticks=Long.parseLong(v[0]);m.idle=Long.parseLong(v[1]);m.cores=Long.parseLong(v[2]);
                    }
                    case "mem" -> {m.mem=kib(v[0]);m.total=kib(v[1]);}
                    case "disk" -> {m.used=kib(v[0]);m.capacity=kib(v[1]);m.available=kib(v[2]);}
                    case "io" -> {m.sectorsIn=Long.parseLong(v[0]);m.sectorsOut=Long.parseLong(v[1]);}
                    case "net" -> {m.bytesIn=Long.parseLong(v[0]);m.bytesOut=Long.parseLong(v[1]);}
                    case "bat" -> {m.battery=Long.parseLong(v[0]);m.charging="Charging".equals(v[1]);}
                    case "temp" -> {
                        int rank=Integer.parseInt(v[0]);
                        double degrees=Long.parseLong(v[1])/1000.0;
                        if(validTemp(degrees)&&(rank>priority||rank==priority&&degrees>m.temp)){
                            priority=rank;m.temp=degrees;
                        }
                    }
                }
            }catch(NumberFormatException|IndexOutOfBoundsException ignored){/* Partial reading. */}
        }
        if(last!=null&&now-last.time>=50){
            long dt=now-last.time;
            long ticks=m.ticks-last.ticks,idle=m.idle-last.idle;
            if(last.ticks>=0&&last.idle>=0&&ticks>0&&idle>=0&&idle<=ticks)m.cpu=100.0*(ticks-idle)/ticks;
            m.read=rate(last.sectorsIn,m.sectorsIn,512,dt);
            m.write=rate(last.sectorsOut,m.sectorsOut,512,dt);
            m.rx=rate(last.bytesIn,m.bytesIn,1,dt);
            m.tx=rate(last.bytesOut,m.bytesOut,1,dt);
        }
        return m;
    }
    private static long kib(String s){
        long value=Long.parseLong(s);
        return value>=0&&value<=Long.MAX_VALUE/1024?value*1024:-1;
    }
    private static long rate(long before,long after,int unit,long dt){
        return before<0||after<before?-1:Math.round((after-before)*1000.0*unit/dt);
    }
    private static boolean validTemp(double c){return c>=-40&&c<=150;}
    static String size(long bytes){
        if(bytes<0)return "—";
        double value=bytes;
        String[] units={"B","KiB","MiB","GiB","TiB","PiB"};
        int i=0;
        while(value>=1024&&i<units.length-1){i++;value/=1024;}
        return String.format(Locale.ROOT,value<10&&i>0?"%.1f %s":"%.0f %s",value,units[i]);
    }
    static String speed(long bps){return bps<0?"—":size(bps)+"/s";}
    static String percent(double value){return value>=0&&value<=100?Math.round(value)+"%":"—";}
    static String usage(long used,long total){
        return total>0&&used>=0&&used<=total?percent(100.0*used/total)+"   "+size(used)+" / "+size(total):"—";
    }
    String temperature(){return validTemp(temp)?Math.round(temp)+" °C":"—";}
    String summary(){
        return "CPU "+percent(cpu)+"    RAM "+(mem<0||total<=0?"—":percent(100.0*mem/total))
                +"    ↓ "+speed(rx)+"    ↑ "+speed(tx)+"    "+rtt+" ms";
    }
}
