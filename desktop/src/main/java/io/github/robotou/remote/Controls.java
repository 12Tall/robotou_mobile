package io.github.robotou.remote;

import java.awt.*;
import java.awt.event.InputEvent;
import java.io.IOException;
import java.util.LinkedHashSet;
import java.util.Set;
import static java.awt.event.KeyEvent.*;

/** Translate the same two bounded HID reports as the Bluetooth keyboard and mouse. */
final class Controls implements AutoCloseable {
    interface Sink {
        void key(int code,boolean down);
        void mouse(int mask,boolean down);
        void move(int dx,int dy,int wheel);
        boolean caps();
    }
    static Sink localDesktop() throws AWTException {
        Robot robot=new Robot();
        return new Sink(){
            public void key(int code,boolean down){
                if(down)robot.keyPress(code);else robot.keyRelease(code);
            }
            public void mouse(int mask,boolean down){
                if(down)robot.mousePress(mask);else robot.mouseRelease(mask);
            }
            public void move(int dx,int dy,int wheel){
                if(dx!=0||dy!=0){
                    Point p=MouseInfo.getPointerInfo().getLocation();
                    robot.mouseMove(p.x+dx,p.y+dy);
                }
                if(wheel!=0)robot.mouseWheel(-wheel);
            }
            public boolean caps(){
                try{return Toolkit.getDefaultToolkit().getLockingKeyState(VK_CAPS_LOCK);}
                catch(UnsupportedOperationException ignored){return false;}
            }
        };
    }

    private static final int META=System.getProperty("os.name").startsWith("Mac")?VK_META:VK_WINDOWS;
    private static final int[] MODS={VK_CONTROL,VK_SHIFT,VK_ALT,META};
    private static final int[] MOUSE={InputEvent.BUTTON1_DOWN_MASK,InputEvent.BUTTON3_DOWN_MASK,InputEvent.BUTTON2_DOWN_MASK};
    private static final int[] PUNCT={VK_ENTER,VK_ESCAPE,VK_BACK_SPACE,VK_TAB,VK_SPACE,VK_MINUS,VK_EQUALS,
            VK_OPEN_BRACKET,VK_CLOSE_BRACKET,VK_BACK_SLASH,0,VK_SEMICOLON,VK_QUOTE,VK_BACK_QUOTE,
            VK_COMMA,VK_PERIOD,VK_SLASH,VK_CAPS_LOCK};
    private static final int[] SPECIAL={VK_PRINTSCREEN,VK_SCROLL_LOCK,VK_PAUSE,VK_INSERT,VK_HOME,VK_PAGE_UP,
            VK_DELETE,VK_END,VK_PAGE_DOWN,VK_RIGHT,VK_LEFT,VK_DOWN,VK_UP,VK_NUM_LOCK,
            VK_DIVIDE,VK_MULTIPLY,VK_SUBTRACT,VK_ADD,VK_ENTER};
    static int code(int usage){
        if(usage>=4&&usage<=29)return VK_A+usage-4;
        if(usage>=30&&usage<=39)return VK_0+(usage-29)%10;
        if(usage>=40&&usage<=57)return PUNCT[usage-40];
        if(usage>=58&&usage<=69)return VK_F1+usage-58;
        if(usage>=70&&usage<=88)return SPECIAL[usage-70];
        if(usage>=89&&usage<=98)return VK_NUMPAD0+(usage-88)%10;
        return usage==99?VK_DECIMAL:usage==101?VK_CONTEXT_MENU:0;
    }
    private final Sink sink;
    private final Set<Integer> held=new LinkedHashSet<>();
    private int buttons;
    Controls(Sink sink){this.sink=sink;}
    void keyboard(byte[] report) throws IOException {
        if(report.length!=8||report[1]!=0)throw new IOException("Keyboard report");
        Set<Integer> next=new LinkedHashSet<>();
        for(int i=0;i<8;i++)if((report[0]&(1<<i))!=0)next.add(MODS[i%4]);
        for(int i=2;i<8;i++){
            if(report[i]==0)continue;
            int key=code(report[i]&255);
            if(key==0)throw new IOException("Key usage");
            next.add(key);
        }
        Integer[] before=held.toArray(Integer[]::new);
        for(int i=before.length-1;i>=0;i--)if(!next.contains(before[i])){
            sink.key(before[i],false);
            held.remove(before[i]);
        }
        for(int key:next)if(held.add(key)){
            try{sink.key(key,true);}catch(IllegalArgumentException unsupported){held.remove(key);}
        }
    }
    void mouse(byte[] report) throws IOException {
        if(report.length!=4||(report[0]&~7)!=0)throw new IOException("Mouse report");
        for(int i=0;i<3;i++){
            int bit=1<<i;
            if(((buttons^report[0])&bit)==0)continue;
            sink.mouse(MOUSE[i],(report[0]&bit)!=0);
            buttons^=bit;
        }
        sink.move(report[1],report[2],report[3]);
    }
    boolean caps(){return sink.caps();}
    @Override public void close(){
        for(int i=0;i<3;i++)if((buttons&(1<<i))!=0){
            try{sink.mouse(MOUSE[i],false);}catch(RuntimeException ignored){}
        }
        buttons=0;
        for(int key:held)try{sink.key(key,false);}catch(RuntimeException ignored){}
        held.clear();
    }
}
