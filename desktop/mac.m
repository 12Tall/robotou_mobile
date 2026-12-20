#import <AppKit/AppKit.h>
#import <IOBluetooth/IOBluetooth.h>
#include "protocol.h"

// IOBluetooth dispatches RFCOMM data and SDP completion on the opening thread's run loop.
@interface ClipPeer : NSObject <IOBluetoothRFCOMMChannelDelegate>
@property(nonatomic, strong) NSMutableData *incoming;
@property(nonatomic, strong) IOBluetoothRFCOMMChannel *channel;
@property(nonatomic) BOOL queried;
@property(nonatomic) BOOL failed;
@end
@implementation ClipPeer
- (void)sdpQueryComplete:(IOBluetoothDevice *)device status:(IOReturn)status {
    self.queried = YES;
    if (status != kIOReturnSuccess) self.failed = YES;
}
- (void)rfcommChannelData:(IOBluetoothRFCOMMChannel *)channel data:(void *)dataPointer length:(size_t)dataLength {
    if (dataLength > CLIP_LIMIT + 8 - self.incoming.length) self.failed = YES;
    else [self.incoming appendBytes:dataPointer length:dataLength];
}
- (void)rfcommChannelClosed:(IOBluetoothRFCOMMChannel *)channel { self.failed = YES; }
@end

static ClipPeer *peer;
static NSDate *deadline;

static bool pump(void) {
    if (peer.failed || deadline.timeIntervalSinceNow <= 0) return false;
    [[NSRunLoop currentRunLoop] runUntilDate:[NSDate dateWithTimeIntervalSinceNow:0.02]];
    return true;
}
static bool receive_all(void *bytes, size_t n) {
    while (peer.incoming.length < n) if (!pump()) return false;
    [peer.incoming getBytes:bytes length:n];
    [peer.incoming replaceBytesInRange:NSMakeRange(0,n) withBytes:NULL length:0];
    return true;
}
static bool send_all(const void *bytes, size_t n) {
    const char *p = bytes;
    UInt16 mtu = [peer.channel getMTU];
    if (!mtu) return false;
    while (n) {
        UInt16 count = (UInt16)MIN(n, mtu);
        if ([peer.channel writeSync:(void *)p length:count] != kIOReturnSuccess) return false;
        p += count;
        n -= count;
    }
    return true;
}
static bool confirm(bool to_pc) { return answer_yes(to_pc); }
static size_t read_clip(char *text) {
    NSString *string = [[NSPasteboard generalPasteboard] stringForType:NSPasteboardTypeString];
    if (!string || string.length > CLIP_LIMIT) return 0;
    NSData *data = [string dataUsingEncoding:NSUTF8StringEncoding];
    if (!data.length || data.length > CLIP_LIMIT) return 0;
    [data getBytes:text length:data.length];
    return data.length;
}
static bool write_clip(const char *text, size_t n) {
    NSString *string = [[NSString alloc] initWithBytes:text length:n encoding:NSUTF8StringEncoding];
    if (!string) return false;
    NSPasteboard *paste = [NSPasteboard generalPasteboard];
    [paste clearContents];
    return [paste setString:string forType:NSPasteboardTypeString];
}
static int transfer(const char *address) {
    IOBluetoothDevice *phone = [IOBluetoothDevice deviceWithAddressString:[NSString stringWithUTF8String:address]];
    if (!phone || ![phone isPaired]) return 1;
    peer = [ClipPeer new];
    peer.incoming = [NSMutableData data];
    deadline = [NSDate dateWithTimeIntervalSinceNow:90];
    if ([phone performSDPQuery:peer] != kIOReturnSuccess) return 1;
    while (!peer.queried) if (!pump()) return 1;
    if (peer.failed) return 1;
    uuid_t raw;
    [[[NSUUID alloc] initWithUUIDString:@CLIP_SERVICE] getUUIDBytes:raw];
    IOBluetoothSDPUUID *uuid = [IOBluetoothSDPUUID uuidWithBytes:raw length:sizeof raw];
    IOBluetoothSDPServiceRecord *record = [phone getServiceRecordForUUID:uuid];
    BluetoothRFCOMMChannelID ident = 0;
    if (!record || [record getRFCOMMChannelID:&ident] != kIOReturnSuccess) return 1;
    IOBluetoothRFCOMMChannel *channel = nil;
    if ([phone openRFCOMMChannelSync:&channel withChannelID:ident delegate:peer] != kIOReturnSuccess || !channel)
        return 1;
    peer.channel = channel;
    int result = exchange();
    [channel closeChannel];
    return result;
}
int main(int argc, char **argv) {
    @autoreleasepool { return run_clip(argc, argv, transfer); }
}
