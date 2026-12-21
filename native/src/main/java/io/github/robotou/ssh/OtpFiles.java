package io.github.robotou.ssh;

import java.io.*;
import java.nio.ByteBuffer;
import java.security.*;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.*;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Mobile backup v1: magic, 16-byte salt, 12-byte IV, encrypted URI list and 128-bit tag.
 * The device vault uses a separate Android Keystore key and no password or salt. */
final class OtpFiles {
    static final int MAX_ENTRIES=500, MAX_BYTES=1024*1024;
    private static final byte[] MAGIC="robotou-mobile-otp-v1\n".getBytes(UTF_8);
    private static final int OVERHEAD=MAGIC.length+16+12+16;

    static byte[] read(InputStream stream) throws IOException {
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        byte[] buffer=new byte[8192];
        for(int count;(count=stream.read(buffer))!=-1;){
            if(out.size()+count>MAX_BYTES+OVERHEAD)throw new IOException();
            out.write(buffer,0,count);
        }
        return out.toByteArray();
    }

    static List<OtpEntry> parse(byte[] data) throws IOException {
        if(data.length>MAX_BYTES)throw new IOException();
        String text=UTF_8.newDecoder().decode(ByteBuffer.wrap(data)).toString();
        if(text.startsWith("\ufeff"))text=text.substring(1);
        List<OtpEntry> entries=new ArrayList<>();
        try(BufferedReader lines=new BufferedReader(new StringReader(text))){
            for(String raw;(raw=lines.readLine())!=null;){
                String line=raw.trim();
                if(line.isEmpty()||line.startsWith("#"))continue;
                if(line.length()>65536)throw new IOException();
                if(line.regionMatches(true,0,"otpauth-migration:",0,"otpauth-migration:".length()))entries.addAll(OtpMigration.parse(line));
                else entries.add(OtpEntry.parse(line));
                if(entries.size()>MAX_ENTRIES)throw new IOException();
            }
        }
        if(entries.isEmpty())throw new IOException();
        return entries;
    }

    static List<OtpEntry> additions(List<OtpEntry> saved,List<OtpEntry> incoming){
        List<OtpEntry> added=new ArrayList<>();
        for(OtpEntry item:incoming){
            if(saved.stream().noneMatch(item::sameKey)&&added.stream().noneMatch(item::sameKey))
                added.add(item);
        }
        return added;
    }

    static byte[] plain(List<OtpEntry> entries) throws IOException {
        if(entries.size()>MAX_ENTRIES)throw new IOException();
        StringBuilder text=new StringBuilder();
        for(OtpEntry entry:entries){
            String line=entry.uri();
            if(line.length()>65536||text.length()+line.length()+1>MAX_BYTES)throw new IOException();
            text.append(line).append('\n');
        }
        byte[] bytes=text.toString().getBytes(UTF_8);
        if(bytes.length>MAX_BYTES)throw new IOException();
        return bytes;
    }

    static boolean encrypted(byte[] data){
        return data.length>=MAGIC.length&&Arrays.equals(MAGIC,Arrays.copyOf(data,MAGIC.length));
    }

    private static SecretKey derive(char[] password,byte[] salt) throws GeneralSecurityException {
        PBEKeySpec spec=new PBEKeySpec(password,salt,600_000,256);
        try{
            byte[] key=SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
            try{return new SecretKeySpec(key,"AES");}
            finally{Arrays.fill(key,(byte)0);}
        }finally{spec.clearPassword();}
    }

    static byte[] backup(List<OtpEntry> entries,char[] password) throws Exception {
        byte[] salt=new byte[16];
        new SecureRandom().nextBytes(salt);
        byte[] clear=plain(entries);
        try{
            byte[] sealed=seal(derive(password,salt),MAGIC,clear);
            return ByteBuffer.allocate(OVERHEAD+clear.length).put(MAGIC).put(salt).put(sealed).array();
        }finally{Arrays.fill(clear,(byte)0);}
    }

    static List<OtpEntry> restore(byte[] file,char[] password) throws Exception {
        if(file.length<=OVERHEAD||file.length>OVERHEAD+MAX_BYTES||!encrypted(file))throw new IOException();
        byte[] salt=Arrays.copyOfRange(file,MAGIC.length,MAGIC.length+16);
        byte[] clear=open(derive(password,salt),MAGIC,Arrays.copyOfRange(file,MAGIC.length+16,file.length));
        try{return parse(clear);}
        finally{Arrays.fill(clear,(byte)0);}
    }

    static byte[] seal(SecretKey key,byte[] binding,byte[] clear) throws GeneralSecurityException {
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE,key);
        cipher.updateAAD(binding);
        byte[] iv=cipher.getIV();
        if(iv.length!=12)throw new GeneralSecurityException();
        return ByteBuffer.allocate(12+clear.length+16).put(iv).put(cipher.doFinal(clear)).array();
    }

    static byte[] open(SecretKey key,byte[] binding,byte[] data) throws GeneralSecurityException {
        if(data.length<28||data.length>MAX_BYTES+28)throw new GeneralSecurityException();
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE,key,new GCMParameterSpec(128,data,0,12));
        cipher.updateAAD(binding);
        return cipher.doFinal(data,12,data.length-12);
    }
}
