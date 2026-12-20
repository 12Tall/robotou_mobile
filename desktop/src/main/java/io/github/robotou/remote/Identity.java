package io.github.robotou.remote;

import java.math.BigInteger;
import java.security.*;
import java.security.cert.X509Certificate;
import java.security.spec.ECGenParameterSpec;
import java.time.Instant;
import java.util.Date;
import javax.net.ssl.*;
import javax.security.auth.x500.X500Principal;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;

/** A new, memory-only certificate for each consent session. */
final class Identity {
    final SSLContext tls;
    final String pin;
    Identity() throws Exception {
        KeyPairGenerator gen=KeyPairGenerator.getInstance("EC");
        gen.initialize(new ECGenParameterSpec("secp256r1"));
        KeyPair pair=gen.generateKeyPair();
        X500Principal subject=new X500Principal("CN=Robotou");
        Instant now=Instant.now();
        var builder=new JcaX509v3CertificateBuilder(subject,new BigInteger(128,new SecureRandom()),
                Date.from(now.minusSeconds(3600)),Date.from(now.plusSeconds(86400)),subject,pair.getPublic());
        var signer=new JcaContentSignerBuilder("SHA256withECDSA").build(pair.getPrivate());
        X509Certificate cert=new JcaX509CertificateConverter().getCertificate(builder.build(signer));
        pin=Pairing.fingerprint(cert);
        KeyStore store=KeyStore.getInstance("PKCS12");
        store.load(null,null);
        store.setKeyEntry("robotou",pair.getPrivate(),new char[0],new X509Certificate[]{cert});
        KeyManagerFactory km=KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        km.init(store,new char[0]);
        tls=SSLContext.getInstance("TLS");
        tls.init(km.getKeyManagers(),null,null);
    }
}
