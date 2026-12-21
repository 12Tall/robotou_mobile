package io.github.robotou.ssh;

import com.jcraft.jsch.*;
import java.io.*;
import java.util.*;
import java.util.function.LongConsumer;

/** One independent SFTP channel per operation, on the already verified transport. */
final class RemoteFiles implements AutoCloseable {
    static final class Entry {
        final String name;
        final boolean dir,regular;
        final long size,modified;
        Entry(String name,SftpATTRS attrs){
            this.name=name;dir=attrs.isDir();regular=attrs.isReg();size=attrs.getSize();modified=Integer.toUnsignedLong(attrs.getMTime());
        }
    }
    private final ChannelSftp channel;
    RemoteFiles(Session session) throws JSchException {
        channel=(ChannelSftp)session.openChannel("sftp");
    }
    void connect() throws JSchException {channel.connect(10000);}
    public void close(){channel.disconnect();}
    static boolean unsafe(String value){
        return value.codePoints().anyMatch(c->Character.isISOControl(c)||Character.getType(c)==Character.FORMAT
                ||c==0x2028||c==0x2029||c==0xfffd);
    }
    static boolean valid(String name){
        return !name.trim().isEmpty()&&!name.equals(".")&&!name.equals("..")&&!name.contains("/")&&!unsafe(name);
    }
    static String join(String dir,String name){
        if(!valid(name)||!dir.startsWith("/")||unsafe(dir))throw new IllegalArgumentException();
        return dir+(dir.endsWith("/")?"":"/")+name;
    }
    static String quoted(String path){
        if(!path.startsWith("/")||unsafe(path))throw new IllegalArgumentException();
        return "'"+path.replace("'","'\\''")+"'";
    }
    // JSch interprets globs even for single-object calls. mkdir takes a raw path.
    private static String literal(String path){
        return path.replace("\\","\\\\").replace("*","\\*").replace("?","\\?");
    }
    String home() throws SftpException {
        String home=channel.pwd();
        if(!home.startsWith("/")||unsafe(home))throw new IllegalArgumentException();
        return home;
    }
    boolean truncated;
    List<Entry> list(String path) throws SftpException {
        List<Entry> entries=new ArrayList<>();
        channel.ls(literal(path),entry->{
            if(entries.size()>=5000){truncated=true;return ChannelSftp.LsEntrySelector.BREAK;}
            if(valid(entry.getFilename()))entries.add(new Entry(entry.getFilename(),entry.getAttrs()));
            return ChannelSftp.LsEntrySelector.CONTINUE;
        });
        entries.sort(Comparator.comparing((Entry e)->!e.dir).thenComparing(e->e.name,String.CASE_INSENSITIVE_ORDER));
        return entries;
    }
    private void requireNew(String path) throws SftpException,IOException {
        try{channel.lstat(literal(path));}
        catch(SftpException missing){
            if(missing.id==ChannelSftp.SSH_FX_NO_SUCH_FILE)return;
            throw missing;
        }
        throw new java.nio.file.FileAlreadyExistsException(path);
    }
    void mkdir(String path) throws SftpException {channel.mkdir(path);}
    void rename(String old,String target) throws Exception {
        requireNew(target);
        channel.rename(literal(old),literal(target));
    }
    void delete(String path,boolean dir) throws SftpException {
        if(dir)channel.rmdir(literal(path));else channel.rm(literal(path));
    }
    private long copy(InputStream in,OutputStream out,LongConsumer progress) throws IOException {
        long total=0;
        byte[] block=new byte[65536];
        int n;
        while((n=in.read(block))!=-1){
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
            out.write(block,0,n);total+=n;progress.accept(total);
        }
        return total;
    }
    void upload(String dir,String name,InputStream in,LongConsumer progress) throws Exception {
        String target=join(dir,name),tmp=join(dir,".robotou-"+UUID.randomUUID()+".part");
        requireNew(target);
        boolean cleanup=false;
        try{
            long count;
            try(OutputStream out=channel.put(literal(tmp))){
                cleanup=true;
                count=copy(in,out,progress);
            }
            if(channel.lstat(literal(tmp)).getSize()!=count||Thread.currentThread().isInterrupted())throw new IOException();
            if(channel.getExtension("hardlink@openssh.com")!=null){
                channel.hardlink(literal(tmp),literal(target));
            }else{
                rename(tmp,target);
                cleanup=false;
            }
        }finally{
            if(cleanup)try{channel.rm(literal(tmp));}catch(SftpException ignored){}
        }
    }
    interface DownloadProgress {void update(long bytes,long size);}
    void download(String path,OutputStream out,DownloadProgress progress) throws Exception {
        String src=literal(path);
        SftpATTRS attrs=channel.lstat(src);
        if(!attrs.isReg())throw new IOException();
        try(InputStream in=channel.get(src)){
            if(copy(in,out,n->progress.update(n,attrs.getSize()))!=attrs.getSize())throw new IOException();
        }
    }
    String expand(String path)throws SftpException,IOException{
        if(path.equals("~"))return home();
        if(path.startsWith("~/")){
            String base=home();
            path=base+(base.endsWith("/")?path.substring(2):path.substring(1));
        }
        if(!path.startsWith("/")||path.startsWith("//")||unsafe(path))throw new IOException();
        return path;
    }
    byte[] sessionTail(String path)throws Exception{
        String src=literal(expand(path));
        SftpATTRS attrs=channel.lstat(src);
        if(!attrs.isReg()||!path.endsWith(".jsonl"))throw new IOException();
        long start=Math.max(0,attrs.getSize()-CliTranscript.LIMIT);
        try(InputStream in=channel.get(src,null,start)){
            byte[] data=new byte[(int)(attrs.getSize()-start)];
            int pos=0;
            while(pos<data.length){
                if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                int count=in.read(data,pos,data.length-pos);
                if(count<0)throw new EOFException();
                pos+=count;
            }
            return data;
        }
    }
    RemoteDocument document(String path)throws Exception{
        String src=literal(expand(path));
        SftpATTRS attrs=channel.lstat(src);
        if(!attrs.isReg()||(attrs.getPermissions()&07000)!=0)throw new RemoteDocument.Unsupported();
        if(attrs.getSize()>PreviewContent.TEXT_LIMIT)throw new PreviewContent.TooLarge();
        try(InputStream in=channel.get(src)){
            byte[] data=PreviewContent.read(in,PreviewContent.TEXT_LIMIT,false);
            if(data.length!=attrs.getSize())throw new RemoteDocument.Conflict();
            return new RemoteDocument(path,data,attrs.getUId(),attrs.getGId(),
                    attrs.getPermissions()&0777,attrs.getMTime());
        }
    }
    void replace(RemoteDocument original,String edited)throws Exception{
        // JSch uses the OpenSSH atomic rename extension when version 1 is advertised.
        if((original.mode&0200)==0||!"1".equals(channel.getExtension("posix-rename@openssh.com")))
            throw new RemoteDocument.Unsupported();
        byte[] data=original.encode(edited);
        String path=original.path;
        if(!original.same(document(path)))throw new RemoteDocument.Conflict();
        String tmp=path.substring(0,path.lastIndexOf('/')+1)+".robotou-"+UUID.randomUUID()+".part";
        String staged=literal(tmp);
        requireNew(tmp);
        boolean cleanup=false;
        try{
            // Only an empty file exists before the staging permissions are private.
            channel.put(new ByteArrayInputStream(new byte[0]),staged);
            cleanup=true;
            channel.chmod(0600,staged);
            SftpATTRS attrs=channel.lstat(staged);
            if(!attrs.isReg()||attrs.getUId()!=original.owner||attrs.getGId()!=original.group
                    ||(attrs.getPermissions()&07777)!=0600)throw new RemoteDocument.Unsupported();
            channel.put(new ByteArrayInputStream(data),staged);
            try(InputStream in=channel.get(staged)){
                if(!Arrays.equals(data,PreviewContent.read(in,PreviewContent.TEXT_LIMIT,false)))throw new IOException();
            }
            channel.chmod(original.mode,staged);
            if((channel.lstat(staged).getPermissions()&07777)!=original.mode)throw new IOException();
            if(!original.same(document(path)))throw new RemoteDocument.Conflict();
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
            channel.rename(staged,literal(path));
            cleanup=false;
        }finally{
            if(cleanup)try{channel.rm(staged);}catch(SftpException ignored){}
        }
    }
    byte[] preview(String path) throws Exception {
        String src=literal(expand(path));
        SftpATTRS attrs=channel.lstat(src);
        if(!attrs.isReg())throw new IOException();
        if(attrs.getSize()>PreviewContent.LIMIT)throw new PreviewContent.TooLarge();
        try(InputStream in=channel.get(src)){
            return PreviewContent.read(in,PreviewContent.LIMIT,false);
        }
    }
}
