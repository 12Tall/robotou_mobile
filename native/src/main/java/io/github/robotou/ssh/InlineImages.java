package io.github.robotou.ssh;

import android.graphics.BitmapFactory;
import android.util.Base64;

/** Aggregate budget applies to a whole page, including repeated references. */
final class InlineImages implements PreviewPage.ImageReader {
    private final RemoteFiles files;
    private final String folder;
    private int remaining=PreviewContent.LIMIT;
    private long pixels=8_000_000;
    InlineImages(RemoteFiles files,String folder){this.files=files;this.folder=folder;}
    public String read(String path)throws Exception{
        if(remaining<=0||pixels<=0)return null;
        byte[] bytes=files.inlineImage(folder,path,remaining);
        remaining-=bytes.length;
        BitmapFactory.Options info=new BitmapFactory.Options();
        info.inJustDecodeBounds=true;
        BitmapFactory.decodeByteArray(bytes,0,bytes.length,info);
        if(info.outWidth<=0||info.outHeight<=0||info.outWidth>8192||info.outHeight>8192
                ||(long)info.outWidth*info.outHeight>pixels||info.outMimeType==null
                ||!info.outMimeType.matches("image/(jpeg|png|gif|webp)"))return null;
        pixels-=(long)info.outWidth*info.outHeight;
        return "data:"+info.outMimeType+";base64,"+Base64.encodeToString(bytes,Base64.NO_WRAP);
    }
}
