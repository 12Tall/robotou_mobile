package io.github.robotou.remote;

import java.awt.*;
import java.awt.image.BufferedImage;

/** Deterministic synthetic desktop for emulator layout checks. No desktop access. */
final class DemoDisplay implements DesktopFrames.Source {
    volatile int count;
    private final BufferedImage image=new BufferedImage(1280,720,BufferedImage.TYPE_INT_RGB);
    private static void fill(Graphics2D g,int rgb,int x,int y,int w,int h){
        g.setColor(new Color(rgb));g.fillRect(x,y,w,h);
    }
    private static void label(Graphics2D g,int rgb,int x,int y,String value){
        g.setColor(new Color(rgb));g.drawString(value,x,y);
    }
    @Override public DesktopFrames.Frame capture() throws Exception {
        count++;
        Graphics2D g=image.createGraphics();
        try{
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            fill(g,0x101a25,0,0,1280,720);
            fill(g,0x243244,0,0,1280,54);
            fill(g,0x172534,0,54,261,628);
            fill(g,0x183948,0,682,1280,38);
            g.setFont(new Font("SansSerif",Font.BOLD,23));
            label(g,0x7de1bf,25,35,"robotou");
            label(g,0xe4edf4,479,35,"Workspace   /   demo");
            label(g,0x9abbcc,1092,35,"Screen  1");
            g.setFont(new Font("SansSerif",Font.PLAIN,23));
            label(g,0x91aec6,22,108,"EXPLORER");
            fill(g,0x274754,12,146,237,49);
            label(g,0x7de1bf,29,180,">_   Terminal");
            label(g,0xb7c8d8,32,241,"/     src");
            label(g,0xb7c8d8,32,300,"/     docs");
            label(g,0xb7c8d8,32,359,"      README.md");
            String[] lines={"$ ls","  docs   src   tests   README.md","","$ ./build.sh","  Compiling workspace…","  All checks passed.","","$ "};
            g.setFont(new Font("Monospaced",Font.PLAIN,30));
            for(int i=0;i<lines.length;i++)
                label(g,i==5?0x7de1bf:i==4?0xffb678:0xdbe7f2,309,144+i*54,lines[i]);
            if(count%12<7)fill(g,0x7de1bf,346,494,16,34);
            g.setFont(new Font("SansSerif",Font.PLAIN,21));
            label(g,0xa6efd8,23,709,"main    /    demo");
            label(g,0xaae1ed,1012,709,"UTF-8     ·     Shell");
        }finally{g.dispose();}
        return DesktopFrames.encode(image,new Point(518,508));
    }
}
