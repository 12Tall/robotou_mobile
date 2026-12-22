package io.github.robotou.ssh;

import android.app.AlertDialog;
import android.graphics.Color;
import android.view.View;
import android.webkit.*;
import android.widget.*;
import java.io.ByteArrayInputStream;

/** Static layout only. This viewer never navigates, requests files or exposes a JS bridge. */
@android.annotation.SuppressLint("ViewConstructor") // Owns one live preview, never inflated.
final class OfflineDocument extends FrameLayout {
    private final NativeActivity a;
    private final PreviewPage page;
    private final java.util.function.Consumer<String> preview;
    private WebView web;
    private AlertDialog question;
    private final String fallback;

    OfflineDocument(NativeActivity a,PreviewPage page,String html,String fallback,
                    java.util.function.Consumer<String> preview){
        super(a);
        this.a=a;this.page=page;this.preview=preview;this.fallback=fallback;
        try{
            if(WebView.getCurrentWebViewPackage()==null){plain();return;}
            web=new WebView(a);
            web.setBackgroundColor(Color.WHITE);
            web.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
            WebSettings settings=web.getSettings();
            settings.setJavaScriptEnabled(false);
            settings.setAllowFileAccess(false);
            settings.setAllowContentAccess(false);
            settings.setBlockNetworkLoads(true);
            settings.setCacheMode(WebSettings.LOAD_NO_CACHE);
            settings.setBuiltInZoomControls(true);
            settings.setDisplayZoomControls(false);
            web.setWebViewClient(new WebViewClient(){
                @Override public WebResourceResponse shouldInterceptRequest(WebView view,WebResourceRequest request){
                    return new WebResourceResponse("text/plain","UTF-8",new ByteArrayInputStream(new byte[0]));
                }
                @Override public boolean shouldOverrideUrlLoading(WebView view,WebResourceRequest request){
                    if(web==view&&request.isForMainFrame()&&request.hasGesture())
                        follow(page.lookup(request.getUrl().toString()));
                    return true;
                }
                @Override public boolean onRenderProcessGone(WebView view,RenderProcessGoneDetail detail){
                    if(web==view)plain();
                    return true;
                }
            });
            addView(web);
            display(html);
        }catch(RuntimeException unavailable){plain();}
    }
    void display(String html){
        if(web!=null)web.loadDataWithBaseURL(PreviewPage.BASE,html,"text/html","UTF-8",null);
    }
    private void follow(PreviewPage.Link link){
        if(link==null||question!=null&&question.isShowing())return;
        HandedDialog builder=new HandedDialog(a);
        builder.setMessage(link.target()).setNegativeButton(android.R.string.cancel,null)
                .setNeutralButton(R.string.copy,(d,i)->a.copyPreview(link.target()));
        if(!link.external())builder.setPositiveButton(R.string.preview,(d,i)->preview.accept(link.target()));
        question=builder.show();
    }
    private void plain(){
        close();
        TextView text=a.text("",16,NativeActivity.palette.ink);
        text.setText(android.text.Html.fromHtml(fallback,android.text.Html.FROM_HTML_MODE_COMPACT));
        text.setTextIsSelectable(true);
        ScrollView scroll=new ScrollView(a);
        scroll.addView(text);
        addView(scroll);
    }
    boolean available(){return web!=null;}
    void close(){
        if(question!=null)question.dismiss();
        if(web!=null){
            removeView(web);
            web.destroy();
            web=null;
        }
    }
}
