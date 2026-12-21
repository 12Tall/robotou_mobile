package com.termux.view;

import com.termux.terminal.TerminalBuffer;
import com.termux.terminal.WcWidth;
import org.junit.Test;
import static org.junit.Assert.*;

public class TerminalSelectionTest {
    private final TerminalBuffer screen=new TerminalBuffer(12,6,3);

    private void write(int row,String text){
        int x=0;
        for(int cp:text.codePoints().toArray()){
            int width=WcWidth.width(cp);
            screen.setChar(width==0?x-1:x,row,cp,0L);
            x+=width;
        }
    }
    @Test public void wordAndWideEndpoints(){
        write(0,"a 中文 e\u0301.txt");
        TerminalSelection range=new TerminalSelection(screen,12,3,3,0);
        assertEquals("中文",range.text());
        assertEquals(2,range.firstColumn());
        assertEquals(5,range.lastColumn());
        range.startAt(3,0);range.extend(4,0);
        assertEquals("中文",range.text());
        range.grab(false);range.extend(2,0);
        assertEquals("中",range.text());
        assertEquals("e\u0301.txt",new TerminalSelection(screen,12,3,7,0).text());
        assertEquals("",new TerminalSelection(screen,12,3,1,0).text());
    }
    @Test public void reverseDragAcrossWrapAndHardBreak(){
        write(0,"pre abcdefgh");screen.setLineWrap(0);
        write(1,"ij");write(2,"last line");
        TerminalSelection range=new TerminalSelection(screen,12,3,1,2);
        range.grab(true);range.extend(4,0);
        assertEquals("abcdefghij\nlast",range.text());
        range.grab(false);range.extend(1,1);
        assertEquals("abcdefghij",range.text());
    }
    @Test public void frozenHistorySurvivesRedrawAndEviction(){
        write(0,"first line");
        screen.scrollDownOneLine(0,3,0L);
        write(0,"build 123");
        TerminalSelection range=new TerminalSelection(screen,12,3,8,0);
        write(0,"build 456");
        assertEquals("123",range.text());
        for(int i=0;i<8;i++)screen.scrollDownOneLine(0,3,0L);
        range.grab(true);range.extend(6,-1);
        assertEquals("line\nbuild 123",range.text());
    }
    @Test public void selectWholeWrappedTokenAndLogicalLine(){
        write(0,"go /var/log/");screen.setLineWrap(0);
        write(1,"app/file.txt");screen.setLineWrap(1);
        write(2," end");
        TerminalSelection range=new TerminalSelection(screen,12,3,1,1);
        screen.clearLineWrap(0);screen.blockSet(0,1,12,1,'x',0L);
        assertEquals("/var/log/app/file.txt",range.text());
        range.selectLines();
        assertEquals("go /var/log/app/file.txt end",range.text());
    }
    @Test public void trimSurroundingPunctuation(){
        write(0,"(https://abc");screen.setLineWrap(0);
        write(1,"/a(b)).");
        assertEquals("https://abc/a(b)",new TerminalSelection(screen,12,3,3,0).text());
        write(2,"--flag=value");
        assertEquals("--flag=value",new TerminalSelection(screen,12,3,4,2).text());
    }
}
