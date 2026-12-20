package com.termux.view;

import java.net.URI;
import java.util.*;
import java.util.regex.*;

/** Finds visible targets only. A terminal escape must never substitute a hidden destination. */
public final class PreviewTarget {
    private PreviewTarget(){}
    private static final Pattern TOKEN=Pattern.compile(
            "(?i)(?<![a-z0-9_])https?://[^\\s<>\\\"`'，。；！？、【】「」]+"
            +"|(?:^|(?<=[\\s(\\[<=>：`（「【]))(?:\"(?:~/|/)[^\"\\r\\n]+\"|'(?:~/|/)[^'\\r\\n]+'|(?:~/|/)[^\\s<>\"'`，。；！？、]+)");
    private static final Pattern FILE=Pattern.compile(
            "(?i)\\.(?:png|jpg|jpeg|gif|webp|bmp|txt|md|log|csv|json|xml|ya?ml|toml|ini|conf|sh|py|rs|java|kt|go|js|ts|css|html?|c|cpp|h|sql)$");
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
            String value=line.substring(start,end);
            if(value.startsWith("/")||value.startsWith("~/")){
                if(value.startsWith("//")||!FILE.matcher(value).find()||unsafe(value))continue;
            }else if(!web(value))continue;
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
