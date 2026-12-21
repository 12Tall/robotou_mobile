package io.github.robotou.ssh;

import com.termux.view.PreviewTarget;
import java.io.*;
import java.net.*;
import java.util.*;
import org.junit.Test;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.Assert.*;

public class PreviewTest {
    @Test public void markdownPunctuationAndQuotedPaths(){
        String url="https://example.org/docs/a_(b)?size=3&k=v#part";
        String line="查看 [文档]("+url+")。 见 \"/图表/五月 记录.png\"，或 ~/notes.md";
        assertEquals(url,PreviewTarget.at(line,line.indexOf("example")));
        assertEquals(url,PreviewTarget.at(line,line.indexOf("#part")));
        assertNull(PreviewTarget.at(line,line.indexOf(")。")));
        assertEquals("/图表/五月 记录.png",PreviewTarget.at(line,line.indexOf("记录")));
        assertEquals(List.of(url,"/图表/五月 记录.png","~/notes.md"),PreviewTarget.recent(line));
        assertEquals(List.of("/tmp/a.jpg"),PreviewTarget.recent("图像 `/tmp/a.jpg`"));
    }
    @Test public void cliLabelsFilesAndRelativePaths(){
        assertEquals(List.of("https://example.org/a.png","[Image #8]","/tmp/a b.jpg"),
                PreviewTarget.recent("\"see https://example.org/a.png\" \"output [Image #8]\" {\"path\":\"/tmp/a b.jpg\"}"));
        String line="读取 [Image #1] 和 [Image #12]，Read(/tmp/snap.png:21:8) 图 ![x](assets/panel.png)";
        assertEquals("[Image #1]",PreviewTarget.at(line,line.indexOf("#1")));
        assertEquals(List.of("[Image #1]","[Image #12]","/tmp/snap.png","assets/panel.png"),PreviewTarget.recent(line));
        assertEquals(List.of("./shot.jpg","plot.webp","/a dir/x.png"),PreviewTarget.recent("./shot.jpg plot.webp file:///a%20dir/x.png"));
        assertEquals("/图 表/1.jpg",PreviewTarget.hyperlink("file://localhost/%E5%9B%BE%20表/1.jpg"));
        assertEquals("/tmp/图.png",PreviewTarget.hyperlink("file:///tmp/图.png#L10"));
        for(String value:List.of("file://other/x.png","file://a@localhost/x.png","file:///tmp/%00x.png",
                "file:///tmp/%0ax.png","file:///tmp/../secret.jpg","file:///etc/passwd","file:////evil/x.png",
                "content://docs/a.jpg","javascript:alert(1)","file:///a.png?q=1")){
            assertNull(value,PreviewTarget.hyperlink(value));
            assertFalse(PreviewTarget.web(value));
        }
    }
    @Test public void recentVisibleLinksAreBounded(){
        String url="https://example.org";
        assertEquals(List.of(url,"/tmp/foo.txt"),PreviewTarget.recent(url+"\n/tmp/foo.txt\n"+url));
        StringBuilder many=new StringBuilder();
        for(int i=0;i<100;i++)many.append(url).append('/').append(i).append('\n');
        assertEquals(50,PreviewTarget.recent(many.toString()).size());
        assertEquals(url+"/99",PreviewTarget.recent(many.toString()).get(0));
        for(String bad:List.of("ssh://example.org","file:///etc/passwd","javascript:alert(1)",
                "https://a:b@example.org/","https://example.org\\foo","https://a.invalid/\u202eexe",
                "data:image/png,123","http://","https://example.org/"+"x".repeat(5000))){
            assertFalse(PreviewTarget.web(bad));
            assertTrue(bad,PreviewTarget.recent(bad).isEmpty());
        }
    }
    @Test public void boundedStreamsAndPlainText() throws Exception {
        byte[] sample="中文 first".getBytes(UTF_8);
        assertEquals("中文 first",PreviewContent.text(PreviewContent.read(new ByteArrayInputStream(sample),sample.length,false)));
        assertEquals(3,PreviewContent.read(new ByteArrayInputStream(sample),3,true).length);
        assertThrows(PreviewContent.TooLarge.class,()->PreviewContent.read(new ByteArrayInputStream(sample),3,false));
        assertThrows(IOException.class,()->PreviewContent.text(new byte[]{1,0,3}));
        assertThrows(IOException.class,()->PreviewContent.text(new byte[]{(byte)0xff}));
        assertThrows(PreviewContent.TooLarge.class,()->PreviewContent.text(new byte[PreviewContent.TEXT_LIMIT+1]));
    }
    @Test public void plainPageTitle() throws Exception {
        assertEquals("Hello & 世界",PreviewContent.title("<html><TITLE> Hello\n &amp; 世界 </TITLE><script>bad()</script>".getBytes(UTF_8)));
        assertEquals("Docs\n\nRead me",PreviewContent.title(("<meta property='og:title' content='Docs'>"+
                "<meta content=\"Read me\" name=\"description\">").getBytes(UTF_8)));
        assertThrows(IOException.class,()->PreviewContent.title("<body>no title</body>".getBytes(UTF_8)));
    }
    private static HttpURLConnection response(String url,int status,String type,byte[] body) throws Exception {
        return new HttpURLConnection(new URL(url)){
            public boolean usingProxy(){return false;}
            public void connect(){fail("unexpected network");}
            public void disconnect(){}
            public int getResponseCode(){assertFalse(getInstanceFollowRedirects());assertFalse(getUseCaches());return status;}
            public String getHeaderField(String name){return status==302?"/new":"http://example.org/unsafe";}
            public String getContentType(){return type;}
            public long getContentLengthLong(){return body.length;}
            public InputStream getInputStream(){assertEquals(200,status);return new ByteArrayInputStream(body);}
        };
    }
    @Test public void webPreviewUsesOnlyChosenHttpsResource() throws Exception {
        String url="https://example.org/page";
        byte[] html="<title>Test page</title><img src='https://other.invalid/sample'>".getBytes(UTF_8);
        PreviewContent page=PreviewContent.fetch(response(url,200,"text/html; charset=UTF-8",html));
        assertEquals("Test page",page.title);
        assertNull(page.bytes);
        byte[] image={1,2,3};
        assertArrayEquals(image,PreviewContent.fetch(response(url,200,"image/png",image)).bytes);
        assertEquals("https://example.org/new",assertThrows(PreviewContent.Redirect.class,
                ()->PreviewContent.fetch(response(url,302,"text/html",html))).target);
        assertEquals(IOException.class,assertThrows(IOException.class,
                ()->PreviewContent.fetch(response(url,307,"text/html",html))).getClass());
        assertThrows(IOException.class,()->PreviewContent.fetch(response("http://example.org",200,"text/html",html)));
        assertThrows(PreviewContent.TooLarge.class,()->PreviewContent.fetch(response(url,200,"image/jpeg",new byte[PreviewContent.LIMIT+1])));
    }
}
