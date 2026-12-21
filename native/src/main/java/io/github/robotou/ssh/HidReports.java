package io.github.robotou.ssh;

/** HID usage page 7 keyboard (US physical keys) and relative pointer. IDs are out of band. */
final class HidReports {
    static final int KEYBOARD=1,MOUSE=2,GAMEPAD=3;
    static final byte[] DESCRIPTOR=bytes(
        0x05,1, 0x09,6, 0xa1,1, 0x85,KEYBOARD,
        0x05,7, 0x19,0xe0, 0x29,0xe7, 0x15,0, 0x25,1, 0x75,1, 0x95,8, 0x81,2,
        0x75,8, 0x95,1, 0x81,1,
        0x05,8, 0x19,1, 0x29,5, 0x75,1, 0x95,5, 0x91,2,
        0x75,3, 0x95,1, 0x91,1,
        0x05,7, 0x19,0, 0x29,0x65, 0x15,0, 0x25,0x65, 0x75,8, 0x95,6, 0x81,0, 0xc0,
        0x05,1, 0x09,2, 0xa1,1, 0x85,MOUSE, 0x09,1, 0xa1,0,
        0x05,9, 0x19,1, 0x29,3, 0x15,0, 0x25,1, 0x75,1, 0x95,3, 0x81,2,
        0x75,5, 0x95,1, 0x81,1,
        0x05,1, 0x09,0x30, 0x09,0x31, 0x09,0x38, 0x15,0x81, 0x25,0x7f,
        0x75,8, 0x95,3, 0x81,6, 0xc0,0xc0
    );
    private static byte[] bytes(int... values){
        byte[] data=new byte[values.length];
        for(int i=0;i<data.length;i++)data[i]=(byte)values[i];
        return data;
    }
    private static int axis(int v){return Math.max(-127,Math.min(127,v));}
    static byte[] mouse(int buttons,int dx,int dy,int wheel){
        return bytes(buttons&7,axis(dx),axis(dy),axis(wheel));
    }
    // USB gamepad only. Keep the Bluetooth keyboard/mouse descriptor unchanged.
    static byte[] gamepad(int mask,int x,int y,int rx,int ry){
        return bytes(mask,mask>>8,axis(x),axis(y),axis(rx),axis(ry));
    }
    static byte[] key(int modifiers,int usage){
        return bytes(modifiers,0,usage,0,0,0,0,0);
    }
}
