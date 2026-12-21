package io.github.robotou.ssh;

import android.annotation.SuppressLint;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;
import static android.view.ViewGroup.LayoutParams.*;
import static io.github.robotou.ssh.NativeActivity.*;

/** The image is also the relative trackpad. Side controls stay out of its bounds. */
@SuppressLint("ViewConstructor")
final class MirrorPanel extends HandedRow {
    private final BluetoothInputActivity page;
    private final InputDeck deck;
    private final View bar;
    private final Desktop desktop;
    private final Button keyboard,zoom,symbols;
    private boolean typing,detail,shifted;
    private static final int SIDE=54;

    MirrorPanel(BluetoothInputActivity page,InputDeck deck,View bar,Runnable stop){
        super(page);
        this.page=page;this.deck=deck;this.bar=bar;
        setMotionEventSplittingEnabled(true);
        int gap=page.dp(3);
        setPadding(gap,gap,gap,gap);
        addView(deck.mirrorButtons(),page.dp(SIDE),MATCH_PARENT);
        desktop=new Desktop();
        addView(desktop,new LayoutParams(0,MATCH_PARENT,1));
        LinearLayout tools=new LinearLayout(page);
        tools.setOrientation(VERTICAL);
        addView(tools,page.dp(SIDE),MATCH_PARENT);
        Button end=tool(tools,"■",R.string.disconnect,stop);
        end.setTextColor(palette.danger);
        zoom=tool(tools,"2×",R.string.mirror_zoom,()->{detail=!detail;update();});
        symbols=tool(tools,"#+=",R.string.bt_symbols,this::symbols);
        keyboard=tool(tools,"⌨",R.string.bt_keys,()->toggle(!typing));
        setVisibility(GONE);
    }
    private Button tool(LinearLayout column,String label,int description,Runnable click){
        Button b=new Button(page,null,android.R.attr.borderlessButtonStyle);
        b.setText(label);b.setContentDescription(page.getString(description));
        b.setTextColor(palette.highlight);b.setAllCaps(false);b.setTextSize(16);
        b.setPadding(0,0,0,0);b.setMinWidth(0);b.setMinimumWidth(0);b.setMinHeight(0);b.setMinimumHeight(0);
        GradientDrawable bg=new GradientDrawable();bg.setColor(palette.card);bg.setCornerRadius(page.dp(9));b.setBackground(bg);
        b.setOnClickListener(v->{page.keyFeedback(v);click.run();});
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(MATCH_PARENT,0,1);
        int gap=page.dp(2);params.setMargins(gap,gap,gap,gap);
        column.addView(b,params);
        return b;
    }
    private void symbols(){
        shifted=!shifted;
        deck.reset();deck.symbols(shifted);update();
    }
    private void toggle(boolean show){
        deck.reset();deck.symbols(false);
        typing=show;detail=show;shifted=false;
        deck.setVisibility(show?VISIBLE:GONE);
        update();
    }
    private void update(){
        zoom.setText(detail?"1×":"2×");
        symbols.setText(shifted?"ABC":"#+=");
        symbols.setVisibility(typing?VISIBLE:GONE);
        keyboard.setText(typing?"⌄":"⌨");
        keyboard.setTextSize(22);
        desktop.invalidate();
    }
    void start(){
        bar.setVisibility(GONE);setVisibility(VISIBLE);
        deck.keyboardOnly(true);toggle(false);
    }
    boolean collapse(){
        if(!typing||getVisibility()!=VISIBLE)return false;
        toggle(false);return true;
    }
    void stop(){
        if(getVisibility()!=VISIBLE)return;
        desktop.image=null;
        typing=false;
        setVisibility(GONE);bar.setVisibility(VISIBLE);
        deck.keyboardOnly(false);deck.setVisibility(VISIBLE);
    }
    boolean hasFrame(){return desktop.image!=null;}
    void present(Bitmap frame,int x,int y){
        desktop.image=frame;desktop.x=x;desktop.y=y;
        desktop.invalidate();
    }
    static RectF destination(int w,int h,int bw,int bh,int x,int y,boolean typing,boolean detail){
        float fit=Math.min((float)w/bw,(float)h/bh);
        float scale=detail?(typing?Math.max(fit,(float)w/bw):fit*2):fit;
        float width=bw*scale,height=bh*scale;
        float left=width<=w?(w-width)/2:Math.max(w-width,Math.min(0,w/2f-x*scale));
        float top=height<=h?(h-height)/2:Math.max(h-height,Math.min(0,h/2f-y*scale));
        return new RectF(left,top,left+width,top+height);
    }
    private final class Desktop extends View {
        private final Paint draw=new Paint(Paint.FILTER_BITMAP_FLAG);
        private Bitmap image;
        private int x,y;
        Desktop(){
            super(page);setBackgroundColor(Color.BLACK);
            setContentDescription(page.getString(R.string.mirror_title));
            draw.setTextSize(page.dp(15));draw.setTextAlign(Paint.Align.CENTER);draw.setColor(palette.mute);
        }
        @Override protected void onDraw(Canvas canvas){
            if(image==null){
                canvas.drawText(page.getString(R.string.bt_wait),getWidth()/2f,getHeight()/2f,draw);
                return;
            }
            RectF target=destination(getWidth(),getHeight(),image.getWidth(),image.getHeight(),x,y,typing,detail);
            canvas.drawBitmap(image,null,target,draw);
        }
        @SuppressLint("ClickableViewAccessibility")
        @Override public boolean onTouchEvent(MotionEvent event){return image!=null&&deck.pointer(event);}
    }
}
