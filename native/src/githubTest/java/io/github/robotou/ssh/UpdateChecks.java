package io.github.robotou.ssh;

import android.view.View;
import android.widget.*;
import java.io.*;
import java.net.URL;
import java.security.cert.Certificate;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.HttpsURLConnection;

final class UpdateChecks {
    static void verify(NativeActivity activity) throws Exception {
        String json="[{\"tag_name\":\"android-v0.4.10\",\"prerelease\":true,\"assets\":[{\"name\":\"robotou-android-0.4.10.apk\","
            +"\"browser_download_url\":\"https://github.com/12Tall/robotou_mobile/releases/download/android-v0.4.10/robotou-android-0.4.10.apk\","
            +"\"size\":9999,\"state\":\"uploaded\",\"digest\":\"sha256:"+String.format("%064d",0)+"\"}]}]";
        String upgrade=json.replace("0.4.10",BuildConfig.VERSION_NAME);
        if(!"https://api.github.com/repos/12Tall/robotou_mobile/releases?per_page=50".equals(Updates.API)
                || Updates.latest(upgrade,"0.8.1")==null || Updates.latest(upgrade,BuildConfig.VERSION_NAME)!=null
                || Updates.latest(upgrade.replace("uploaded","new"),"0.8.1")!=null)
            throw new AssertionError("mobile update source");
        if(Updates.latest(json.replace("robotou_mobile","robotou"),"0.4.9")!=null||
                Updates.latest(json,"0.4.9")==null||Updates.latest(json,"0.4.10")!=null||
                Updates.latest(json.replace("github.com","example.org"),"0.4.1")!=null||
                Updates.latest(json.replace("sha256","wrong"),"0.4.1")!=null||
                Updates.latest(json.replace("prerelease","draft"),"0.4.1")!=null)
            throw new AssertionError();
        if(Updates.verified(activity.getPackageManager(),activity.getPackageName(),
            new java.io.File(activity.getApplicationInfo().sourceDir),BuildConfig.VERSION_NAME))throw new AssertionError("same build");
    }

    // Deliver a known half of an APK, then wait for cancellation or an explicit finish.
    private static final class Fixture extends HttpsURLConnection {
        final CountDownLatch resume;
        Fixture(URL url,CountDownLatch resume){super(url);this.resume=resume;}
        public void connect(){}
        public void disconnect(){}
        public boolean usingProxy(){return false;}
        public String getCipherSuite(){return "";}
        public Certificate[] getServerCertificates(){return new Certificate[0];}
        public Certificate[] getLocalCertificates(){return null;}
        public int getResponseCode(){return 200;}
        public InputStream getInputStream(){
            if(url.toString().equals(Updates.API)){
                String json="[{\"tag_name\":\"android-v1.2.3\",\"assets\":[{\"name\":\"robotou-android-1.2.3.apk\","
                        +"\"browser_download_url\":\"https://github.com/12Tall/robotou_mobile/releases/download/android-v1.2.3/robotou-android-1.2.3.apk\","
                        +"\"size\":40000000,\"state\":\"uploaded\",\"digest\":\"sha256:"+"0".repeat(64)+"\"}]}]";
                return new ByteArrayInputStream(json.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
            return new InputStream(){
                int sent;
                public int read(){throw new AssertionError();}
                public int read(byte[] b,int off,int len)throws IOException{
                    try{
                        if(sent==20000000&&!resume.await(15,TimeUnit.SECONDS))throw new IOException();
                        if(sent==40000000)return -1;
                        int n=Math.min(len,20000000-sent%20000000);
                        sent+=n;
                        if(sent==20000000)Thread.sleep(300);
                        return n;
                    }catch(InterruptedException stopped){throw new InterruptedIOException();}
                }
            };
        }
    }
    static void progress(NativeSmoke test,NativeActivity a)throws Exception{
        var prefs=a.getSharedPreferences("fixture-update",0);
        prefs.edit().clear().apply();
        CountDownLatch resume=new CountDownLatch(1);
        Updates updates=new Updates(a,prefs,url->new Fixture(url,resume));
        LinearLayout panel=a.box(false);
        test.runOnMainSync(()->{
            View header=a.findViewById(android.R.id.content);
            LinearLayout home=(LinearLayout)((android.view.ViewGroup)((android.view.ViewGroup)header).getChildAt(0)).getChildAt(0);
            home.addView(panel,2);
            updates.attach(panel);
            updates.check(false);
        });
        String label=a.getString(R.string.update_available,"1.2.3");
        for(int i=0;i<2;i++){
            test.until(()->test.click(label));
            test.until(()->test.click(a.getString(R.string.download_update)));
            test.until(()->half(test));
            if(i==0){
                test.runOnMainSync(()->{panel.removeAllViews();updates.attach(panel);});
                test.until(()->half(test));
                test.captureMirror("update-progress");
                test.until(()->test.click(a.getString(android.R.string.cancel)));
            }
        }
        // A complete transfer with a mismatched digest must return to the retry banner.
        resume.countDown();
        test.until(()->test.views().stream().anyMatch(v->v instanceof Button b&&label.contentEquals(b.getText()))
                &&test.views().stream().noneMatch(v->v instanceof ProgressBar));
        test.waitForIdleSync();
        File[] partial=a.getCacheDir().listFiles((dir,name)->name.startsWith("update-")&&name.endsWith(".apk"));
        if(partial==null||partial.length!=0)throw new AssertionError("temporary update not removed");
    }
    private static boolean half(NativeSmoke test){
        return test.views().stream().anyMatch(v->v instanceof ProgressBar bar&&!bar.isIndeterminate()&&bar.getProgress()==50)
                &&test.views().stream().anyMatch(v->v instanceof TextView t&&t.getText().toString().contains("50%")
                    &&t.getText().toString().contains(" / "));
    }
}
