package io.github.robotou.ssh;

import java.io.IOException;
import java.net.URI;
import java.util.*;
import org.commonmark.Extension;
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension;
import org.commonmark.ext.gfm.tables.TablesExtension;
import org.commonmark.ext.task.list.items.TaskListItemsExtension;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.html.HtmlRenderer;
import org.jsoup.Jsoup;
import org.jsoup.nodes.*;
import org.jsoup.safety.Cleaner;
import org.jsoup.safety.Safelist;

/** Offline document. Only app-generated link identifiers reach the viewer. */
final class PreviewPage {
    static final String BASE="https://preview.invalid/";
    private static final List<Extension> EXTENSIONS=Arrays.asList(TablesExtension.create(),
            StrikethroughExtension.create(),TaskListItemsExtension.create());
    private static final Safelist ALLOWED=new Safelist()
            .addTags(("article section header footer main nav aside div span p br hr h1 h2 h3 h4 h5 h6 "+
                    "b strong i em u s del ins sub sup small mark abbr kbd samp tt pre code blockquote "+
                    "ul ol li dl dt dd figure figcaption details summary a img table caption colgroup col "+
                    "thead tbody tfoot tr td th wbr time address center ruby rt rp").split(" "))
            .addAttributes(":all","class","style","id","dir","lang","title","align")
            .addAttributes("a","href").addAttributes("img","src","alt","width","height")
            .addAttributes("ol","start","reversed","type").addAttributes("li","value")
            .addAttributes("details","open").addAttributes("td","rowspan","colspan")
            .addAttributes("th","rowspan","colspan");
    private static final String HEAD="""
            <!doctype html><html><head><meta charset="utf-8">
            <meta http-equiv="Content-Security-Policy" content="default-src 'none'; style-src 'unsafe-inline'; img-src data:; base-uri 'none'; form-action 'none'">
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <style>
            body{margin:10px;font:16px/1.55 sans-serif;overflow-wrap:anywhere}
            h1,h2,h3,h4,h5,h6{line-height:1.25;margin:.85em 0 .45em}
            h1{font-size:1.65em}h2{font-size:1.4em}p,ul,ol,pre,blockquote,table{margin:.7em 0}
            ol,ul{padding-left:1.6em}li>ul,li>ol{margin:0}li>p{margin:.25em 0}
            code,kbd,pre{font: .92em/1.5 monospace;background:#8394a524;border-radius:5px}
            code,kbd{padding:.1em .25em}pre{padding:.7em;overflow:auto;tab-size:4}
            pre code{padding:0;background:none;font:inherit}blockquote{padding-left:.8em;border-left:4px solid #7590aa}
            table{border-collapse:collapse;display:block;overflow:auto;max-width:100%;overflow-wrap:normal}
            th,td{border:1px solid #8995a4;padding:.3em .6em}th,tr:nth-child(even){background:#8394a524}
            img{max-width:100%;height:auto}a{color:#2264b5}hr{border:0;border-top:1px solid #8995a4}
            </style>
            """;
    record Link(String target,boolean external){}
    private final List<Link> links=new ArrayList<>();
    private final Map<Element,String> images=new LinkedHashMap<>();
    final String folder;
    private final Document clean;
    private final String head;
    static PreviewPage parse(PreviewContent.Kind kind,String source,String path)throws IOException{
        try{
            if(source.startsWith("\ufeff"))source=source.substring(1);
            if(kind==PreviewContent.Kind.MARKDOWN){
                var nodes=Parser.builder().extensions(EXTENSIONS).build().parse(source);
                // CommonMark and raw HTML go through exactly the same allowlist below.
                source=HtmlRenderer.builder().extensions(EXTENSIONS).build().render(nodes);
            }
            return new PreviewPage(Jsoup.parse(source),path);
        }catch(StackOverflowError tooDeep){throw new PreviewContent.TooLarge();}
    }
    private PreviewPage(Document doc,String path){
        folder=path.substring(0,path.lastIndexOf('/')+1);
        doc.select("script,template,iframe,object,svg,form,noscript,math").remove();
        StringBuilder css=new StringBuilder(HEAD);
        for(Element style:doc.select("style")){
            String data=style.data();
            if(!data.toLowerCase(Locale.ROOT).contains("</style"))css.append("<style>").append(data).append("</style>");
            style.remove();
        }
        head=css.append("</head>").toString();
        for(Element box:doc.select("input[type=checkbox]")){
            box.replaceWith(new TextNode(box.hasAttr("checked")?"☑ ":"☐ "));
        }
        clean=new Cleaner(ALLOWED).clean(doc);
        clean.outputSettings().prettyPrint(false);
        for(Element a:clean.select("a[href]")){
            String value=a.attr("href");
            if(value.startsWith("#"))continue;
            a.removeAttr("href");
            Link target=resolve(value);
            if(target!=null)a.attr("href",reference(target));
        }
        for(Element img:clean.select("img")){
            String src=img.attr("src"),alt=img.attr("alt");
            if(src.matches("(?i)data:image/(png|gif|jpeg|webp);base64,[a-z0-9+/=]+"))continue;
            Link target=resolve(src);
            Element placeholder=new Element("span").text("▧ "+(alt.isEmpty()?"…":alt));
            if(target!=null){
                if(img.closest("a")==null)placeholder.tagName("a").attr("href",reference(target));
                if(!target.external&&target.target.startsWith(folder)&&images.size()<12)
                    images.put(placeholder,target.target);
            }
            img.replaceWith(placeholder);
        }
    }
    private String reference(Link link){
        links.add(link);
        return BASE+links.size();
    }
    Link lookup(String url){
        if(!url.startsWith(BASE))return null;
        try{
            int index=Integer.parseInt(url.substring(BASE.length()));
            return index>0&&index<=links.size()?links.get(index-1):null;
        }catch(NumberFormatException invalid){return null;}
    }
    private Link resolve(String raw){
        if(raw.isEmpty()||raw.length()>4096||RemoteFiles.unsafe(raw)||raw.startsWith("/"))return null;
        try{
            URI uri=URI.create(raw.replace(" ","%20"));
            if(uri.isAbsolute()){
                if(("http".equalsIgnoreCase(uri.getScheme())||"https".equalsIgnoreCase(uri.getScheme()))
                        &&uri.getHost()!=null&&uri.getRawUserInfo()==null)return new Link(uri.toASCIIString(),true);
                return null;
            }
            String path=uri.getPath();
            if(path==null||path.startsWith("/")||path.endsWith("/")||path.indexOf('\\')>=0)return null;
            StringBuilder base=new StringBuilder(folder);
            for(String part:path.split("/",-1)){
                if(part.equals("."))continue;
                if(!RemoteFiles.valid(part))return null;
                base.append(part).append("/");
            }
            if(base.length()==folder.length()||base.length()>4097)return null;
            return new Link(base.substring(0,base.length()-1),false);
        }catch(IllegalArgumentException invalid){return null;}
    }
    boolean hasImages(){return !images.isEmpty();}
    interface ImageReader {String read(String path)throws Exception;}
    void loadImages(ImageReader reader)throws InterruptedException{
        for(var entry:images.entrySet()){
            if(Thread.currentThread().isInterrupted())throw new InterruptedException();
            try{
                String data=reader.read(entry.getValue());
                if(data!=null)entry.getKey().replaceWith(new Element("img").attr("src",data)
                        .attr("alt",entry.getKey().text()));
            }catch(InterruptedException cancelled){throw cancelled;}
            catch(Exception ignored){/* Keep the caption and link when one image is missing. */}
        }
        images.clear();
    }
    String html(){return head+clean.body().outerHtml()+"</html>";}
    String fallback(){
        Document copy=clean.clone();
        copy.select("a").removeAttr("href");
        for(Element image:copy.select("img"))image.replaceWith(new TextNode(image.attr("alt")));
        for(Element row:copy.select("tr"))row.after("<br>");
        for(Element cell:copy.select("td,th"))cell.after(" &nbsp; ");
        for(Element item:copy.select("ol > li")){
            item.prependText((item.elementSiblingIndex()+1)+". ");
            item.tagName("p");
        }
        for(Element code:copy.select("pre")){
            code.text(code.wholeText().replace(' ','\u00a0')).tagName("tt");
            code.html(code.html().replace("\n","<br>"));
            code.before("<br>").after("<br>");
        }
        copy.select("code").tagName("tt");
        copy.select("[style]").removeAttr("style");
        return copy.body().html();
    }
}
