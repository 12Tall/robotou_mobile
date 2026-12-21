package io.github.robotou.ssh;

import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.bouncycastle.util.encoders.Base32;

/** One otpauth URI. Never use the secret or URI as a display label. */
final class OtpEntry {
    enum Kind { TOTP, HOTP, STEAM }
    final Kind kind;
    final String issuer,account,algorithm;
    final int digits,period;
    final long counter;
    private final byte[] secret;
    private final String extra;

    private OtpEntry(Kind kind,String issuer,String account,byte[] secret,String algorithm,
                     int digits,int period,long counter,String extra){
        this.issuer=issuer.trim();
        this.account=account.trim();
        if(this.issuer.isEmpty()&&this.account.isEmpty() || this.issuer.contains(":")
                || this.account.contains(":")&&this.issuer.isEmpty()
                || issuer.length()+account.length()>512 || (issuer+account).chars().anyMatch(Character::isISOControl)
                || secret.length==0 || secret.length>1024 || digits<1 || digits>10 || period<1 || counter<0
                || !Arrays.asList("SHA1","SHA256","SHA512").contains(algorithm))
            throw new IllegalArgumentException();
        this.kind=kind;
        this.secret=secret;
        this.algorithm=kind==Kind.STEAM?"SHA1":algorithm;
        this.digits=kind==Kind.STEAM?5:digits;
        this.period=kind==Kind.TOTP?period:30;
        this.counter=kind==Kind.HOTP?counter:0;
        this.extra=extra;
    }

    String label(){return issuer.isEmpty()?account:account.isEmpty()?issuer:issuer+" · "+account;}

    OtpEntry rename(String name){
        OtpEntry renamed=named(kind,name,"",secret,algorithm,digits,period,counter,extra);
        if(renamed.kind!=kind)throw new IllegalArgumentException();
        return renamed;
    }
    OtpEntry next(){
        if(kind!=Kind.HOTP||counter==Long.MAX_VALUE)throw new IllegalArgumentException();
        return new OtpEntry(kind,issuer,account,secret,algorithm,digits,period,counter+1,extra);
    }

    // A re-import must never reset a live HOTP counter or overwrite an edited label.
    boolean sameKey(OtpEntry other){
        return kind==other.kind && algorithm.equals(other.algorithm) && digits==other.digits
                && period==other.period && Arrays.equals(secret,other.secret);
    }

    long step(long seconds){return kind==Kind.HOTP?counter:seconds/period;}
    String code(long seconds){
        try{
            Mac mac=Mac.getInstance("Hmac"+algorithm);
            mac.init(new SecretKeySpec(secret,mac.getAlgorithm()));
            byte[] digest=mac.doFinal(ByteBuffer.allocate(8).putLong(step(seconds)).array());
            int value=ByteBuffer.wrap(digest).getInt(digest[digest.length-1]&15)&0x7fffffff;
            if(kind==Kind.STEAM){
                String alphabet="23456789BCDFGHJKMNPQRTVWXY";
                StringBuilder code=new StringBuilder();
                for(int i=0;i<5;i++){
                    code.append(alphabet.charAt(value%alphabet.length()));
                    value/=alphabet.length();
                }
                return code.toString();
            }
            String padded="0000000000"+value;
            return padded.substring(padded.length()-digits);
        }catch(GeneralSecurityException unavailable){throw new IllegalStateException(unavailable);}
    }

    private static String encode(String s){
        try{return URLEncoder.encode(s,"UTF-8").replace("+","%20");}
        catch(java.io.UnsupportedEncodingException impossible){throw new AssertionError(impossible);}
    }
    static String decode(String s){
        try{return URLDecoder.decode(s,"UTF-8");}
        catch(java.io.UnsupportedEncodingException impossible){throw new AssertionError(impossible);}
    }
    private static byte[] key(String input){
        String s=input.replace(" ","").replace("-","");
        if(s.length()>1640||!s.matches("[A-Za-z2-7]+=*"))throw new IllegalArgumentException();
        s=s.toUpperCase(Locale.ROOT);
        String raw=s.replace("=","");
        String padded=raw+"=======".substring(0,(8-raw.length()%8)%8);
        if(!raw.equals(s)&&!padded.equals(s))throw new IllegalArgumentException();
        byte[] bytes;
        try{bytes=Base32.decode(padded);}
        catch(RuntimeException invalid){throw new IllegalArgumentException();}
        if(!Base32.toBase32String(bytes).equals(padded))throw new IllegalArgumentException();
        return bytes;
    }

    static OtpEntry manual(String name,String setup){
        byte[] key=key(setup.trim());
        if(key.length<10)throw new IllegalArgumentException();
        return named(Kind.TOTP,name,"",key,"SHA1",6,30,0,"");
    }

    static OtpEntry named(Kind kind,String name,String issuer,byte[] secret,String algorithm,
                          int digits,int period,long counter,String extra){
        int colon=name.indexOf(':');
        if(colon>=0){
            if(issuer.trim().isEmpty())issuer=name.substring(0,colon);
            name=name.substring(colon+1);
        }
        if(kind==Kind.TOTP&&issuer.trim().equalsIgnoreCase("steam"))kind=Kind.STEAM;
        return new OtpEntry(kind,issuer,name,secret,algorithm,digits,period,counter,extra);
    }

    private static String number(Map<String,String> fields,String key,String fallback){
        String value=fields.getOrDefault(key,fallback).trim().replaceFirst("\\.0+$","");
        if(!value.matches("[0-9]+"))throw new IllegalArgumentException();
        return value;
    }

    static OtpEntry parse(String line){
        URI uri=URI.create(line.trim().replace(" ","%20"));
        if(!"otpauth".equalsIgnoreCase(uri.getScheme())||uri.getRawAuthority()==null
                ||uri.getRawQuery()==null||uri.getRawFragment()!=null)throw new IllegalArgumentException();
        Kind kind=Kind.valueOf(uri.getRawAuthority().toUpperCase(Locale.ROOT));
        String label=decode(uri.getRawPath().replaceFirst("^/+","").replace("+","%2B"));
        Map<String,String> fields=new HashMap<>();
        StringBuilder extra=new StringBuilder();
        for(String part:uri.getRawQuery().split("&")){
            int eq=part.indexOf('=');
            String key=decode(eq<0?part:part.substring(0,eq)).toLowerCase(Locale.ROOT);
            switch(key){
                case "issuer","secret","digits","period","counter","algorithm" -> {
                    if(eq<0||fields.put(key,decode(part.substring(eq+1)))!=null)throw new IllegalArgumentException();
                }
                default -> {
                    if(eq>=0)extra.append('&').append(encode(decode(part.substring(0,eq))))
                            .append('=').append(encode(decode(part.substring(eq+1))));
                }
            }
        }
        String algorithm=fields.getOrDefault("algorithm","SHA1").trim().toUpperCase(Locale.ROOT)
                .replaceFirst("^ALGORITHM\\.","").replace("-","").replace("_","");
        return named(kind,label,fields.getOrDefault("issuer",""),key(fields.getOrDefault("secret","")),
                algorithm,Integer.parseInt(number(fields,"digits","6")),Integer.parseInt(number(fields,"period","30")),
                Long.parseLong(number(fields,"counter","0")),extra.toString());
    }

    // Ente / robotou metadata travels in the URI list, never in a setup QR.
    String displayJson(){
        for(String part:extra.split("&"))
            if(part.regionMatches(true,0,"codeDisplay=",0,12))return decode(part.substring(12));
        return "";
    }
    OtpEntry withDisplay(String json){
        StringBuilder rest=new StringBuilder();
        for(String part:extra.split("&"))
            if(!part.isEmpty()&&!part.regionMatches(true,0,"codeDisplay=",0,12))rest.append('&').append(part);
        if(!json.isEmpty())rest.append("&codeDisplay=").append(encode(json));
        return new OtpEntry(kind,issuer,account,secret,algorithm,digits,period,counter,rest.toString());
    }

    String uri(){return setupUri()+extra;}
    String setupUri(){
        String prefix=issuer.isEmpty()?"":encode(issuer)+":";
        return "otpauth://"+kind.name().toLowerCase(Locale.ROOT)+"/"+prefix+encode(account)
                +"?secret="+Base32.toBase32String(secret).replace("=","")
                +(issuer.isEmpty()?"":"&issuer="+encode(issuer))+"&algorithm="+algorithm+"&digits="+digits
                +(kind==Kind.HOTP?"&counter="+counter:"&period="+period);
    }
}
