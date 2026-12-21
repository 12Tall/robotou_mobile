package io.github.robotou.ssh;

import java.io.*;
import java.util.*;
import javax.crypto.AEADBadTagException;
import org.bouncycastle.util.encoders.Base32;
import org.junit.Test;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.Assert.*;

public class OtpTest {
    private static final String BASE="otpauth://totp/Example:alice?secret=JBSWY3DPEHPK3PXP";
    private static final String HOTP="otpauth://hotp/Bank:bob?secret=GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ&counter=0";
    private static final String MIGRATION="otpauth-migration://offline?data="
            +"CiEKCkhlbGxvId6tvu8SDUV4YW1wbGU6YWxpY2UgASgBMAIKGQoKMDEyMzQ1Njc4ORIDYm9iIAIoAjABOAUQARgBIAA%3D";

    @Test public void rfc4226(){
        OtpEntry item=OtpEntry.parse(HOTP);
        for(String expected:new String[]{"755224","287082","359152","969429","338314",
                "254676","287922","162583","399871","520489"}){
            assertEquals(expected,item.code(59));
            item=OtpEntry.parse(item.next().uri());
        }
        assertEquals(10,item.counter);
        assertThrows(IllegalArgumentException.class,()->OtpEntry.parse(HOTP+Long.MAX_VALUE).next());
    }

    @Test public void rfc6238(){
        String digits="1234567890123456789012345678901234567890123456789012345678901234";
        String[] algorithms={"SHA1","SHA256","SHA512"};
        int[] lengths={20,32,64};
        long[] times={59,1111111109,1111111111,1234567890,2000000000,20000000000L};
        String[][] codes={{"94287082","46119246","90693936"},{"07081804","68084774","25091201"},
                {"14050471","67062674","99943326"},{"89005924","91819424","93441116"},
                {"69279037","90698825","38618901"},{"65353130","77737706","47863826"}};
        for(int i=0;i<3;i++){
            String key=Base32.toBase32String(digits.substring(0,lengths[i]).getBytes(UTF_8)).replace("=","");
            OtpEntry item=OtpEntry.parse("otpauth://totp/user?secret="+key+"&algorithm="+algorithms[i]+"&digits=8");
            for(int j=0;j<times.length;j++)assertEquals(codes[j][i],item.code(times[j]));
        }
    }

    @Test public void upstreamFormatsRoundTrip() throws Exception {
        String line="otpauth://totp/%E7%A4%BA%E4%BE%8B%3Aalice+work%40example.com?secret=jbsw-y3dp%20ehpk3pxp"
                +"&algorithm=Algorithm.sha256&digits=8&period=60.0&codeDisplay=%7B%7D";
        OtpEntry entry=OtpEntry.parse(line);
        assertEquals("示例 · alice+work@example.com",entry.label());
        assertEquals("SHA256",entry.algorithm);
        assertEquals(60,entry.period);
        assertTrue(entry.uri().endsWith("&codeDisplay=%7B%7D"));
        assertEquals(entry.uri(),OtpEntry.parse(entry.uri()).uri());
        assertEquals("2YXGV",OtpEntry.parse(BASE.replace("totp","steam")).code(59));
        assertEquals("2YXGV",OtpEntry.parse(BASE+"&issuer=Steam").code(59));
        assertEquals(2,OtpFiles.parse(("\ufeff# backup\r\n"+line+"\n\n"+HOTP).getBytes(UTF_8)).size());
    }

    @Test public void googleExport() throws Exception {
        List<OtpEntry> entries=OtpFiles.parse(MIGRATION.getBytes(UTF_8));
        assertEquals(2,entries.size());
        assertEquals("Example · alice",entries.get(0).label());
        assertTrue(entries.get(0).sameKey(OtpEntry.parse(BASE)));
        OtpEntry bob=entries.get(1);
        assertEquals("bob",bob.label());
        assertEquals(OtpEntry.Kind.HOTP,bob.kind);
        assertEquals("SHA256",bob.algorithm);
        assertEquals(5,bob.counter);
        assertEquals(8,bob.digits);
    }

    @Test public void scanMigrationFrame() throws Exception {
        var matrix=new com.google.zxing.qrcode.QRCodeWriter().encode(MIGRATION,com.google.zxing.BarcodeFormat.QR_CODE,640,480);
        byte[] frame=new byte[640*480];
        for(int y=0;y<480;y++)for(int x=0;x<640;x++)frame[y*640+x]=(byte)(matrix.get(x,y)?16:235);
        List<OtpEntry> entries=OtpFiles.parse(QrCamera.decode(frame,640,480).getBytes(UTF_8));
        assertEquals(2,entries.size());
        assertTrue(entries.get(0).sameKey(OtpEntry.parse(BASE)));
    }

    @Test public void renamedLabelsKeepGenerationParameters(){
        OtpEntry old=OtpEntry.parse(BASE+"&period=60&algorithm=SHA512");
        OtpEntry renamed=old.rename("/Service:account+alias");
        OtpEntry restored=OtpEntry.parse(renamed.uri());
        assertEquals("/Service · account+alias",restored.label());
        assertEquals(old.code(60),restored.code(60));
        assertThrows(IllegalArgumentException.class,()->old.rename("Steam:account"));
    }

    @Test public void invalidImportCannotBePartiallyAccepted(){
        for(String bad:new String[]{"https://example.com","otpauth-migration://offline?data=CgE",
                "otpauth-migration://offline?data=CoCAgIAQ",BASE+"&period=0",BASE+"&digits=99",
                BASE+"&algorithm=MD5",BASE+"&secret=AAAA",HOTP.replace("=0","=-1"),BASE+"!",
                BASE+"&digits",BASE+"&counter",BASE.replace("JB","ß"),
                BASE.replace("JBSWY3DPEHPK3PXP","A"),BASE.replace("JBSWY3DPEHPK3PXP","")})
            assertThrows(Exception.class,()->OtpFiles.parse((BASE+"\n"+bad).getBytes(UTF_8)));
        assertThrows(IllegalArgumentException.class,()->OtpEntry.manual("test","ABCD"));
        assertThrows(IOException.class,()->OtpFiles.read(new ByteArrayInputStream(new byte[OtpFiles.MAX_BYTES+100])));
        assertThrows(IOException.class,()->OtpFiles.plain(Collections.nCopies(501,OtpEntry.parse(BASE))));
    }

    @Test public void invalidMigrationFieldCannotChangeCodeType(){
        byte[] payload=Base64.getDecoder().decode(MIGRATION.split("data=")[1].replace("%3D","="));
        // The second record specifies HOTP. A length-delimited field 6 is invalid.
        assertEquals(48,payload[payload.length-10]);
        payload[payload.length-10]=50;
        payload[payload.length-9]=0;
        String link="otpauth-migration://offline?data="+Base64.getEncoder().encodeToString(payload);
        assertThrows(IllegalArgumentException.class,()->OtpFiles.parse(link.getBytes(UTF_8)));
    }

    @Test public void reimportKeepsCounterAndLabel(){
        OtpEntry account=OtpEntry.parse(HOTP);
        OtpEntry saved=account.next().rename("New");
        List<OtpEntry> incoming=Arrays.asList(account,OtpEntry.parse(BASE),OtpEntry.manual("other","jbsw y3dp ehpk 3pxp"));
        assertEquals(1,OtpFiles.additions(Collections.singletonList(saved),incoming).size());
        assertEquals(1,saved.counter);
        assertEquals("New",saved.label());
    }

    @Test public void encryptedBackup() throws Exception {
        List<OtpEntry> entries=Arrays.asList(OtpEntry.parse(BASE),OtpEntry.parse(HOTP).next());
        char[] password="a secure 密码 + passphrase".toCharArray();
        byte[] data=OtpFiles.backup(entries,password);
        assertTrue(OtpFiles.encrypted(data));
        assertFalse(new String(data,UTF_8).contains("JBSWY"));
        assertArrayEquals(OtpFiles.plain(entries),OtpFiles.plain(OtpFiles.restore(data,password)));
        assertThrows(AEADBadTagException.class,()->OtpFiles.restore(data,"wrong".toCharArray()));
        data[data.length-1]^=1;
        assertThrows(AEADBadTagException.class,()->OtpFiles.restore(data,password));
    }

    @Test public void metadataSurvivesMobileBackupButIsExcludedFromSetupQr() throws Exception {
        String json="{\"pinned\":true,\"tags\":[\"Work\"],\"note\":\"备注\",\"robotouLogo\":\"Google\"}";
        OtpEntry entry=OtpEntry.parse(HOTP+"&image=opaque&codedisplay=%7B%7D").withDisplay(json).next();
        assertEquals(OtpEntry.parse(HOTP).next().uri(),entry.setupUri());
        assertTrue(entry.uri().contains("image=opaque"));
        assertEquals(json,OtpEntry.parse(entry.uri()).displayJson());
        assertEquals("",entry.withDisplay("").displayJson());
        char[] pass="offline fixture".toCharArray();
        OtpEntry restored=OtpFiles.restore(OtpFiles.backup(Collections.singletonList(entry),pass),pass).get(0);
        assertEquals(json,restored.displayJson());
        assertEquals("287082",restored.code(0));
        assertEquals(Arrays.asList("Work","Home"),OtpDetails.normalize(Arrays.asList(" Work ","Home","work","")));
    }

    @Test public void logosAreOfflineAndOnlyExplicitHttpsUrlsMayBeLoaded(){
        assertEquals(0,OtpLogo.brand("Google"));
        assertEquals(1,OtpLogo.brand("GitHub"));
        assertEquals(-1,OtpLogo.brand("github.example.net"));
        assertEquals("example.org",OtpLogo.address("https://example.org/icon.png").getHost());
        for(String invalid:new String[]{"http://example.org/icon.png","file:///path","https://user@example.org/x","data:image/png,bad"})
            assertThrows(IllegalArgumentException.class,()->OtpLogo.address(invalid));
    }
}
