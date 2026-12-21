package io.github.robotou.ssh;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

/** One outstanding request and one download channel on a dedicated server stdio stream. */
final class ImageWire {
    private final DataInputStream in;
    private final DataOutputStream out;
    static final int MAX_TILE=2<<20,MAX_WIRE=40<<20;
    ImageWire(InputStream input,OutputStream output){
        in=new DataInputStream(input);out=new DataOutputStream(output);
    }
    static void require(boolean ok)throws IOException{
        if(!ok)throw new IOException("Invalid image response");
    }
    private String json(int length)throws IOException{
        require(length>0&&length<=1<<20);
        byte[] data=new byte[length];
        in.readFully(data);
        return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(data)).toString();
    }
    String exchange(int kind,String value)throws IOException{
        byte[] bytes=value.getBytes(StandardCharsets.UTF_8);
        require(bytes.length<=1<<20);
        out.writeInt(1+bytes.length);out.writeByte(kind);out.write(bytes);out.flush();
        int size=in.readInt();
        require(size>1&&size<=1+(1<<20)&&in.readUnsignedByte()==kind+1);
        return json(size-1);
    }
    final class Download extends InputStream {
        final int channel;
        private int left,credit;
        int bytes;
        Download(int channel){this.channel=channel;}
        private int header(int kind)throws IOException{
            int size=in.readInt();
            require(size>=5&&size<=5+65536&&in.readUnsignedByte()==kind&&in.readInt()==channel);
            return size-5;
        }
        @Override public int read()throws IOException{
            byte[] one=new byte[1];read(one,0,1);return one[0]&255;
        }
        @Override public int read(byte[] b,int off,int len)throws IOException{
            if(len==0)return 0;
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
            if(left==0){
                // Replenish the initial 256 KiB window only after consuming a whole frame.
                if(credit>0){
                    out.writeInt(9);out.writeByte(9);out.writeInt(channel);out.writeInt(credit);
                    out.flush();credit=0;
                }
                left=header(8);
                require(left>0&&bytes+left<=MAX_WIRE);
                bytes+=left;credit=left;
            }
            int n=Math.min(left,len);
            in.readFully(b,off,n);left-=n;return n;
        }
        String finish()throws IOException{
            require(left==0);
            int size=header(10);
            return size==0?"{}":json(size);
        }
    }
}
