package io.github.robotou.ssh;

import java.net.URI;
import java.nio.ByteBuffer;
import java.util.*;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Google Authenticator MigrationPayload, one independent QR page at a time.
 * Field mapping follows upstream robotou-otp/src/migration.rs. */
final class OtpMigration {
    static List<OtpEntry> parse(String text){
        URI uri=URI.create(text.replace(" ","+"));
        if(!"offline".equalsIgnoreCase(uri.getRawAuthority())||uri.getRawQuery()==null)
            throw new IllegalArgumentException();
        String data=null;
        for(String field:uri.getRawQuery().split("&")){
            if(!field.startsWith("data="))continue;
            if(data!=null)throw new IllegalArgumentException();
            data=OtpEntry.decode(field.substring(5)).replace(' ','+').replace('-','+').replace('_','/');
        }
        if(data==null)throw new IllegalArgumentException();
        ByteBuffer payload=ByteBuffer.wrap(Base64.getDecoder().decode(data));
        List<OtpEntry> result=new ArrayList<>();
        while(payload.hasRemaining()){
            int tag=tag(payload);
            if(tag==10){
                if(result.size()>=OtpFiles.MAX_ENTRIES)throw new IllegalArgumentException();
                result.add(entry(bytes(payload)));
            }else{
                if((tag>>>3)==1)throw new IllegalArgumentException();
                skip(payload,tag);
            }
        }
        if(result.isEmpty())throw new IllegalArgumentException();
        return result;
    }

    private static OtpEntry entry(ByteBuffer fields){
        byte[] secret=null;
        String name="",issuer="",algorithm="SHA1";
        int digits=6;
        long counter=0;
        OtpEntry.Kind kind=OtpEntry.Kind.TOTP;
        while(fields.hasRemaining()){
            int tag=tag(fields);
            switch(tag){
                case 10 -> {
                    ByteBuffer key=bytes(fields);
                    secret=new byte[key.remaining()];
                    key.get(secret);
                }
                case 18 -> name=UTF_8.decode(bytes(fields)).toString();
                case 26 -> issuer=UTF_8.decode(bytes(fields)).toString();
                case 32 -> algorithm=switch(small(fields,3)){
                    case 2 -> "SHA256";
                    case 3 -> "SHA512";
                    default -> "SHA1";
                };
                case 40 -> digits=small(fields,2)==2?8:6;
                case 48 -> kind=small(fields,2)==1?OtpEntry.Kind.HOTP:OtpEntry.Kind.TOTP;
                case 56 -> counter=varint(fields);
                default -> {
                    // A known field with the wrong wire type must not silently use a default.
                    if((tag>>>3)<=7)throw new IllegalArgumentException();
                    skip(fields,tag);
                }
            }
        }
        if(secret==null)throw new IllegalArgumentException();
        return OtpEntry.named(kind,name,issuer,secret,algorithm,digits,30,counter,"");
    }

    private static long varint(ByteBuffer b){
        long value=0;
        for(int shift=0;shift<=63&&b.hasRemaining();shift+=7){
            int v=b.get()&255;
            if(shift==63&&v>1)break;
            value|=(long)(v&127)<<shift;
            if(v<128)return value;
        }
        throw new IllegalArgumentException();
    }
    private static int small(ByteBuffer b,int max){
        long value=varint(b);
        if(value<0||value>max)throw new IllegalArgumentException();
        return (int)value;
    }
    private static int tag(ByteBuffer b){
        int tag=small(b,Integer.MAX_VALUE);
        if(tag<8)throw new IllegalArgumentException();
        return tag;
    }
    private static ByteBuffer bytes(ByteBuffer b){
        int length=small(b,b.remaining());
        if(length>b.remaining())throw new IllegalArgumentException();
        ByteBuffer slice=b.slice();
        slice.limit(length);
        b.position(b.position()+length);
        return slice;
    }
    private static void skip(ByteBuffer b,int tag){
        switch(tag&7){
            case 0 -> varint(b);
            case 1 -> b.position(b.position()+8);
            case 2 -> bytes(b);
            case 5 -> b.position(b.position()+4);
            default -> throw new IllegalArgumentException();
        }
    }
}
