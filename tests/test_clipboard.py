import socket
import struct
import unittest
from unittest.mock import Mock
from tools import robotou_clipboard as clip


class ClipboardTest(unittest.TestCase):
    def setUp(self):
        self.pc, self.phone = socket.socketpair()
        for peer in self.pc, self.phone:
            peer.settimeout(1)
            self.addCleanup(peer.close)
        self.text = "中文\n👋".encode()
        self.frame = struct.pack(">I", len(self.text)) + self.text
        self.desktop = Mock(return_value=self.text)

    def test_receive(self):
        self.phone.sendall(b"RTC1P" + self.frame)
        self.assertTrue(clip.exchange(self.pc, lambda prompt: "y", self.desktop))
        self.desktop.assert_called_once_with(True, self.text)
        self.assertEqual(clip.exact(self.phone, 2), b"YK")

    def test_send(self):
        self.phone.sendall(b"RTC1GK")
        self.assertTrue(clip.exchange(self.pc, lambda prompt: "Y", self.desktop))
        self.desktop.assert_called_once_with(False)
        self.assertEqual(clip.exact(self.phone, 1 + len(self.frame)), b"Y" + self.frame)

    def test_cancel(self):
        self.phone.sendall(b"RTC1G")
        self.assertFalse(clip.exchange(self.pc, lambda prompt: "", self.desktop))
        self.desktop.assert_not_called()
        self.assertEqual(self.phone.recv(10), b"N")

    def test_invalid(self):
        self.phone.sendall(b"RTC1P" + struct.pack(">I", 65537))
        with self.assertRaises(ValueError):
            clip.exchange(self.pc, lambda prompt: "y", self.desktop)
        self.desktop.assert_not_called()
        for invalid in (b"", b"\x00", b"\xff", b"a" * 65537):
            with self.assertRaises(ValueError):
                clip.validate(invalid)

    def test_targets(self):
        records = f"Service RecHandle: 1\n Channel: 2\nService RecHandle: 2\n UUID 128: {clip.SERVICE}\n  Channel: 15\n"
        self.assertEqual(clip.linux_channel(records), 15)
        with self.assertRaises(RuntimeError):
            clip.linux_channel(records.replace("15", "31"))
        addr = clip.windows_address("00:11:22:33:44:55")
        self.assertEqual(len(addr), 30)
        self.assertEqual(addr[:10], bytes.fromhex("20005544332211000000"))
        self.assertEqual(addr[10:26], clip.SERVICE.bytes_le)
