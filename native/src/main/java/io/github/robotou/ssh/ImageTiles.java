package io.github.robotou.ssh;

import java.io.IOException;

/** Geometry of image-preview-v1. Coordinates are derived locally, never supplied by a tile. */
final class ImageTiles {
    static final int TILE=512, MAX_PIXELS=4_000_000;
    record Box(int x,int y,int width,int height){
        int right(){return x+width;}
        int bottom(){return y+height;}
        Box intersect(Box other){
            int l=Math.max(x,other.x),t=Math.max(y,other.y);
            int r=Math.min(right(),other.right()),b=Math.min(bottom(),other.bottom());
            return l<r&&t<b?new Box(l,t,r-l,b-t):null;
        }
    }
    record Shape(Box crop,int width,int height){
        // The server anchors sampling to the full image. A crop at the last edge
        // ends on the last scaled pixel even when its source length rounded up.
        Box grid(int sourceWidth,int sourceHeight,int zoom){
            return new Box(origin(crop.x,crop.right(),sourceWidth,width,zoom),
                    origin(crop.y,crop.bottom(),sourceHeight,height,zoom),width,height);
        }
        private static int origin(int start,int end,int total,int pixels,int zoom){
            int last=Math.max(0,(total*zoom+500)/1000-pixels);
            return end==total?last:Math.min(last,(start*zoom+500)/1000);
        }
    }
    record View(int width,int height,int zoom,int cx,int cy){
        boolean canReuse(View previous,boolean original,boolean scaled){
            return previous!=null&&zoom==previous.zoom&&zoom!=0&&(zoom==1000?original:scaled);
        }
        static View fit(int width,int height){
            double factor=Math.max(1,Math.max(Math.max(width,height)/4096.,
                    Math.sqrt((double)width*height/2_000_000)));
            return new View(Math.max(1,(int)(width/factor)),Math.max(1,(int)(height/factor)),0,0,0);
        }
        static View detail(ImageViewport.Region r){
            int zoom=Math.max(1,1000/r.sample());
            int w=(r.right()-r.x()),h=(r.bottom()-r.y());
            return new View((w*zoom+999)/1000,(h*zoom+999)/1000,zoom,r.x()+w/2,r.y()+h/2);
        }
        Shape shape(int w,int h)throws IOException{
            if(w<1||h<1||w>32768||h>32768||(long)w*h>32_000_000||
                    width<1||height<1||width>4096||height>4096||(long)width*height>MAX_PIXELS||
                    zoom<0||zoom>1000)throw new IOException("Invalid image dimensions");
            double s=zoom==0?Math.min(1,Math.min((double)width/w,(double)height/h)):zoom/1000.;
            int cw=zoom==0?w:Math.min(w,(int)Math.ceil(width/s));
            int ch=zoom==0?h:Math.min(h,(int)Math.ceil(height/s));
            int x=Math.min(w-cw,Math.max(0,cx-cw/2)),y=Math.min(h-ch,Math.max(0,cy-ch/2));
            return new Shape(new Box(x,y,cw,ch),Math.max(1,Math.min(width,(int)Math.round(cw*s))),
                    Math.max(1,Math.min(height,(int)Math.round(ch*s))));
        }
    }
    interface Sink {void tile(int x,int y,int width,int height)throws IOException;}
    private static void strip(int l,int t,int r,int b,Sink sink)throws IOException{
        for(int y=t;y<b;y+=TILE)for(int x=l;x<r;x+=TILE)
            sink.tile(x,y,Math.min(r-x,TILE),Math.min(b-y,TILE));
    }
    // Top, bottom, left and right, in the same row-major order as the server.
    static void missing(Box grid,Box shared,Sink sink)throws IOException{
        int w=grid.width,h=grid.height;
        if(shared==null){strip(0,0,w,h,sink);return;}
        int x=shared.x-grid.x,y=shared.y-grid.y;
        int r=x+shared.width,b=y+shared.height;
        if(x<0||y<0||r>w||b>h||r<=x||b<=y)throw new IOException("Invalid shared region");
        strip(0,0,w,y,sink);strip(0,b,w,h,sink);
        strip(0,y,x,b,sink);strip(r,y,w,b,sink);
    }
}
