package io.github.robotou.ssh;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

import org.json.*;

/** Bounded Robotou v2 request/reply frames on a dedicated authenticated SSH channel. */
class ServerWire {
    static final String COMMAND=RobotouServer.FIND+"exec \"$r\" server stdio";
    final DataInputStream in;
    final DataOutputStream out;
    ServerWire(InputStream input,OutputStream output){
        in=new DataInputStream(input);out=new DataOutputStream(output);
    }
    static void require(boolean ok)throws IOException{
        if(!ok)throw new IOException("Invalid server response");
    }
    final String json(int length)throws IOException{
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
    static boolean has(JSONArray can,String name){
        if(can!=null)for(int i=0;i<can.length();i++)if(name.equals(can.optString(i)))return true;
        return false;
    }
    JSONObject hello()throws IOException,JSONException{
        return new JSONObject(exchange(1,"{\"version\":2,\"token\":\"\",\"parts\":false}"));
    }
}
