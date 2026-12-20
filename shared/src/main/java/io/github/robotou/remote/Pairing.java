package io.github.robotou.remote;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.security.MessageDigest;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.Locale;

/** The QR is data only. Never resolve hostnames, URLs, redirects or untrusted port numbers. */
public final class Pairing {
    public static final int PORT=48126, MAGIC=0x52544931, PING=4;
    // A distinct handshake keeps older keyboard-only helpers from approving a mirror.
    public static final int MIRROR=0x52544d31, FRAME=5, MAX_JPEG=2*1024*1024;
    public static final int SERIAL=0x52545331, MAX_SERIAL=4096;
    public static boolean validBaud(int baud){
        return baud==9600||baud==19200||baud==38400||baud==57600||baud==115200||baud==230400;
    }
    public static final int MAX_WIDTH=1280, MAX_HEIGHT=900;
    public static final String BEACON="robotou-input-v1";
    private static final String PREFIX="robotou-input:1:";
    public final InetAddress address;
    public final String pin;

    public static InetAddress local(String ip){
        String[] parts=ip.split("\\.",-1);
        if(parts.length!=4)throw new IllegalArgumentException();
        byte[] bytes=new byte[4];
        for(int i=0;i<4;i++){
            if(!parts[i].matches("0|[1-9][0-9]{0,2}"))throw new IllegalArgumentException();
            int value=Integer.parseInt(parts[i]);
            if(value>255)throw new IllegalArgumentException();
            bytes[i]=(byte)value;
        }
        try{
            InetAddress a=InetAddress.getByAddress(bytes);
            if(a.isSiteLocalAddress()||a.isLinkLocalAddress())return a;
            throw new IllegalArgumentException();
        }catch(UnknownHostException impossible){throw new AssertionError(impossible);}
    }
    public Pairing(String ip,String pin){
        address=local(ip);
        this.pin=pin.replace(" ","").replace("-","").toUpperCase(Locale.ROOT);
        if(!this.pin.matches("[0-9A-F]{16}|[0-9A-F]{64}"))throw new IllegalArgumentException();
    }
    public String qr(){return PREFIX+address.getHostAddress()+":"+pin;}
    public static Pairing parse(String value){
        if(value.length()>110||!value.startsWith(PREFIX))throw new IllegalArgumentException();
        String[] parts=value.substring(PREFIX.length()).split(":",-1);
        if(parts.length!=2||!parts[1].matches("[A-F0-9]{64}"))throw new IllegalArgumentException();
        return new Pairing(parts[0],parts[1]);
    }
    public static String fingerprint(X509Certificate cert) throws CertificateException {
        byte[] hash;
        try{hash=MessageDigest.getInstance("SHA-256").digest(cert.getEncoded());}
        catch(java.security.NoSuchAlgorithmException impossible){throw new AssertionError(impossible);}
        StringBuilder s=new StringBuilder(64);
        for(byte b:hash)s.append(String.format(Locale.ROOT,"%02X",b&255));
        return s.toString();
    }
}
