#!/usr/bin/env python3
"""A single user-confirmed Bluetooth clipboard exchange with a paired phone."""
import argparse
import ctypes
import os
import re
import socket
import struct
import subprocess
import sys
import uuid

SERVICE = uuid.UUID("cf6e01b5-9b9e-4e18-a3dc-d16a1662b19b")
LIMIT = 65536


def validate(data):
    if not 0 < len(data) <= LIMIT or b"\0" in data:
        raise ValueError("Expected 1–65536 bytes of UTF-8 text without NUL.")
    data.decode("utf-8", "strict")
    return data


def desktop(put, data=None):
    """Never place clipboard text in a command line or interpret it as code."""
    if sys.platform == "win32":
        action = (
            "$s=[Console]::OpenStandardInput();$m=New-Object IO.MemoryStream;"
            "$s.CopyTo($m);[Windows.Forms.Clipboard]::SetText([Text.Encoding]::UTF8.GetString($m.ToArray()))"
            if put else
            "$b=[Text.Encoding]::UTF8.GetBytes([Windows.Forms.Clipboard]::GetText());"
            "[Console]::OpenStandardOutput().Write($b,0,$b.Length)"
        )
        command = ["powershell.exe", "-NoProfile", "-NonInteractive", "-STA", "-Command",
                   "$ErrorActionPreference='Stop';Add-Type -AssemblyName System.Windows.Forms;" + action]
    elif os.environ.get("WAYLAND_DISPLAY"):
        command = (["wl-copy", "--type", "text/plain;charset=utf-8"] if put else
                   ["wl-paste", "--no-newline", "--type", "text"])
    elif os.environ.get("DISPLAY"):
        command = ["xclip", "-selection", "clipboard", "-t", "UTF8_STRING", "-i" if put else "-o"]
    else:
        raise RuntimeError("Run from the logged-in graphical desktop.")
    if put:
        subprocess.run(command, input=validate(data), check=True, timeout=10,
                       stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        return
    with subprocess.Popen(command, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL) as proc:
        text = proc.stdout.read(LIMIT + 1)
        if len(text) > LIMIT:
            proc.kill()
            raise ValueError("Clipboard exceeds 64 KiB.")
        if proc.wait(timeout=10):
            raise RuntimeError("Could not read desktop clipboard.")
        return validate(text)


def linux_channel(records):
    for record in re.split(r"(?m)(?=^Service RecHandle:)", records):
        if str(SERVICE) in record.lower():
            channel = re.search(r"(?m)^\s*Channel:\s*(\d+)\s*$", record)
            if channel and 1 <= int(channel[1]) <= 30:
                return int(channel[1])
    raise RuntimeError("No robotou clipboard service. Start a transfer on the phone first.")


def windows_address(address):
    # Packed SOCKADDR_BTH with port zero asks Winsock to resolve the service UUID.
    return struct.pack("<HQ16sI", 32, int(address.replace(":", ""), 16), SERVICE.bytes_le, 0)


def connect(address):
    if sys.platform == "win32":
        client = socket.socket(32, socket.SOCK_STREAM, 3)  # AF_BTH, BTHPROTO_RFCOMM
        try:
            ws = ctypes.WinDLL("Ws2_32.dll")
            call = ws.connect
            call.argtypes = (ctypes.c_size_t, ctypes.c_char_p, ctypes.c_int)
            addr = windows_address(address)
            if call(client.fileno(), addr, len(addr)):
                raise ctypes.WinError(ws.WSAGetLastError())
        except BaseException:
            client.close()
            raise
    elif sys.platform.startswith("linux"):
        result = subprocess.run(["sdptool", "browse", address], stdout=subprocess.PIPE,
                                check=True, timeout=15, env={**os.environ, "LC_ALL": "C"})
        channel = linux_channel(result.stdout.decode("utf-8", "replace"))
        client = socket.socket(socket.AF_BLUETOOTH, socket.SOCK_STREAM, socket.BTPROTO_RFCOMM)
        try:
            client.settimeout(15)
            client.connect((address, channel))
        except BaseException:
            client.close()
            raise
    else:
        raise RuntimeError("Supported desktops: Windows and Linux.")
    client.settimeout(90)
    return client


def exact(peer, size):
    data = bytearray()
    while len(data) < size:
        chunk = peer.recv(size - len(data))
        if not chunk:
            raise ConnectionError("Transfer interrupted.")
        data.extend(chunk)
    return bytes(data)


def exchange(peer, confirm=input, clipboard=desktop):
    request = exact(peer, 5)
    if request not in (b"RTC1P", b"RTC1G"):
        raise ValueError("Unrecognized request.")
    put = request == b"RTC1P"
    question = ("Replace this computer’s clipboard with text from the phone?" if put
                else "Send this computer’s clipboard text to the phone?")
    if confirm(question + " [y/N] ").strip().lower() != "y":
        peer.sendall(b"N")
        return False
    if put:
        peer.sendall(b"Y")
        size, = struct.unpack(">I", exact(peer, 4))
        if not 0 < size <= LIMIT:
            raise ValueError("Invalid clipboard size.")
        clipboard(True, validate(exact(peer, size)))
        peer.sendall(b"K")
    else:
        data = validate(clipboard(False))
        peer.sendall(b"Y" + struct.pack(">I", len(data)) + data)
        if exact(peer, 1) != b"K":
            raise ConnectionError("Missing receipt.")
    return True


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("phone", help="paired phone address, e.g. AA:BB:CC:DD:EE:FF")
    args = parser.parse_args()
    if not re.fullmatch(r"(?:[0-9a-fA-F]{2}:){5}[0-9a-fA-F]{2}", args.phone):
        parser.error("Use the Bluetooth address of the selected phone.")
    print("Connecting to", args.phone)
    try:
        with connect(args.phone) as peer:
            print("Transferred." if exchange(peer) else "Cancelled.")
    except (OSError, ValueError, EOFError, subprocess.SubprocessError, RuntimeError) as error:
        print("Transfer failed.", type(error).__name__,
              "Check pairing, the phone transfer prompt and desktop dependencies.", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
