package io.github.robotou.ssh;

import android.app.AlertDialog;
import android.hardware.Camera;
import android.view.*;
import android.widget.*;
import com.google.zxing.*;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import java.io.IOException;
import java.util.concurrent.*;
import java.util.function.Consumer;
import java.util.function.Function;

/** Offline QR-only preview. Never persist a frame or dispatch a scanned URI. */
@SuppressWarnings("deprecation")
final class QrCamera<T> implements SurfaceHolder.Callback {
    private final android.app.Activity page;
    private final Function<String,T> parse;
    private final Consumer<T> success;
    private final Runnable manual;
    private final ExecutorService decoder=Executors.newSingleThreadExecutor();
    private final AlertDialog dialog;
    private Camera camera;
    private boolean closed;
    static <T> AlertDialog open(android.app.Activity page,Function<String,T> parse,Consumer<T> success,Runnable manual){
        QrCamera<T> scanner=new QrCamera<>(page,parse,success,manual);
        scanner.dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        scanner.dialog.show();
        return scanner.dialog;
    }
    private QrCamera(android.app.Activity page,Function<String,T> parse,Consumer<T> success,Runnable manual){
        this.page=page;this.parse=parse;this.success=success;this.manual=manual;
        SurfaceView preview=new SurfaceView(page);
        preview.getHolder().addCallback(this);
        FrameLayout frame=new FrameLayout(page);
        android.util.DisplayMetrics screen=page.getResources().getDisplayMetrics();
        int edge=Math.min(Math.round(380*screen.density),Math.min(screen.widthPixels*4/5,screen.heightPixels*2/3));
        boolean portrait=screen.heightPixels>screen.widthPixels;
        frame.addView(preview,new FrameLayout.LayoutParams(portrait?edge*3/4:edge,portrait?edge:edge*3/4,Gravity.CENTER));
        dialog=new HandedDialog(page).setView(frame).setNegativeButton(android.R.string.cancel,null).create();
        dialog.setOnDismissListener(d->release());
    }
    @Override public void surfaceCreated(SurfaceHolder holder){
        if(closed)return;
        try{
            Camera.CameraInfo info=new Camera.CameraInfo();
            int count=Camera.getNumberOfCameras(),index=0;
            for(;index<count;index++){
                Camera.getCameraInfo(index,info);
                if(info.facing==Camera.CameraInfo.CAMERA_FACING_BACK)break;
            }
            if(index==count){
                if(count==0)throw new IOException("No camera available");
                index=0;
                Camera.getCameraInfo(index,info);
            }
            camera=Camera.open(index);
            int rotation=page.getWindowManager().getDefaultDisplay().getRotation()*90;
            camera.setDisplayOrientation(info.facing==Camera.CameraInfo.CAMERA_FACING_FRONT
                    ?(720-info.orientation-rotation)%360:(info.orientation-rotation+360)%360);
            Camera.Parameters p=camera.getParameters();
            Camera.Size size=p.getPreviewSize();
            for(Camera.Size s:p.getSupportedPreviewSizes()){
                if(s.width==1280&&s.height==960){size=s;break;}
                if(s.width==640&&s.height==480)size=s;
            }
            p.setPreviewSize(size.width,size.height);
            p.setPreviewFormat(android.graphics.ImageFormat.NV21);
            if(p.getSupportedFocusModes().contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE))
                p.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
            camera.setParameters(p);
            camera.setPreviewDisplay(holder);
            camera.startPreview();
            next(size);
        }catch(IOException|RuntimeException unavailable){
            release();dialog.dismiss();
            page.runOnUiThread(manual);
        }
    }
    static String decode(byte[] frame,int width,int height) throws ReaderException {
        LuminanceSource source=new PlanarYUVLuminanceSource(frame,width,height,0,0,width,height,false);
        return new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(source))).getText();
    }
    private void next(Camera.Size size){
        if(closed||!dialog.isShowing())return;
        camera.setOneShotPreviewCallback((data,c)->{
            if(closed||data==null)return;
            decoder.execute(()->{
                try{
                    T value=parse.apply(decode(data,size.width,size.height));
                    page.runOnUiThread(()->{
                        if(closed||!dialog.isShowing())return;
                        release();dialog.dismiss();success.accept(value);
                    });
                }catch(ReaderException|RuntimeException unreadable){
                    page.runOnUiThread(()->next(size));
                }
            });
        });
    }
    private void release(){
        if(closed)return;
        closed=true;
        decoder.shutdownNow();
        if(camera!=null){camera.release();camera=null;}
    }
    @Override public void surfaceChanged(SurfaceHolder holder,int format,int width,int height){}
    @Override public void surfaceDestroyed(SurfaceHolder holder){release();}
}
