#ifdef _WIN32
#define WIN32_LEAN_AND_MEAN
#include <winsock2.h>
#include <windows.h>
#include <ws2bth.h>
#else
#define _POSIX_C_SOURCE 200809L
#include <unistd.h>
#include <signal.h>
#include <sys/socket.h>
#include <sys/time.h>
#include <errno.h>
#endif
#include "protocol.h"

static bool confirm(bool to_pc) { return answer_yes(to_pc); }

#ifdef _WIN32
static SOCKET peer;
static size_t read_clip(char *text) {
    if (!OpenClipboard(NULL)) return 0;
    HANDLE data = GetClipboardData(CF_UNICODETEXT);
    const WCHAR *src = data ? GlobalLock(data) : NULL;
    int n = 0;
    if (src) {
        size_t cap = GlobalSize(data) / sizeof(WCHAR);
        size_t len = 0;
        while (len < cap && len <= CLIP_LIMIT && src[len]) len++;
        if (len && len < cap && len <= CLIP_LIMIT)
            n = WideCharToMultiByte(CP_UTF8, WC_ERR_INVALID_CHARS, src, (int)len,
                                    text, CLIP_LIMIT, NULL, NULL);
        GlobalUnlock(data);
    }
    CloseClipboard();
    return (size_t)n;
}
static bool write_clip(const char *text, size_t n) {
    int count = MultiByteToWideChar(CP_UTF8, MB_ERR_INVALID_CHARS, text, (int)n, NULL, 0);
    if (!count) return false;
    HGLOBAL data = GlobalAlloc(GMEM_MOVEABLE | GMEM_ZEROINIT, (count + 1) * sizeof(WCHAR));
    if (!data) return false;
    WCHAR *dest = GlobalLock(data);
    bool ok = dest && MultiByteToWideChar(CP_UTF8, MB_ERR_INVALID_CHARS, text, (int)n, dest, count) == count;
    if (dest) GlobalUnlock(data);
    HWND window = CreateWindowW(L"STATIC", L"robotou", 0, 0, 0, 0, 0,
                                 HWND_MESSAGE, NULL, GetModuleHandleW(NULL), NULL);
    if (ok && window && OpenClipboard(window)) {
        ok = EmptyClipboard() && SetClipboardData(CF_UNICODETEXT, data);
        CloseClipboard();
    } else ok = false;
    if (window) DestroyWindow(window);
    if (!ok) GlobalFree(data);
    return ok;
}
static int transfer(const char *address) {
    WSADATA wsa;
    if (WSAStartup(MAKEWORD(2, 2), &wsa)) return 1;
    SOCKADDR_BTH dest = {0};
    dest.addressFamily = AF_BTH;
    dest.serviceClassId = (GUID){0xcf6e01b5,0x9b9e,0x4e18,{0xa3,0xdc,0xd1,0x6a,0x16,0x62,0xb1,0x9b}};
    for (int i = 0; i < 6; i++) dest.btAddr = dest.btAddr * 256 + strtoul(address + i * 3, NULL, 16);
    peer = socket(AF_BTH, SOCK_STREAM, BTHPROTO_RFCOMM);
    int status = 1;
    if (peer != INVALID_SOCKET) {
        DWORD ms = 90000;
        setsockopt(peer, SOL_SOCKET, SO_RCVTIMEO, (const char *)&ms, sizeof ms);
        setsockopt(peer, SOL_SOCKET, SO_SNDTIMEO, (const char *)&ms, sizeof ms);
        if (!connect(peer, (struct sockaddr *)&dest, sizeof dest)) status = exchange();
        closesocket(peer);
    }
    WSACleanup();
    return status;
}
#else
static int peer;
static bool wayland(void) {
    const char *value = getenv("WAYLAND_DISPLAY");
    return value && *value;
}
static size_t read_clip(char *text) {
    FILE *reader = popen(wayland() ? "wl-paste --no-newline --type text" :
                        "xclip -selection clipboard -t UTF8_STRING -o", "r");
    if (!reader) return 0;
    size_t n = fread(text, 1, CLIP_LIMIT + 1, reader);
    bool ok = !ferror(reader);
    return pclose(reader) || !ok ? 0 : n;
}
static bool write_clip(const char *text, size_t n) {
    FILE *writer = popen(wayland() ? "wl-copy --type 'text/plain;charset=utf-8'" :
                         "xclip -selection clipboard -t UTF8_STRING -i", "w");
    if (!writer) return false;
    bool ok = fwrite(text, 1, n, writer) == n;
    return !pclose(writer) && ok;
}
static unsigned find_channel(FILE *sdp) {
    char line[1024];
    bool match = false;
    while (fgets(line, sizeof line, sdp)) {
        if (!strncmp(line, "Service RecHandle:", 18) || !strncmp(line, "Service Name:", 13)) match = false;
        if (strstr(line, CLIP_SERVICE)) match = true;
        unsigned channel;
        if (match && sscanf(line, " Channel: %u", &channel) == 1 && channel > 0 && channel <= 30)
            return channel;
    }
    return 0;
}
static int transfer(const char *address) {
    // Linux RFCOMM ABI. SDP discovery is limited to the address supplied by the user.
    struct { sa_family_t family; unsigned char addr[6], channel; } dest = {0};
    dest.family = AF_BLUETOOTH;
    for (int i = 0; i < 6; i++) dest.addr[5-i] = (unsigned char)strtoul(address + i * 3, NULL, 16);
    char cmd[80];
    if (!valid_address(address)) return 1;
    snprintf(cmd, sizeof cmd, "LC_ALL=C sdptool browse %s", address);
    FILE *sdp = popen(cmd, "r");
    if (!sdp) return 1;
    dest.channel = (unsigned char)find_channel(sdp);
    pclose(sdp);
    if (!dest.channel) return 1;
    signal(SIGPIPE, SIG_IGN);
    peer = socket(AF_BLUETOOTH, SOCK_STREAM | SOCK_CLOEXEC, 3); // BTPROTO_RFCOMM
    if (peer < 0) return 1;
    struct timeval timeout = {90, 0};
    setsockopt(peer, SOL_SOCKET, SO_RCVTIMEO, &timeout, sizeof timeout);
    setsockopt(peer, SOL_SOCKET, SO_SNDTIMEO, &timeout, sizeof timeout);
    int status = connect(peer, (struct sockaddr *)&dest, sizeof dest) ? 1 : exchange();
    close(peer);
    return status;
}
#endif

static bool receive_all(void *bytes, size_t n) {
    char *p = bytes;
    while (n) {
        int got = recv(peer, p, (int)n, 0);
        if (got <= 0) return false;
        n -= got;
        p += got;
    }
    return true;
}
static bool send_all(const void *bytes, size_t n) {
    const char *p = bytes;
    while (n) {
        int sent = send(peer, p, (int)n, 0);
        if (sent <= 0) return false;
        n -= sent;
        p += sent;
    }
    return true;
}
int main(int argc, char **argv) { return run_clip(argc, argv, transfer); }
