#ifndef ROBOTOU_PROTOCOL_H
#define ROBOTOU_PROTOCOL_H

#include <stdbool.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#define CLIP_LIMIT 65536u
#define CLIP_SERVICE "cf6e01b5-9b9e-4e18-a3dc-d16a1662b19b"
#define CLIP_VERSION "0.7.0"

static bool receive_all(void *bytes, size_t n);
static bool send_all(const void *bytes, size_t n);
static size_t read_clip(char *text);
static bool write_clip(const char *text, size_t n);
static bool confirm(bool to_pc);

static bool valid_address(const char *s) {
    if (strlen(s) != 17) return false;
    for (int i = 0; i < 17; ++i) {
        if (i % 3 == 2 ? s[i] != ':' : !strchr("0123456789abcdefABCDEF", s[i])) return false;
    }
    return true;
}

static bool valid_text(const char *text, size_t size) {
    if (!size || size > CLIP_LIMIT) return false;
    const unsigned char *p = (const unsigned char *)text;
    for (size_t i = 0; i < size;) {
        unsigned ch = p[i++];
        if (ch == 0) return false;
        if (ch < 128) continue;
        if (ch < 0xc2 || ch > 0xf4) return false;
        unsigned count = ch < 0xe0 ? 1 : ch < 0xf0 ? 2 : 3;
        if (i + count > size) return false;
        if ((ch == 0xe0 && p[i] < 0xa0) || (ch == 0xed && p[i] >= 0xa0) ||
            (ch == 0xf0 && p[i] < 0x90) || (ch == 0xf4 && p[i] >= 0x90)) return false;
        while (count--) if ((p[i++] & 0xc0) != 0x80) return false;
    }
    return true;
}

// Every connection handles a single phone request. Never read the desktop clipboard before consent.
static int exchange(void) {
    char request[5], text[CLIP_LIMIT + 1];
    unsigned char header[4];
    if (!receive_all(request, 5) || memcmp(request, "RTC1", 4) ||
        (request[4] != 'P' && request[4] != 'G')) return 1;
    bool to_pc = request[4] == 'P';
    if (!confirm(to_pc)) {
        send_all("N", 1);
        return 2;
    }
    if (to_pc) {
        if (!send_all("Y", 1) || !receive_all(header, 4)) return 1;
        uint32_t n = 0;
        for (int i = 0; i < 4; ++i) n = n * 256 + header[i];
        if (!n || n > CLIP_LIMIT || !receive_all(text, n) || !valid_text(text, n)) return 1;
        text[n] = 0;
        return write_clip(text, n) && send_all("K", 1) ? 0 : 1;
    }
    size_t n = read_clip(text);
    if (!valid_text(text, n)) return 1;
    for (int i = 0; i < 4; ++i) header[i] = (unsigned char)(n >> (24 - i * 8));
    char ack;
    return send_all("Y", 1) && send_all(header, 4) && send_all(text, n) &&
           receive_all(&ack, 1) && ack == 'K' ? 0 : 1;
}

static bool answer_yes(bool to_pc) {
    char answer[16];
    fputs(to_pc ? "Replace the computer clipboard with phone text? [y/N] " :
                  "Send the computer clipboard text to the phone? [y/N] ", stdout);
    fflush(stdout);
    return fgets(answer, sizeof answer, stdin) && (answer[0] == 'y' || answer[0] == 'Y') &&
           (answer[1] == '\n' || answer[1] == '\r');
}

static int run_clip(int argc, char **argv, int (*transfer)(const char *)) {
    char input[64];
    if (argc == 2 && !strcmp(argv[1], "--version")) {
        puts("robotou-clipboard " CLIP_VERSION);
        return 0;
    }
    puts("robotou Clipboard " CLIP_VERSION "  |  Windows / Linux / macOS");
    if (argc == 1) {
        fputs("Start a transfer on your phone. Enter its Bluetooth address (AA:BB:CC:DD:EE:FF): ", stdout);
        fflush(stdout);
        if (!fgets(input, sizeof input, stdin)) return 1;
        input[strcspn(input, "\r\n")] = 0;
    }
    const char *address = argc == 1 ? input : argv[1];
    if (argc > 2 || !valid_address(address)) {
        fputs("Expected the paired phone address, e.g. AA:BB:CC:DD:EE:FF\n", stderr);
        return 1;
    }
    printf("Connecting to %s\n", address);
    fflush(stdout);
    int status = transfer(address);
    puts(status == 0 ? "Transferred." : status == 2 ? "Cancelled." :
         "Transfer failed. Check pairing, the phone transfer prompt and clipboard access.");
    if (argc == 1) {
        fputs("Press Enter to exit.", stdout);
        fflush(stdout);
        (void)fgets(input, sizeof input, stdin);
    }
    return status;
}
#endif
