package io.github.robotou.ssh;

import android.app.AlertDialog;
import android.hardware.Camera;
import android.view.*;
import android.widget.*;
import com.google.zxing.*;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import io.github.robotou.remote.Pairing;
import java.io.IOException;
import java.util.concurrent.*;
import java.util.function.Consumer;

/** Offline QR-only preview. Never persist a frame or dispatch a scanned URI. */
@SuppressWarnings("deprecation")
final class QrCamera implements SurfaceHolder.Callback {
    private final android.app.Activity page;
    private final Consumer<Pairing> success;
    private final Runnable manual;
    private final ExecutorService decoder=Executors.newSingleThreadExecutor();
    private final AlertDialog dialog;
    private Camera camera;
    private boolean closed;
    static AlertDialog open(android.app.Activity page,Consumer<Pairing> success,Runnable manual){
        QrCamera scanner=new QrCamera(page,success,manual);
        scanner.dialog.show();
        return scanner.dialog;
    }
    private QrCamera(android.app.Activity page,Consumer<Pairing> success,Runnable manual){
        this.page=page;this.success=success;this.manual=manual;
        SurfaceView preview=new SurfaceView(page);
        preview.getHolder().addCallback(this);
        FrameLayout frame=new FrameLayout(page);
        int width=Math.min(Math.round(380*page.getResources().getDisplayMetrics().density),page.getResources().getDisplayMetrics().heightPixels);
        frame.addView(preview,new FrameLayout.LayoutParams(width,width*3/4,Gravity.CENTER));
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
                if(s.width==640&&s.height==480){size=s;break;}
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
            Toast.makeText(page,R.string.net_invalid,Toast.LENGTH_SHORT).show();
            page.runOnUiThread(manual);
        }
    }
    private void next(Camera.Size size){
        if(closed||!dialog.isShowing())return;
        camera.setOneShotPreviewCallback((data,c)->{
            if(closed||data==null)return;
            decoder.execute(()->{
                try{
                    LuminanceSource source=new PlanarYUVLuminanceSource(data,size.width,size.height,0,0,size.width,size.height,false);
                    Result result=new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(source)));
                    Pairing pairing=Pairing.parse(result.getText());
                    page.runOnUiThread(()->{
                        if(closed||!dialog.isShowing())return;
                        release();dialog.dismiss();success.accept(pairing);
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
