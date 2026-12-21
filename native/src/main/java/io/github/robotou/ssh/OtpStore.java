package io.github.robotou.ssh;

import android.content.Context;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Serialized by OtpActivity's worker. Never replace unreadable or stale vaults. */
final class OtpStore {
    private static final String ALIAS="robotou.otp.v1";
    private final File file;
    private byte[] revision;
    private boolean loaded;

    OtpStore(Context context){file=new File(context.getNoBackupFilesDir(),"otp.v1");}

    private byte[] current() throws IOException {
        if(Files.notExists(file.toPath()))return null;
        try(InputStream in=new FileInputStream(file)){return OtpFiles.read(in);}
    }

    List<OtpEntry> load() throws Exception {
        loaded=false;
        revision=current();
        List<OtpEntry> entries=Collections.emptyList();
        if(revision!=null){
            byte[] data=OtpFiles.open(CredentialStore.master(ALIAS,false),ALIAS.getBytes(UTF_8),revision);
            try{if(data.length!=0)entries=OtpFiles.parse(data);}
            finally{Arrays.fill(data,(byte)0);}
        }
        loaded=true;
        return entries;
    }

    void save(List<OtpEntry> entries) throws Exception {
        if(!loaded||!Arrays.equals(revision,current()))throw new IOException();
        byte[] data=OtpFiles.plain(entries);
        byte[] sealed;
        try{sealed=OtpFiles.seal(CredentialStore.master(ALIAS,revision==null),ALIAS.getBytes(UTF_8),data);}
        finally{Arrays.fill(data,(byte)0);}
        File temp=new File(file.getParentFile(),"otp.tmp");
        try(FileOutputStream out=new FileOutputStream(temp)){
            out.write(sealed);
            out.getFD().sync();
        }
        Files.move(temp.toPath(),file.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        revision=sealed;
    }
}
