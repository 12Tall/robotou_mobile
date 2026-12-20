CFLAGS = -std=c11 -Wall -Wextra -Werror -O2
WINCC ?= x86_64-w64-mingw32-gcc
.PHONY: linux windows macos test
build:
	mkdir -p build
test: | build
	$(CC) $(CFLAGS) test.c -o build/test
	build/test
linux: | build
	$(CC) $(CFLAGS) -s clipboard.c -o build/robotou-clipboard-linux-x86_64
windows: | build
	$(WINCC) $(CFLAGS) -s clipboard.c -o build/robotou-clipboard.exe -lws2_32 -luser32
	makensis -V2 installer.nsi
macos: | build
	clang -O2 -Wall -fobjc-arc -arch arm64 -arch x86_64 -mmacosx-version-min=12.0 -framework AppKit -framework IOBluetooth -Wl,-sectcreate,__TEXT,__info_plist,Info.plist mac.m -o build/robotou-clipboard-macos-universal
	codesign --force --sign - build/robotou-clipboard-macos-universal
