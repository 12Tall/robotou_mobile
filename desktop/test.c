#include <assert.h>
#include "protocol.h"
static unsigned char input[CLIP_LIMIT+16], output[CLIP_LIMIT+16];
static size_t received, sent, available, writes, reads;
static bool consent;
static const char sample[] = "hello\n\xe4\xb8\xad\xe6\x96\x87";
static bool receive_all(void *bytes, size_t n) {
    if (received + n > available) return false;
    memcpy(bytes, input + received, n);
    received += n;
    return true;
}
static bool send_all(const void *bytes, size_t n) {
    assert(sent + n <= sizeof output);
    memcpy(output + sent, bytes, n);
    sent += n;
    return true;
}
static bool confirm(bool to_pc) {
    assert(to_pc == (input[4] == 'P'));
    return consent;
}
static size_t read_clip(char *text) {
    reads++;
    memcpy(text, sample, sizeof sample);
    return sizeof sample - 1;
}
static bool write_clip(const char *text, size_t n) {
    writes++;
    assert(n == sizeof sample - 1 && !memcmp(text, sample, n));
    return true;
}
static int request(const char *data, size_t size, bool accepted) {
    writes = reads = received = sent = 0;
    available = size;
    memcpy(input, data, size);
    consent = accepted;
    return exchange();
}
int main(void) {
    (void)answer_yes; (void)run_clip;
    assert(valid_address("01:23:45:67:89:AB"));
    assert(!valid_address("00:00:00:00:0X:00"));
    assert(!valid_address("01:23:45:67:89:AB "));
    assert(!valid_text("a\0b",3) && !valid_text("\xc0\x80",2));
    assert(!valid_text("\xed\xa0\x80",3) && !valid_text("\xf4\x90\x80\x80",4));
    assert(!valid_text("\xe4",1) && !valid_text("",0));
    assert(valid_text("\xf0\x9f\x91\x8b",4));
    assert(request("RTC1GK",6,true) == 0 && reads == 1 && !writes);
    assert(sent == 5 + sizeof sample - 1 && !memcmp(output,"Y\0\0\0\x0c",5));
    assert(!memcmp(output+5,sample,sizeof sample-1));
    char frame[32] = "RTC1P\0\0\0\x0c";
    memcpy(frame+9,sample,sizeof sample-1);
    assert(request(frame,21,true) == 0 && writes == 1 && !reads);
    assert(sent == 2 && !memcmp(output,"YK",2));
    assert(request(frame,20,true) == 1 && !writes);
    assert(request("RTC1P\0\1\0\1",9,true) == 1 && !writes);
    assert(request("RTC1G",5,false) == 2 && !reads && !writes && output[0] == 'N');
    assert(request(frame,21,false) == 2 && !writes && !reads);
    assert(request("RTC1Z",5,true) == 1 && !reads && !writes);
    puts("Clipboard protocol tests passed");
    return 0;
}
