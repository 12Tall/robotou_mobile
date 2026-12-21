package io.github.robotou.ssh;

/** All dimensions refer to source pixels, even when the first bitmap is sampled. */
final class ImageViewport {
    final int width,height;
    int screenWidth,screenHeight;
    float scale,fit,left,top;
    ImageViewport(int w,int h){width=w;height=h;}

    void resize(int w,int h){
        if(w<=0||h<=0)return;
        screenWidth=w;screenHeight=h;
        scale=fit=Math.min(1,Math.min((float)w/width,(float)h/height));
        left=top=0;
        move(0,0);
    }
    void toggle(float cx,float cy){
        zoom(scale>fit?fit:fit<1?1:2.5f,cx,cy);
    }
    void zoom(float factor,float cx,float cy){
        if(scale<=0)return;
        float next=Math.max(fit,Math.min(8,factor));
        left=cx+(left-cx)*next/scale;
        top=cy+(top-cy)*next/scale;
        scale=next;
        move(0,0);
    }
    private static float clamp(float pos,float spare){
        return spare>0?spare/2:Math.max(spare,Math.min(0,pos));
    }
    void move(float dx,float dy){
        left=clamp(left+dx,screenWidth-width*scale);
        top=clamp(top+dy,screenHeight-height*scale);
    }

    record Region(int x,int y,int right,int bottom,int sample){}
    Region region(){
        if(scale<=0)return null;
        int x=Math.max(0,(int)Math.floor(-left/scale));
        int y=Math.max(0,(int)Math.floor(-top/scale));
        int r=Math.min(width,(int)Math.ceil((screenWidth-left)/scale));
        int b=Math.min(height,(int)Math.ceil((screenHeight-top)/scale));
        if(r<=x||b<=y)return null;
        int s=1;
        // Keep at least one sample per display pixel unless this would exceed 16 MiB ARGB.
        while(s*2*scale<=1 || (long)((r-x+s-1)/s)*((b-y+s-1)/s)>4_000_000 ||
                Math.max(r-x,b-y)>4096*s)s*=2;
        return new Region(x,y,r,b,s);
    }
}
