package io.github.robotou.ssh;

import android.content.pm.PackageManager;
import java.util.Arrays;

final class UpdateChecks {
    static void progress(NativeSmoke test,NativeActivity activity){}
    static void verify(NativeActivity activity) throws Exception {
        String id=activity.getPackageName();
        var info=activity.getPackageManager().getPackageInfo(id,PackageManager.GET_PERMISSIONS);
        if(!"io.github.robotou.ssh.play".equals(id) || activity.getApplicationInfo().targetSdkVersion<36
                || Arrays.asList(info.requestedPermissions).contains("android.permission.REQUEST_INSTALL_PACKAGES")
                || activity.getPackageManager().resolveContentProvider(id+".updates",0)!=null)
            throw new AssertionError("unexpected Play distribution");
    }
}
