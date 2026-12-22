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
        PreviewPage page=PreviewPage.parse(PreviewContent.Kind.HTML,
                "<h1 onclick='foo()'>标题</h1><script>bad()</script><iframe src='https://a.co'></iframe>"
                +"<a href='file:///private'>text</a><img src='https://a.co' alt='chart'>","/doc/index.html");
        String html=page.html();
        assertTrue(html.contains("<h1>标题</h1>"));
        assertTrue(html.contains("text")&&html.contains("chart"));
        for(String unwanted:new String[]{"onclick","script","bad()","https://a.co","file:","<img src=","href=\"file"})
            assertFalse(html,html.contains(unwanted));
        String md=PreviewPage.parse(PreviewContent.Kind.MARKDOWN,"# title\n\n**bold** and `code`","/a.md").html();
        assertTrue(md,md.contains("<h1>title</h1>")&&md.contains("<strong>bold</strong>")&&md.contains("<code>code</code>"));
    }
    @Test public void markdownLayoutAndRawHtml()throws Exception{
        String source="\ufeff# 标题\n\n| Name | Value |\n| --- | ---: |\n| 工作区 | **你好** |\n\n"
                +"- [x] done\n- [ ] ~~pending~~\n\n```sh\n  echo '<hello>'\n```\n\n"
                +"<details><summary>info</summary><b onclick='bad()'>ok</b></details>\n";
        PreviewPage page=PreviewPage.parse(PreviewContent.Kind.MARKDOWN,source,"/work/a.md");
        String html=page.html();
        for(String expected:new String[]{"<h1>标题","<table>","<thead>","<strong>你好</strong>","☑","☐","<del>pending",
                "  echo '&lt;hello&gt;'","<details>","<summary>info","<b>ok</b>"})assertTrue(expected+" "+html,html.contains(expected));
        assertFalse(html.contains("bad()"));
        assertTrue(page.fallback().contains("工作区"));
    }
    @Test public void offlineLinksImagesAndStyles()throws Exception{
        PreviewPage page=PreviewPage.parse(PreviewContent.Kind.HTML,"""
                <head><base href="https://external/"><style>.box{color:teal}</style>
                <meta http-equiv=refresh content="0;url=https://external/"></head>
                <section class=box style="margin:1em"><a href="docs/用户%20指南.md#intro">read</a>
                <a href="https://example.org/guide">link</a><a href="javascript:bad()">bad</a>
                <img src="img/a+b.png" alt="plot"><img src="https://cdn.example.org/chart.png" alt="remote">
                <img src="../secret.png"><img src="%2fetc/passwd"><img src="file:///internal">
                <table><tr><th colspan=2>A</th></tr></table></section>
                ""","/repo/index.html");
        String html=page.html();
        assertTrue(html.contains(".box{color:teal}")&&html.contains("style=\"margin:1em\"")&&html.contains("colspan=\"2\""));
        assertTrue(html.contains("default-src 'none'"));
        for(String bad:new String[]{"external/","example.org","javascript:","secret.png","file:","<base","<img src="})
            assertFalse(bad,html.contains(bad));
        assertEquals("/repo/docs/用户 指南.md",page.lookup(PreviewPage.BASE+"1").target());
        assertTrue(page.lookup(PreviewPage.BASE+"2").external());
        assertNull(page.lookup("https://example.org/"));
        assertTrue(page.hasImages());
        java.util.List<String> paths=new java.util.ArrayList<>();
        page.loadImages(path->{paths.add(path);return "data:image/png;base64,AAAA";});
        assertEquals(java.util.List.of("/repo/img/a+b.png"),paths);
        assertTrue(page.html().contains("<img src=\"data:image/png;base64,AAAA\""));
        assertFalse(page.hasImages());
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
