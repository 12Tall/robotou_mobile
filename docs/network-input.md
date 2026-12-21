# 工具箱 · USB / Wi-Fi 键鼠

[English](#english)

在主机页点「工具箱」可以折叠或展开，应用会记住选择。手机默认显示蓝牙键鼠和 USB / Wi-Fi 键鼠。平板保留系统旋转和原有会话侧栏。蓝牙键鼠无需电脑助手。USB 连接使用网络共享，电脑端需打开助手。

| 入口 | 用途 | 需要电脑助手吗 |
| --- | --- | --- |
| 蓝牙键鼠 | 作为蓝牙 HID 设备发送输入，不传桌面 | 不需要 |
| USB / Wi-Fi 键鼠 | 只传输入和按键状态 | 需要 |
| 电脑镜像（实验） | 看主屏幕并控制鼠标键盘 | 需要，每次在电脑端单独允许 |
| 串口调试（实验） | 默认手机 OTG 直连，也可切到电脑串口 | 仅电脑串口需要 |

## 连接电脑助手

1. 在 [0.8.4 发布页](https://github.com/12Tall/robotou_mobile/releases/tag/android-v0.8.4) 下载 `robotou-android-0.8.4.apk` 和与电脑匹配的 `robotou-remote` 压缩包。
2. 选一条连接路径。USB 线可以是普通 USB-A 转 Type-C、Micro-USB 或双 Type-C，须能传数据。插上后在手机系统设置打开 **USB 网络共享**。电脑可能把它当成上网线路，请留意移动数据和运营商限制。也可将两端接入同一个局域网，电脑用网线、手机用 Wi-Fi 即可。兼容的手机有线网卡也可以使用。Mac 建议走局域网，参见 [Android 网络共享说明](https://support.google.com/android/answer/9059108?hl=zh-Hans)。
3. 在电脑上完整解压对应平台的包。运行下表列出的程序，选择连接手机的 IPv4 地址。开启 USB 共享后可点「刷新」切换到新网卡。避免选 VPN 或虚拟机网卡。仅在信任的本地网络上允许助手通信。
4. 手机上点「USB / Wi-Fi 键鼠」「电脑镜像」或「串口调试 → 电脑串口 → 连接」。点「扫码」扫描电脑上的二维码，或选中发现的电脑地址，填入电脑上显示的 16 位十六进制配对码。没发现设备时可直接填写 IP。相机权限仅扫码需要。
5. 核对两端的六位数字，完全相同时才在电脑上允许。使用网络键鼠时，手机顶部显示当前地址和每秒更新的往返时间。单指移动，双指滚动，左中右键可与触控板配合拖动。顶部默认选中「拖动」。像推摇杆一样向外推即可持续移动，回中或抬手即停。点「?」调节拖动灵敏度、速度下限和上限。签名时切到「触摸板」，按住左键划写，手停光标即停。ABC、#+= 和 Fn 切换键区。文字由电脑键盘布局和输入法解释。
6. 点 ■、退出手机控制页或关闭电脑助手即可断开。点「设备」可以换电脑。每次配对重新确认，电脑助手不常驻。断开后点「重新配对」以生成新码。

| 电脑 | 解压后打开 | 限制 |
| --- | --- | --- |
| Windows x64 | `Robotou/Robotou.exe` | 使用普通桌面权限。Windows 可能提醒程序未签名。 |
| Linux x64 | `Robotou/bin/Robotou` | 需要 X11 图形会话及系统图形库。暂不支持原生 Wayland。 |
| macOS Apple silicon / Intel | 对应架构的 `Robotou.app` | 控制输入需允许「辅助功能」，镜像另需允许屏幕录制。安装包未公证，系统可能阻止运行。 |

安装包内含 Java 17 运行环境。输入作用于当前桌面焦点，部分系统专用键、左右修饰键区分和组合键的行为可能与蓝牙 HID 不同。网络输入不支持登录前、BIOS 或安全桌面。若希望免装电脑助手，可使用蓝牙键鼠。

## 配对与故障排查

- 仅接受私有或链路本地 IPv4。电脑监听选中地址的 TCP 48126，在等待配对时通过 UDP 48126 公告服务。广播只提供地址提示，Wi-Fi 客户端隔离、访客网络或防火墙可能阻止发现或连接。无需公网端口转发。
- 二维码包含地址和一次会话的完整证书 SHA-256 指纹。手动输入使用指纹的前 16 个十六进制字符。手机通过 TLS 核对证书，电脑需在 45 秒内确认。不要接受未发起的连接或数字不匹配的请求。
- 响应超时、断线或队列拥塞会终止连接。助手会尝试释放仍按住的键和鼠标按钮。停止配对并重新打开即可换码。
- 手动输入可用但扫码失败时，请检查相机权限、对焦与屏幕亮度。扫码图像只在手机上解码。只有电脑镜像会共享屏幕。

## GitHub 版实验功能

电脑镜像与串口调试默认关闭。在「设置 → 关于」短时间内连点版本号 7 次可开启，再点 7 次可关闭。只改变本机入口，任何连接仍需单独授权。Play 版不提供此开关。

### 串口调试

- **USB OTG**　用支持 USB Host 的安卓设备和 OTG 数据线接开发板或 USB 转串口适配器，点「连接」选择端口并授权。App 自带[串口驱动](https://github.com/mik3y/usb-serial-for-android)，包括常见的 CDC ACM、CH34x、CP210x、FTDI 等。具体支持取决于芯片、供电和手机。无需电脑、电脑驱动、Root 或 USB 调试。
- **电脑串口**　设备插在电脑时，电脑系统必须先识别该设备，必要时安装厂商驱动并授权端口访问。手机选择「电脑串口」，设置波特率并连接。按下文配对，核对数字后在电脑助手上选择具体端口并允许读写。普通数据线可承载 USB 网络共享，手机不会直接出现在电脑的 COM 口列表里。
- 固定 8N1，默认 115200。文本按 UTF-8 发送，可选 CRLF、LF、CR 或无换行。HEX 模式输入成对的十六进制字节，不追加换行。勾选「回显」会显示本地写入的 TX，RX 来自串口。应用不会自动把 RX 发回去。单次最多 4096 字节。日志仅保留最近约 32K 字符，离开页面会断开。
- 连接失败时检查端口是否被其他程序占用、设备权限和波特率。每次只接入一台设备，断开后再切换模式。

### 电脑镜像

点击「电脑镜像」，按下文配对。在电脑确认共享前，先隐藏敏感窗口和通知。横屏中间显示主屏幕，单指移动指针、双指滚动，一侧为鼠标三键，另一侧为停止、缩放和键盘。左手模式交换两侧。键盘展开后默认跟随指针放大，点 1× 恢复全图，返回键先收起键盘。电脑端点停止、最小化共享条或关闭窗口即可停止。图像上限 1280 × 900、12 帧/秒，适合看终端和轻量操作。普通网络键鼠连接不会升级为镜像，切换功能需重新确认。

## English

Install the APK and extract the matching robotou-remote archive from [0.8.4](https://github.com/12Tall/robotou_mobile/releases/tag/android-v0.8.4). Tap **Tools** to expand or collapse the shortcuts.

PC mirror and serial console are experimental and hidden by default in the GitHub edition. Tap the version number seven times under Settings → About to show or hide them. This switch is unavailable in the Play edition.

**Serial console** defaults to USB OTG. Choose a supported USB serial adapter or development board on a USB Host capable phone and grant device access. Drivers are built in. No computer is required. For a device connected to your computer, select **PC port**, choose the baud rate and connect to the helper. Select and approve the port on the computer. Its OS must recognize the port and allow access. USB tethering provides a network link without creating a new COM port.

Default settings are 115200 8N1. Choose CRLF, LF, CR or no line ending for UTF-8 text. HEX sends pairs of digits as bytes without a suffix. Echo shows local writes as TX. RX is incoming data. Up to 4096 bytes per send and approximately 32K recent characters in memory.

**PC mirror** requires separate confirmation to share the entire main display and control input. Hide private windows and notifications first. Slide on the landscape view to move the pointer, use two fingers to scroll and tap the keyboard icon to type. Toggle between following the pointer and the full view. Back collapses the keyboard. Left-handed mode swaps the two sidebars. Stop or minimize the sharing strip to end sharing. On macOS allow Screen Recording as well as Accessibility.

**Desktop setup**　Extract the entire desktop archive and open `Robotou.exe` on Windows x64, `bin/Robotou` on Linux x64 (X11 only) or `Robotou.app` on macOS (choose Apple silicon or Intel and grant Accessibility access). The desktop bundles include a runtime. Unsigned or unnotarized builds may be blocked by the OS.

Use the same trusted LAN, wired or wireless, or connect a regular USB data cable and enable **USB tethering** on Android. This may route computer traffic through mobile data. Prefer a LAN for Mac. Select the corresponding private IPv4 address in the helper. Refresh after enabling USB tethering.

Choose **USB / Wi-Fi input**, **PC mirror** or **Serial console → PC port → Connect**. Scan the QR locally or enter the IP and the 16 hexadecimal characters shown on the computer. Discovery is optional. Verify the matching six digits on both screens before allowing input on the computer. TLS pins the ephemeral certificate using its full SHA-256 fingerprint for QR pairing or its first 16 hex digits for manual pairing. Discovery uses UDP 48126 and input uses TCP 48126 on the chosen interface. No port forwarding is needed.

Network input shows round-trip time. Move with one finger, scroll with two, or hold a mouse button while dragging. In **Drag** mode (default), push like a joystick for continuous movement. Return to the center or lift to stop. Adjust drag sensitivity and both speed limits under **?**. For signatures, select **Touchpad** in the top bar and hold the left button while drawing. Use the desktop keyboard layout and IME. Ordinary network input never shares the screen. Version 0.8.4 keeps clipboard transfer in active SSH sessions. Tap ■, leave the control screen or close the desktop window to disconnect. Pair again to reconnect. Use Bluetooth for computers without a helper.

## 构建 / Build

With JDK 17, Android SDK 35 and the prepared native dependencies from the README, run from the project root.

```sh
./gradlew -PnetworkPreview :native:assembleDebug :native:assembleDebugAndroidTest
./gradlew -p desktop test packageAssistant
```

The preview flag only changes the debug package ID and launcher label. The Android files are in `native/build/outputs/apk`. The platform-specific desktop image is in `desktop/build/portable`. The desktop build can run independently of the Android SDK.

For cross-packaging on Linux, build `./gradlew -p desktop installDist` first. Obtain the matching Temurin 17 JRE archives from [Adoptium](https://github.com/adoptium/temurin17-binaries/releases/tag/jdk-17.0.21.1%2B2), named locally as `windows-x64.archive`, `mac-x64.archive` and `mac-aarch64.archive`. With MinGW-w64 installed, run `python3 desktop/portable.py /path/to/archives`. The script verifies the pinned digests. Output goes to `desktop/build/distributions`.

The optional `:desktop:phoneFixture` test listens on loopback only. After installing both preview debug APKs on an Android emulator, run the fixture and then pass the generated pairing code to the instrumentation runner in another terminal.

```sh
adb shell am instrument -w -e networkPin "$(cat desktop/build/fixture-pin)" \
  io.github.robotou.ssh.nativeui.preview.test/io.github.robotou.ssh.NativeSmoke
```

The fixture refuses an incorrect fingerprint and checks test key and mouse reports without operating the real desktop.
