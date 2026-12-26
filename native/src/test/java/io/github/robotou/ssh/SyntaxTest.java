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
                COMMENT,"/*\n return 1\n*/",KEYWORD,"if",KEYWORD,"return",STRING,"\"// \\\"\"",COMMENT,"// end");
        expect(PYTHON,"def f():\n  \"\"\"#\n🙂\"\"\"\n  return True # 注释",
                KEYWORD,"def",STRING,"\"\"\"#\n🙂\"\"\"",KEYWORD,"return",VALUE,"True",COMMENT,"# 注释");
        expect(SHELL,"echo '#x' ${x} # y",KEYWORD,"echo",STRING,"'#x'",VALUE,"${x}",COMMENT,"# y");
        expect(JS,"const x = /* unfinished",KEYWORD,"const",COMMENT,"/* unfinished");
        expect(SQL,"SELECT * from x where a = 45 --b",KEYWORD,"SELECT",KEYWORD,"from",KEYWORD,"where",VALUE,"45",COMMENT,"--b");
    }
    @Test public void documents(){
        expect(JSON,"{\"网址\" : \"https://x\", \"ok\":false}",KEY,"\"网址\"",STRING,"\"https://x\"",KEY,"\"ok\"",VALUE,"false");
        expect(CONFIG,"a-b: 24 # test\nUSER='foo'",KEY,"a-b",VALUE,"24",COMMENT,"# test",KEY,"USER",STRING,"'foo'");
        expect(XML,"<a href='x'>123</a><!--x-->",KEYWORD,"<a",KEY,"href",STRING,"'x'",KEYWORD,">",KEYWORD,"</a",KEYWORD,">",COMMENT,"<!--x-->");
        expect(MARKDOWN,"# Title\n`code`",KEYWORD,"# Title",STRING,"`code`");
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
