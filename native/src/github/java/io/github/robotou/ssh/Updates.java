package io.github.robotou.ssh;

import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.os.SystemClock;
import android.text.format.Formatter;
import android.view.View;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.net.*;
import java.security.MessageDigest;
import java.util.*;
import javax.net.ssl.HttpsURLConnection;

final class Updates {
    private static final String REPO="12Tall/robotou_mobile";
    static final String PROJECT="https://github.com/"+REPO;
    static final String API="https://api.github.com/repos/"+REPO+"/releases?per_page=50";
    private static final String BASE=PROJECT+"/releases/download/";
    private static final String APK="application/vnd.android.package-archive";
    private static final int LIMIT=128*1024*1024;
    interface Connections { HttpsURLConnection open(URL url) throws IOException; }
    private final Connections connections;
    private final NativeActivity a;
    private final SharedPreferences prefs;
    private boolean checking;
    private Download active;
    private LinearLayout progress;
    private ProgressBar bar;
    private TextView status;
    private Button banner;
    private Release available;

    Updates(NativeActivity a,SharedPreferences prefs){
        // A side-by-side preview cannot install an update signed for the main package.
        this(a,prefs,BuildConfig.APPLICATION_ID.endsWith(".preview")?null:url->(HttpsURLConnection)url.openConnection());
    }
    Updates(NativeActivity a,SharedPreferences prefs,Connections connections){
        this.a=a;this.prefs=prefs;this.connections=connections;
    }
    static final class Release {
        final String version,url,digest;
        final long size;
        Release(String version,String url,String digest,long size){
            this.version=version;this.url=url;this.digest=digest;this.size=size;
        }
    }
    static int compare(String v,String base){
        String[] parts=v.split("\\."),other=base.split("\\.");
        for(int i=0;i<3;i++){
            int delta=Integer.compare(Integer.parseInt(parts[i]),Integer.parseInt(other[i]));
            if(delta!=0)return delta;
        }
        return 0;
    }
    static Release latest(String json,String current) throws JSONException {
        JSONArray releases=new JSONArray(json);
        Release best=null;
        for(int i=0;i<releases.length();i++){
            JSONObject item=releases.optJSONObject(i);
            if(item==null||item.optBoolean("draft"))continue;
            String tag=item.optString("tag_name");
            if(!tag.matches("android-v[0-9]{1,6}\\.[0-9]{1,6}\\.[0-9]{1,6}"))continue;
            String version=tag.substring("android-v".length());
            if(compare(version,best==null?current:best.version)<=0)continue;
            String name="robotou-android-"+version+".apk",url=BASE+tag+"/"+name;
            JSONArray assets=item.optJSONArray("assets");
            if(assets==null)continue;
            for(int j=0;j<assets.length();j++){
                JSONObject asset=assets.optJSONObject(j);
                if(asset==null||!name.equals(asset.optString("name"))||!"uploaded".equals(asset.optString("state"))
                        ||!url.equals(asset.optString("browser_download_url")))continue;
                String digest=asset.optString("digest");
                long size=asset.optLong("size");
                if(digest.matches("sha256:[a-f0-9]{64}")&&size>0&&size<=LIMIT)
                    best=new Release(version,url,digest.substring(7),size);
            }
        }
        return best;
    }
    private void fetch(String url,OutputStream out,long limit,MessageDigest hash,Download task) throws Exception {
        URL next=new URL(url);
        for(int i=0;i<5;i++){
            if(!"https".equals(next.getProtocol())||!Arrays.asList("api.github.com","github.com",
                    "release-assets.githubusercontent.com","objects.githubusercontent.com").contains(next.getHost()))break;
            HttpsURLConnection conn=connections.open(next);
            try{
                if(task!=null){
                    task.connection=conn;
                    if(task.cancelled)throw new InterruptedIOException();
                }
                conn.setRequestProperty("User-Agent","robotou-android/"+BuildConfig.VERSION_NAME);
                conn.setInstanceFollowRedirects(false);conn.setConnectTimeout(12000);conn.setReadTimeout(25000);
                int code=conn.getResponseCode();
                if(code>=300&&code<400){next=new URL(next,conn.getHeaderField("Location"));continue;}
                if(code!=200)throw new IOException();
                try(InputStream in=conn.getInputStream()){
                    byte[] buf=new byte[65536];long total=0;
                    TransferMeter meter=new TransferMeter(SystemClock.elapsedRealtime());
                    int n;
                    while((n=in.read(buf))!=-1){
                        if(task!=null&&task.cancelled)throw new InterruptedIOException();
                        if((total+=n)>limit)throw new IOException();
                        if(hash!=null)hash.update(buf,0,n);
                        out.write(buf,0,n);
                        if(task!=null&&total<limit&&meter.sample(SystemClock.elapsedRealtime(),total))
                            task.report(total);
                    }
                    if(hash!=null&&total!=limit)throw new IOException();
                }
                return;
            }finally{
                if(task!=null)task.connection=null;
                conn.disconnect();
            }
        }
        throw new IOException();
    }
    void settings(){
        if(connections==null){a.openLink(PROJECT+"/releases");return;}
        CheckBox auto=new CheckBox(a);
        auto.setText(a.getString(R.string.check_daily));
        auto.setChecked(prefs.getBoolean("autoUpdate",true));
        auto.setOnCheckedChangeListener((v,on)->prefs.edit().putBoolean("autoUpdate",on).apply());
        new HandedDialog(a).setTitle("robotou · "+BuildConfig.VERSION_NAME).setView(auto)
                .setPositiveButton(a.getString(R.string.check_now),(d,w)->check(true))
                .setNegativeButton(android.R.string.ok,null).show();
    }
    private String cachedVersion(){return prefs.getString("available","");}
    void attach(LinearLayout body){
        if(connections==null)return;
        banner=a.button("",this::prompt);
        body.addView(banner);
        progress=a.box(false);
        progress.setBackground(a.fill(NativeActivity.palette.card));
        progress.setPadding(a.dp(6),a.dp(2),a.dp(6),a.dp(4));
        LinearLayout row=a.controls();
        status=a.text("",14,NativeActivity.palette.ink);
        a.expand(row,status);
        row.addView(a.button(a.getString(android.R.string.cancel),this::cancel));
        progress.addView(row);
        bar=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(NativeActivity.palette.highlight));
        progress.addView(bar);
        LinearLayout.LayoutParams layout=new LinearLayout.LayoutParams(-1,-2);
        layout.topMargin=a.dp(6);
        body.addView(progress,layout);
        display();
    }
    private void display(){
        String v=available==null?cachedVersion():available.version;
        boolean ready=v.matches("[0-9]{1,6}\\.[0-9]{1,6}\\.[0-9]{1,6}")&&compare(v,BuildConfig.VERSION_NAME)>0;
        banner.setVisibility(ready&&active==null?View.VISIBLE:View.GONE);
        banner.setText(a.getString(R.string.update_available,v));
        progress.setVisibility(active==null?View.GONE:View.VISIBLE);
        if(active!=null)showProgress(active);
    }
    private void showProgress(Download task){
        long total=task.release.size,bytes=task.received;
        int percent=(int)(bytes*100/total);
        bar.setProgress(percent);
        String label=bytes==total?a.getString(R.string.verifying_update):
                a.getString(R.string.downloading,task.release.version);
        status.setText(a.getString(R.string.update_progress,label,percent,
                Formatter.formatFileSize(a,bytes),Formatter.formatFileSize(a,total)));
    }
    void check(boolean manual){
        if(connections==null)return;
        long age=System.currentTimeMillis()-prefs.getLong("checked",0);
        if(!manual&&(!prefs.getBoolean("autoUpdate",true)||(age>=0&&age<86400000L)))return;
        if(checking||active!=null){if(manual)a.toast(a.getString(R.string.update_busy));return;}
        checking=true;
        if(manual)a.toast(a.getString(R.string.checking_updates));
        new Thread(()->{
            try{
                ByteArrayOutputStream response=new ByteArrayOutputStream();
                fetch(API,response,4*1024*1024,null,null);
                Release result=latest(response.toString("UTF-8"),BuildConfig.VERSION_NAME);
                a.runOnUiThread(()->{
                    if(a.isDestroyed()||a.isFinishing())return;
                    prefs.edit().putLong("checked",System.currentTimeMillis()).putString("available",result==null?"":result.version).apply();
                    checking=false;available=result;display();
                    if(manual && result==null)a.toast(a.getString(R.string.up_to_date));
                    if(manual && result!=null)prompt();
                });
            }catch(Exception error){
                a.runOnUiThread(()->{checking=false;if(manual)a.toast(a.getString(R.string.update_check_failed));});
            }
        },"update-check").start();
    }
    private void prompt(){
        Release r=available;
        if(active!=null)return;
        if(r==null){check(true);return;}
        new HandedDialog(a).setTitle("robotou "+r.version)
                .setMessage("GitHub · "+REPO+"\n"+Formatter.formatFileSize(a,r.size)+"\n"+
                        a.getString(R.string.verify_apk))
                .setNegativeButton(android.R.string.cancel,null)
                .setPositiveButton(a.getString(R.string.download_update),(d,w)->download(r)).show();
    }
    static boolean verified(PackageManager pm,String pkg,File file,String version) throws Exception {
        int flag=PackageManager.GET_SIGNING_CERTIFICATES;
        PackageInfo current=pm.getPackageInfo(pkg,flag);
        PackageInfo next=pm.getPackageArchiveInfo(file.getAbsolutePath(),flag);
        return next!=null&&pkg.equals(next.packageName)&&version.equals(next.versionName)
                &&next.getLongVersionCode()>current.getLongVersionCode()
                &&next.signingInfo!=null&&current.signingInfo!=null
                &&Arrays.equals(current.signingInfo.getApkContentsSigners(),next.signingInfo.getApkContentsSigners());
    }
    private void download(Release r){
        if(active!=null)return;
        active=new Download(r);
        display();
        active.start();
    }
    void cancel(){
        Download task=active;
        if(task==null)return;
        active=null;
        task.cancelled=true;
        task.interrupt();
        HttpsURLConnection conn=task.connection;
        if(conn!=null)new Thread(conn::disconnect,"update-cancel").start();
        display();
    }

    private final class Download extends Thread {
        final Release release;
        volatile HttpsURLConnection connection;
        volatile boolean cancelled;
        long received; // Main thread only, retained when the host screen is rebuilt.

        Download(Release release){super("update-download");this.release=release;}
        void report(long bytes){
            a.runOnUiThread(()->{
                if(active!=this||a.isFinishing()||a.isDestroyed())return;
                received=bytes;
                showProgress(this);
            });
        }
        @Override public void run(){
            File tmp=null;
            try{
                tmp=File.createTempFile("update-",".apk",a.getCacheDir());
                MessageDigest hash=MessageDigest.getInstance("SHA-256");
                try(OutputStream out=new FileOutputStream(tmp)){
                    fetch(release.url,out,release.size,hash,this);
                }
                if(cancelled)return;
                report(release.size);
                String actual=String.format(Locale.ROOT,"%064x",new java.math.BigInteger(1,hash.digest()));
                if(!actual.equals(release.digest)||!verified(a.getPackageManager(),a.getPackageName(),tmp,release.version))
                    throw new IOException();
                File verifiedFile=tmp;
                a.runOnUiThread(()->finish(verifiedFile));
                tmp=null;
            }catch(Exception error){
                if(!cancelled)a.runOnUiThread(()->finish(null));
            }finally{if(tmp!=null)tmp.delete();}
        }
        private void finish(File file){
            // A cancelled attempt must never replace a later download or open its installer.
            if(active!=this||a.isFinishing()||a.isDestroyed()){
                if(file!=null)file.delete();
                return;
            }
            active=null;
            display();
            if(file==null||!file.renameTo(UpdateProvider.file(a))){
                if(file!=null)file.delete();
                a.toast(a.getString(R.string.update_failed));
                return;
            }
            Uri uri=Uri.parse("content://"+a.getPackageName()+".updates/update.apk");
            try{a.startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(uri,APK)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));}
            catch(RuntimeException unavailable){a.toast(a.getString(R.string.no_installer));}
        }
    }
}
