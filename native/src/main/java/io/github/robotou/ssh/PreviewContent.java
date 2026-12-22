package io.github.robotou.ssh;

import java.io.*;
import java.util.Locale;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.html.HtmlRenderer;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.safety.Safelist;

/** Remote files only. Determine the viewer without ever resolving a URL. */
final class PreviewContent {
    static final int LIMIT=6*1024*1024;
    static final int TEXT_LIMIT=128*1024;
    static final int DOCUMENT_LIMIT=64*1024*1024;
    static final int MEDIA_LIMIT=256*1024*1024;
    static final class TooLarge extends IOException {}
    enum Kind { BASIC, HTML, MARKDOWN, PDF, AUDIO, VIDEO }
    static Kind kind(String path){
        return switch(path.substring(path.lastIndexOf('.')+1).toLowerCase(Locale.ROOT)){
            case "html","htm","xhtml" -> Kind.HTML;
            case "md","markdown","mdown" -> Kind.MARKDOWN;
            case "pdf" -> Kind.PDF;
            case "mp3","m4a","aac","ogg","oga","opus","flac","wav","amr" -> Kind.AUDIO;
            case "mp4","m4v","webm","mkv","3gp","mov","avi" -> Kind.VIDEO;
            default -> Kind.BASIC;
        };
    }

    // The resulting markup is used by Android Html.fromHtml, never a browser.
    // Keep only layout tags, without attributes, links or embedded resources.
    static String markup(Kind kind,String source)throws IOException{
        try{
            if(kind==Kind.MARKDOWN)
                source=HtmlRenderer.builder().escapeHtml(true).build().render(Parser.builder().build().parse(source));
            Document doc=Jsoup.parse(source);
            doc.outputSettings().prettyPrint(false);
            doc.select("script,style,template,iframe,object,svg,form,noscript").remove();
            for(Element image:doc.select("img"))image.replaceWith(new org.jsoup.nodes.TextNode(image.attr("alt")));
            for(Element row:doc.select("tr"))row.after("<br>");
            for(Element cell:doc.select("td,th"))cell.after(" &nbsp; ");
            for(Element item:doc.select("ol > li")){
                item.prependText((item.elementSiblingIndex()+1)+". ");
                item.tagName("p");
            }
            for(Element code:doc.select("pre")){
                code.text(code.wholeText().replace(' ','\u00a0')).tagName("tt");
                code.html(code.html().replace("\n","<br>"));
                code.before("<br>").after("<br>");
            }
            doc.select("code").tagName("tt");
            return Jsoup.clean(doc.body().html(),"",new Safelist().addTags("p","div","br","b","strong","i",
                    "em","u","s","del","sub","sup","tt","h1","h2","h3","h4","h5","h6","ul","li","blockquote"),
                    doc.outputSettings());
        }catch(StackOverflowError tooDeep){throw new TooLarge();}
    }
    static byte[] read(InputStream in,int limit,boolean prefix) throws IOException {
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        byte[] block=new byte[16384];
        while(out.size()<limit){
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
            int n=in.read(block,0,Math.min(block.length,limit-out.size()));
            if(n<0)return out.toByteArray();
            out.write(block,0,n);
        }
        if(!prefix&&in.read()!=-1)throw new TooLarge();
        return out.toByteArray();
    }
    static String text(byte[] data) throws IOException {
        if(data.length>TEXT_LIMIT)throw new TooLarge();
        String value=StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(data)).toString();
        if(value.isEmpty()||value.codePoints().anyMatch(c->Character.isISOControl(c)&&c!='\t'&&c!='\n'&&c!='\r'))
            throw new IOException();
        return value;
    }
}
