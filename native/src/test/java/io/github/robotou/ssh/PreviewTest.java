package io.github.robotou.ssh;

import java.io.*;
import org.junit.Test;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.Assert.*;

public class PreviewTest {
    @Test public void boundedStreamsAndPlainText() throws Exception {
        byte[] sample="中文 first".getBytes(UTF_8);
        assertEquals("中文 first",PreviewContent.text(PreviewContent.read(new ByteArrayInputStream(sample),sample.length,false)));
        assertEquals(3,PreviewContent.read(new ByteArrayInputStream(sample),3,true).length);
        assertThrows(PreviewContent.TooLarge.class,()->PreviewContent.read(new ByteArrayInputStream(sample),3,false));
        assertThrows(IOException.class,()->PreviewContent.text(new byte[]{1,0,3}));
        assertThrows(IOException.class,()->PreviewContent.text(new byte[]{(byte)0xff}));
        assertThrows(PreviewContent.TooLarge.class,()->PreviewContent.text(new byte[PreviewContent.TEXT_LIMIT+1]));
    }
    @Test public void richTextIsInertAndReadable()throws Exception{
        String html=PreviewContent.markup(PreviewContent.Kind.HTML,
                "<h1 onclick='foo()'>标题</h1><script>bad()</script><iframe src='https://a.co'></iframe>"
                +"<a href='file:///private'>text</a><img src='https://a.co' alt='chart'>");
        assertTrue(html.contains("<h1>标题</h1>"));
        assertTrue(html.contains("text")&&html.contains("chart"));
        for(String unwanted:new String[]{"onclick","script","bad()","https:","file:","<img","href"})
            assertFalse(html,html.contains(unwanted));
        String md=PreviewContent.markup(PreviewContent.Kind.MARKDOWN,"# title\n\n**bold** and `code`");
        assertTrue(md,md.contains("<h1>title</h1>")&&md.contains("<strong>bold</strong>")&&md.contains("<tt>code</tt>"));
    }
    @Test public void fileKindsUseTheFinalExtension(){
        assertEquals(PreviewContent.Kind.PDF,PreviewContent.kind("/a/A.PDF"));
        assertEquals(PreviewContent.Kind.MARKDOWN,PreviewContent.kind("/a/x.Markdown"));
        assertEquals(PreviewContent.Kind.HTML,PreviewContent.kind("/a/path.htm"));
        assertEquals(PreviewContent.Kind.AUDIO,PreviewContent.kind("/a/音频.FLAC"));
        assertEquals(PreviewContent.Kind.VIDEO,PreviewContent.kind("/a/movie.mp4"));
        assertEquals(PreviewContent.Kind.BASIC,PreviewContent.kind("/a/file.ts"));
        assertEquals(PreviewContent.Kind.BASIC,PreviewContent.kind("/a/file.mp4.txt"));
    }
}
