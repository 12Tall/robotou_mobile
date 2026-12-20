package io.github.robotou.ssh;

final class UpdateChecks {
    static void verify(NativeActivity activity) throws Exception {
        String json="[{\"tag_name\":\"android-v0.4.10\",\"prerelease\":true,\"assets\":[{\"name\":\"robotou-android-0.4.10.apk\","
            +"\"browser_download_url\":\"https://github.com/12Tall/robotou_mobile/releases/download/android-v0.4.10/robotou-android-0.4.10.apk\","
            +"\"size\":9999,\"state\":\"uploaded\",\"digest\":\"sha256:"+String.format("%064d",0)+"\"}]}]";
        String upgrade=json.replace("0.4.10",BuildConfig.VERSION_NAME);
        if(!"https://api.github.com/repos/12Tall/robotou_mobile/releases?per_page=50".equals(Updates.API)
                || Updates.latest(upgrade,"0.7.1")==null || Updates.latest(upgrade,BuildConfig.VERSION_NAME)!=null
                || Updates.latest(upgrade.replace("uploaded","new"),"0.7.1")!=null)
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
}
