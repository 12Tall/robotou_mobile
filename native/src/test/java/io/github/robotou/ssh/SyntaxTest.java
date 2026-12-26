package io.github.robotou.ssh;

import java.io.IOException;
import java.util.List;
import org.junit.Test;
import static io.github.robotou.ssh.Syntax.*;
import static io.github.robotou.ssh.Syntax.Kind.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.Assert.*;

public class SyntaxTest {
    @Test public void filenamesAndInterpreter(){
        assertEquals(PYTHON,detect("/tmp/lib/test.PY",""));
        assertEquals(JS,detect("file.tsx",""));
        assertEquals(SHELL,detect(".bashrc",""));
        assertEquals(CONFIG,detect("/tmp/.env.production",""));
        assertEquals(PLAIN,detect("/tmp/a.py/notes","echo 1"));
        assertEquals(PYTHON,detect("run","#!/usr/bin/env python3.11 -u\n"));
        assertEquals(SHELL,detect("run","#!/bin/bash -e\n"));
        assertEquals(JS,detect("run","#!/usr/bin/env node\n"));
        assertEquals(PLAIN,detect("readme.txt","#! /bin/fish\n/bin/bash"));
        assertTrue(PLAIN.scan("class X {}").isEmpty());
    }
    private void expect(Syntax mode,String source,Object... items){
        List<Token> tokens=mode.scan(source);
        assertEquals(tokens.toString(),items.length/2,tokens.size());
        int previous=0;
        for(int i=0;i<tokens.size();i++){
            Token t=tokens.get(i);
            assertTrue(t.start()>=previous);
            assertEquals(items[i*2],t.kind());
            assertEquals(items[i*2+1],source.substring(t.start(),t.end()));
            previous=t.end();
        }
    }
    @Test public void commentAndStringBoundaries(){
        expect(JAVA,"/*\n return 1\n*/ if (x) return \"// \\\"\"; // end",
                COMMENT,"/*\n return 1\n*/",KEYWORD,"if",VARIABLE,"x",KEYWORD,"return",STRING,"\"// \\\"\"",COMMENT,"// end");
        expect(PYTHON,"def f():\n  \"\"\"#\n🙂\"\"\"\n  return True # 注释",
                KEYWORD,"def",FUNCTION,"f",STRING,"\"\"\"#\n🙂\"\"\"",KEYWORD,"return",LITERAL,"True",COMMENT,"# 注释");
        expect(SHELL,"echo '#x' ${x} # y",KEYWORD,"echo",STRING,"'#x'",VARIABLE,"${x}",COMMENT,"# y");
        expect(JS,"const x = /* unfinished",KEYWORD,"const",VARIABLE,"x",OPERATOR,"=",COMMENT,"/* unfinished");
        expect(SQL,"SELECT * from x where a = 45 --b",KEYWORD,"SELECT",OPERATOR,"*",KEYWORD,"from",KEYWORD,"where",OPERATOR,"=",NUMBER,"45",COMMENT,"--b");
    }
    @Test public void documents(){
        expect(JSON,"{\"网址\" : \"https://x\", \"ok\":false}",OPERATOR,"{",KEY,"\"网址\"",STRING,"\"https://x\"",KEY,"\"ok\"",LITERAL,"false",OPERATOR,"}");
        expect(CONFIG,"a-b: 24 # test\nUSER='foo'",KEY,"a-b",NUMBER,"24",COMMENT,"# test",KEY,"USER",STRING,"'foo'");
        expect(XML,"<a href='x'>123</a><!--x-->",KEYWORD,"<a",KEY,"href",STRING,"'x'",KEYWORD,">",KEYWORD,"</a",KEYWORD,">",COMMENT,"<!--x-->");
        expect(MARKDOWN,"# Title\n`code`",KEYWORD,"# Title",STRING,"`code`");
    }
    @Test public void codeColors(){
        expect(PYTHON,"def scale(x: float): return x * 2 if x else None",
                KEYWORD,"def",FUNCTION,"scale",VARIABLE,"x",TYPE,"float",KEYWORD,"return",
                VARIABLE,"x",OPERATOR,"*",NUMBER,"2",KEYWORD,"if",VARIABLE,"x",KEYWORD,"else",LITERAL,"None");
        expect(JAVA,"int n = Widget.size() + item.count; // f()",
                TYPE,"int",VARIABLE,"n",OPERATOR,"=",TYPE,"Widget",FUNCTION,"size",OPERATOR,"+",
                VARIABLE,"item",KEY,"count",COMMENT,"// f()");
        expect(JS,"const ok=/* test */ready() && true",
                KEYWORD,"const",VARIABLE,"ok",OPERATOR,"=",COMMENT,"/* test */",
                FUNCTION,"ready",OPERATOR,"&&",LITERAL,"true");
        expect(SHELL,"n=12; echo $n",VARIABLE,"n",OPERATOR,"=",NUMBER,"12",KEYWORD,"echo",VARIABLE,"$n");
        expect(JSON,"[true,0,null]",OPERATOR,"[",LITERAL,"true",NUMBER,"0",LITERAL,"null",OPERATOR,"]");
    }
    @Test public void distinctReadableColors(){
        for(Palette theme:Palette.values())for(EditorColors scheme:EditorColors.values()){
            var used=new java.util.HashSet<Integer>();
            for(Kind kind:Kind.values()){
                int foreground=scheme.color(kind,theme);
                String label=theme+" "+scheme+" "+kind;
                assertTrue(label,used.add(foreground));
                double fg=luminance(foreground),bg=luminance(theme.bg);
                double contrast=(Math.max(fg,bg)+0.05)/(Math.min(fg,bg)+0.05);
                assertTrue(label+" contrast "+contrast,contrast>=4.5);
            }
        }
    }
    private static double luminance(int color){
        return 0.2126*linear(color>>16)+0.7152*linear(color>>8)+0.0722*linear(color);
    }
    private static double linear(int channel){
        double c=(channel&255)/255.0;
        return c<=0.04045?c/12.92:Math.pow((c+0.055)/1.055,2.4);
    }
    @Test public void denseAndUnfinishedInput(){
        String dense="1,".repeat(65536);
        assertEquals(65536,JSON.scan(dense).size());
        String longString="\""+"x".repeat(131071);
        expect(JSON,longString,STRING,longString);
        for(Syntax syntax:Syntax.values()){
            String truncated="\"\\\n#\n<!--\n/*\n```\n<\n😀\n${";
            for(int i=1;i<=truncated.length();i++){
                int end=0;
                for(Token t:syntax.scan(truncated.substring(0,i))){
                    assertTrue(t.start()>=end&&t.end()>t.start()&&t.end()<=i);
                    end=t.end();
                }
            }
        }
    }
    @Test public void sharedEncoding()throws Exception{
        byte[] original="\ufeff一\r\n二".getBytes(UTF_8);
        TextDocument doc=new TextDocument("test.txt",original);
        assertEquals("一\n二",doc.text);
        assertArrayEquals(original,doc.encode(doc.text));
        assertArrayEquals("\ufeffa\r\nb\r\n".getBytes(UTF_8),doc.encode("a\nb\n"));
        assertThrows(IOException.class,()->new TextDocument("test",new byte[]{(byte)0xff}));
        assertThrows(IOException.class,()->new TextDocument("test",new byte[]{0}));
        assertThrows(IOException.class,()->new TextDocument("test","a\r\nb\n".getBytes(UTF_8)));
        assertThrows(IOException.class,()->doc.encode("字".repeat(45000)));
        assertThrows(IOException.class,()->doc.encode("\ud800"));
        assertArrayEquals(new byte[0],new TextDocument("test",new byte[0]).encode(""));
    }
}
