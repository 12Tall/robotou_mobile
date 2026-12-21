package io.github.robotou.ssh;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.widget.*;
import java.io.*;
import java.net.URI;
import java.util.*;
import javax.net.ssl.HttpsURLConnection;
import static io.github.robotou.ssh.NativeActivity.palette;

/** Offline rendering. Imported strings are never used as network addresses. */
final class OtpLogo extends FrameLayout {
    static final String[] BRANDS={"Google","GitHub","GitLab","Microsoft"};
    private static final String PREFIX="png:";
    private static final int LIMIT=512*1024;
    private final ImageView image;
    private final TextView initial;
    private final GradientDrawable tile=new GradientDrawable();

    OtpLogo(Context context){
        super(context);
        tile.setCornerRadius(12*getResources().getDisplayMetrics().density);
        setBackground(tile);
        image=new ImageView(context);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        addView(image);
        initial=new TextView(context);
        initial.setTextColor(palette.highlight);
        initial.setTypeface(Typeface.DEFAULT_BOLD);
        initial.setTextSize(20);
        initial.setGravity(Gravity.CENTER);
        addView(initial);
    }

    static int brand(String value){
        String name=value.trim().toLowerCase(Locale.ROOT);
        for(int i=0;i<BRANDS.length;i++){
            String key=BRANDS[i].toLowerCase(Locale.ROOT);
            if(name.equals(key)||name.startsWith(key+" ")||name.equals(key+".com"))return i;
        }
        if(name.equals("gmail")||name.equals("gmail.com"))return 0;
        if(name.equals("outlook")||name.equals("office 365")||name.equals("azure"))return 3;
        return -1;
    }
    static boolean custom(String value){return value.startsWith(PREFIX);}
    void bind(String label,String choice){
        int index=brand(choice.isEmpty()?label:choice);
        int resource=switch(index){
            case 0 -> R.drawable.otp_google;
            case 1 -> R.drawable.otp_github;
            case 2 -> R.drawable.otp_gitlab;
            case 3 -> R.drawable.otp_microsoft;
            default -> 0;
        };
        image.setImageDrawable(null);
        if(resource!=0)image.setImageResource(resource);
        else if(custom(choice)){
            try{
                byte[] bytes=Base64.getUrlDecoder().decode(choice.substring(PREFIX.length()));
                if(bytes.length<=24576)image.setImageBitmap(decode(bytes,64));
            }catch(IOException|IllegalArgumentException ignored){}
        }
        boolean fallback=image.getDrawable()==null;
        tile.setColor(fallback?palette.special:Color.WHITE);
        int pad=index==0?Math.round(6*getResources().getDisplayMetrics().density):0;
        image.setPadding(pad,pad,pad,pad);
        setClipToOutline(true);
        initial.setText(fallback&&!label.isEmpty()?label.substring(0,label.offsetByCodePoints(0,1)).toUpperCase(Locale.ROOT):"");
    }

    static URI address(String text){
        URI uri=URI.create(text.trim());
        if(!"https".equalsIgnoreCase(uri.getScheme())||uri.getHost()==null||uri.getRawUserInfo()!=null||
                uri.getRawFragment()!=null||text.length()>2048)throw new IllegalArgumentException();
        return uri;
    }
    // Called only for a URL explicitly submitted in the editor. Keep only the thumbnail.
    static String download(String url) throws IOException {
        HttpsURLConnection conn=(HttpsURLConnection)address(url).toURL().openConnection();
        try{
            conn.setConnectTimeout(6000);conn.setReadTimeout(6000);
            conn.setUseCaches(false);
            conn.setInstanceFollowRedirects(false);
            conn.setRequestProperty("Accept","image/png,image/jpeg,image/webp");
            if(conn.getResponseCode()!=200||conn.getContentLengthLong()>LIMIT)throw new IOException();
            try(InputStream in=conn.getInputStream()){
                return thumbnail(PreviewContent.read(in,LIMIT,false));
            }
        }finally{conn.disconnect();}
    }
    private static Bitmap decode(byte[] data,int max) throws IOException {
        BitmapFactory.Options options=new BitmapFactory.Options();
        options.inJustDecodeBounds=true;
        BitmapFactory.decodeByteArray(data,0,data.length,options);
        int size=Math.max(options.outWidth,options.outHeight);
        if(options.outWidth<1||options.outHeight<1||size>max||
                !Arrays.asList("image/png","image/jpeg","image/webp").contains(options.outMimeType))throw new IOException();
        options.inJustDecodeBounds=false;
        for(options.inSampleSize=1;size/options.inSampleSize>128;options.inSampleSize*=2){}
        Bitmap bitmap=BitmapFactory.decodeByteArray(data,0,data.length,options);
        if(bitmap==null)throw new IOException();
        return bitmap;
    }
    static String thumbnail(byte[] bytes) throws IOException {
        if(bytes.length>LIMIT)throw new IOException();
        Bitmap bitmap=decode(bytes,2048);
        int w=bitmap.getWidth(),h=bitmap.getHeight(),max=Math.max(w,h);
        if(max>64)bitmap=Bitmap.createScaledBitmap(bitmap,Math.max(1,64*w/max),Math.max(1,64*h/max),true);
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        if(!bitmap.compress(Bitmap.CompressFormat.PNG,100,out)||out.size()>24576)throw new IOException();
        return PREFIX+Base64.getUrlEncoder().withoutPadding().encodeToString(out.toByteArray());
    }
}
