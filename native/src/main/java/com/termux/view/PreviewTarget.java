package com.termux.view;

import java.net.URI;
import java.util.*;
import java.util.regex.*;

/** A visible absolute path or URL always wins over a conflicting OSC 8 destination. */
public final class PreviewTarget {
    private PreviewTarget(){}
    private static final String IMAGE_LABEL="(?i:\\[(?:image|screenshot|图片|截图)\\s*#?\\s*[0-9]{1,6}\\]|\\[(?:image|screenshot)\\]|(?:Generated|Returned) image\\b)";
    private static final String END="[^\\s<>\\\"`'，。；！？、【】「」]+";
    private static final Pattern TOKEN=Pattern.compile(
            "(?i)(?<![a-z0-9_])(?:https?|file)://"+END
            +"|"+IMAGE_LABEL
            +"|(?:^|(?<=[\\s(\\[<=>:：`（「【]))(?:\"(?:~/|/)[^\"\\r\\n]+\"|'(?:~/|/)[^'\\r\\n]+'|\"[^\":\\[\\r\\n]+\"|'[^':\\[\\r\\n]+'|(?:~/|/)"+END
            +"|[\\p{L}\\p{N}_.-][^\\s<>\"'`，。；！？、【】「」():=\\[\\]]*\\.(?:png|jpe?g|gif|webp|bmp|avif|heic|heif)"+
            "(?::[0-9]+(?::[0-9]+)?|#L[0-9]+)?(?=$|[\\s)`.,，。；！、\\]」】]))");
    private static final Pattern IMAGE=Pattern.compile("(?i)\\.(?:png|jpe?g|gif|webp|bmp|avif|heic|heif)$");
    private static final Pattern LABEL=Pattern.compile(IMAGE_LABEL);
    private static final Pattern LOCATION=Pattern.compile("(?i)(?::[0-9]+(?::[0-9]+)?|#L[0-9]+(?:C[0-9]+)?)$");
    private static final Pattern FILE=Pattern.compile(
            "(?i)\\.(?:png|jpg|jpeg|gif|webp|bmp|avif|heic|heif|txt|md|log|csv|json|xml|ya?ml|toml|ini|conf|sh|py|rs|java|kt|go|js|ts|css|html?|c|cpp|h|sql)$");
    public static boolean placeholder(String value){return LABEL.matcher(value).matches();}
    public static boolean image(String path){return IMAGE.matcher(path).find();}
    public static boolean relative(String path){
        return image(path)&&!path.startsWith("/")&&!path.startsWith("~/")&&!web(path);
    }
    // A file URI from a remote PTY always denotes a path on this SSH host.
    // It must never reach an Android file provider, Intent or URL connection.
    public static String hyperlink(String value){
        if(web(value))return value;
        if(value.length()>4096||!value.regionMatches(true,0,"file://",0,7))return null;
        try{
            URI uri=URI.create(value);
            String path=uri.getPath();
            if(uri.getRawAuthority()!=null&&!"localhost".equalsIgnoreCase(uri.getRawAuthority()))return null;
            if(uri.getRawQuery()!=null||path==null||!path.startsWith("/")||path.startsWith("//")
                    ||path.indexOf('\\')>=0||path.contains("/../")||unsafe(path)||!FILE.matcher(path).find())return null;
            return path;
        }catch(IllegalArgumentException malformed){return null;}
    }
    private static String printed(String value){
        if(unsafe(value)||value.startsWith("//"))return null;
        if(placeholder(value))return value;
        if(value.regionMatches(true,0,"file://",0,7)||value.regionMatches(true,0,"http",0,4)&&value.contains("://"))return hyperlink(value);
        String path=LOCATION.matcher(value).replaceFirst("");
        if(path.startsWith("/")||path.startsWith("~/"))return FILE.matcher(path).find()?path:null;
        if(!image(path)||path.indexOf(':')>=0||path.indexOf('\\')>=0||path.contains("…")
                ||path.startsWith("-")||path.startsWith("@")||path.startsWith("~"))return null;
        return path;
    }
    public static boolean web(String target){
        if(target.length()>4096||target.indexOf('\\')>=0||unsafe(target))return false;
        try{
            URI uri=URI.create(target);
            return ("https".equalsIgnoreCase(uri.getScheme())||"http".equalsIgnoreCase(uri.getScheme()))
                    &&uri.getHost()!=null&&uri.getRawUserInfo()==null&&uri.getPort()<=65535;
        }catch(IllegalArgumentException invalid){return false;}
    }
    private static boolean unsafe(String target){
        return target.codePoints().anyMatch(c->Character.isISOControl(c)||Character.getType(c)==Character.FORMAT
                ||c==0xfffd||c==0x2028||c==0x2029);
    }
    private static int trim(String line,int start,int end){
        int round=0,square=0;
        for(int i=start;i<end;i++){
            switch(line.charAt(i)){
                case '('->round++;
                case ')'->round--;
                case '['->square++;
                case ']'->square--;
            }
        }
        while(end>start){
            char c=line.charAt(end-1);
            if(c==')'&&round<0)round++;
            else if(c==']'&&square<0)square++;
            else if(".,;!:）】》」}".indexOf(c)<0)break;
            end--;
        }
        return end;
    }
    private static String scan(String line,int index,Set<String> found){
        if(line.length()>8192)return null;
        Matcher matcher=TOKEN.matcher(line);
        while(matcher.find()){
            int start=matcher.start(),end=matcher.end();
            char first=line.charAt(start);
            if(first=='"'||first=='\''){start++;end--;}
            else end=trim(line,start,end);
            if(end<=start||end-start>4096||(found==null&&(index<start||index>=end)))continue;
            String value=printed(line.substring(start,end));
            if(value==null)continue;
            if(found==null)return value;
            found.add(value);
            if(found.size()>=50)break;
        }
        return null;
    }
    public static String at(String line,int index){return index<0?null:scan(line,index,null);}
    public static List<String> recent(String transcript){
        Set<String> found=new LinkedHashSet<>();
        int end=transcript.length();
        while(end>0&&found.size()<50){
            int start=transcript.lastIndexOf('\n',end-1)+1;
            if(end-start<=8192)scan(transcript.substring(start,end),-1,found);
            end=start-1;
        }
        return new ArrayList<>(found);
    }
}
