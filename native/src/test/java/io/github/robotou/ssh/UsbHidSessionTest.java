package io.github.robotou.ssh;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import org.junit.Test;
import static io.github.robotou.ssh.HidReports.*;
import static io.github.robotou.ssh.UsbHidSession.Port;
import static org.junit.Assert.*;

public class UsbHidSessionTest {
    private static class Device implements UsbHidSession.Output {
        final List<byte[]> writes=new ArrayList<>();
        boolean closed;
        public void write(byte[] data)throws IOException{
            assertFalse(closed);
            writes.add(data);
        }
        public void close(){closed=true;}
        void check(byte[] expected){
            assertTrue(closed);
            assertEquals(3,writes.size());
            assertArrayEquals(new byte[expected.length],writes.get(0));
            assertArrayEquals(expected,writes.get(1));
            assertArrayEquals(new byte[expected.length],writes.get(2));
        }
    }

    @Test(timeout=2000) public void splitKeyboardAndMouse()throws Exception{
        UsbHidSession input=new UsbHidSession(false);
        Device keys=new Device();
        Device mouse=new Device(){
            public void write(byte[] data)throws IOException{
                super.write(data);
                if(writes.size()==2)input.close();
            }
        };
        input.run(port->switch(port.path){
            case "/dev/hidg0"->keys;
            case "/dev/hidg1"->mouse;
            default->throw new AssertionError(port);
        },()->{
            assertThrows(IllegalArgumentException.class,()->input.send(GAMEPAD,new byte[6]));
            assertThrows(IllegalArgumentException.class,()->input.send(KEYBOARD,new byte[9]));
            byte[] key=key(2,4);
            input.send(KEYBOARD,key);
            key[2]=0;
            input.send(MOUSE,mouse(1,44,-8,1));
        });
        keys.check(new byte[]{2,0,4,0,0,0,0,0});
        mouse.check(new byte[]{1,44,-8,1});
    }

    @Test(timeout=2000) public void isolatedGamepad()throws Exception{
        UsbHidSession pad=new UsbHidSession(true);
        Device device=new Device(){
            public void write(byte[] data)throws IOException{
                super.write(data);
                if(writes.size()==2)pad.close();
            }
        };
        pad.run(port->{assertEquals("/dev/hidg2",port.path);return device;},()->{
            assertThrows(IllegalArgumentException.class,()->pad.send(KEYBOARD,key(0,4)));
            pad.send(GAMEPAD,gamepad(0x8001,-200,12,0,290));
        });
        device.check(new byte[]{1,-128,-127,12,0,127});
    }

    @Test public void partialOpenDoesNotSend()throws Exception{
        Device first=new Device();
        UsbHidSession input=new UsbHidSession(false);
        assertThrows(IOException.class,()->input.run(port->{
            if(port==Port.KEYS)return first;
            throw new IOException("missing mouse");
        },()->fail("unexpected ready")));
        assertTrue(first.closed);
        assertTrue(first.writes.isEmpty());
        input.run(port->{throw new AssertionError("reopened");},()->fail("ready after close"));
    }

    @Test(timeout=2000) public void writeFailureStopsAndReleases()throws Exception{
        UsbHidSession pad=new UsbHidSession(true);
        Device device=new Device(){
            public void write(byte[] data)throws IOException{
                super.write(data);
                if(writes.size()==2)throw new IOException("disconnected");
            }
        };
        byte[] press=gamepad(1,0,0,0,0);
        assertThrows(IOException.class,()->pad.run(port->device,()->{
            pad.send(GAMEPAD,press);
            pad.send(GAMEPAD,press);
        }));
        device.check(press);
    }

    @Test(timeout=2000) public void overloadDropsQueueAndReleases(){
        UsbHidSession pad=new UsbHidSession(true);
        Device device=new Device();
        assertThrows(IOException.class,()->pad.run(port->device,()->{
            for(int i=0;i<100;i++)pad.send(GAMEPAD,gamepad(1,0,0,i,0));
        }));
        assertTrue(device.closed);
        assertEquals(2,device.writes.size());
        for(byte[] data:device.writes)assertArrayEquals(new byte[6],data);
    }

    @Test public void unnumberedGadgetDescriptorsMatchPorts()throws Exception{
        for(Port port:Port.values()){
            String file=switch(port){case KEYS->"keyboard";case POINTER->"mouse";case PAD->"gamepad";};
            String hex=String.join("",Files.readAllLines(Paths.get("../docs/usb-hid",file+".hex"))).replaceAll("\\s","");
            byte[] desc=HexFormat.of().parseHex(hex);
            int size=0,count=0,bits=0,depth=0;
            assertEquals(switch(port){case KEYS->6;case POINTER->2;case PAD->5;},desc[3]);
            for(int i=0;i<desc.length;){
                int tag=desc[i++]&255;
                if(tag==0xc0){depth--;continue;}
                assertEquals(1,tag&3);
                int value=desc[i++]&255;
                switch(tag){
                    case 0x85->fail("unexpected report ID");
                    case 0xa1->depth++;
                    case 0x75->size=value;
                    case 0x95->count=value;
                    case 0x81->bits+=size*count;
                }
            }
            assertEquals(0,depth);
            assertEquals(port.length*8,bits);
        }
    }
}
