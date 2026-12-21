# USB 键鼠和双摇杆手柄

[English](#english)

0.8.10 支持通过手机系统已配置的 [Linux HID Gadget](https://docs.kernel.org/usb/gadget_hid.html) 发送输入。电脑使用系统的标准 HID 驱动，无需安装助手。手机不需要 USB 网络共享或 USB 调试。

**多数原厂系统没有向普通应用开放这些节点。** 安装 APK 无法让系统新增 HID 接口。应用不会申请 Root、修改 USB 配置，也不会自动切换到网络或蓝牙。

1. 用数据线将手机接到电脑，手机作为 USB 外设。在工具箱打开「USB 键鼠」或「USB 手柄」。
2. 0.8.7 起，缺少节点或写入权限时，工具箱隐藏对应入口。键鼠和手柄分别检查。系统配置变化后，收起再展开工具箱即可刷新。已进入页面后若节点失效，仍可点「重新检测」。
3. 应用只检查设备文件及写入权限。确认手机系统配置与下表一致后点「启用」。电脑识别由系统的 USB 配置决定，页面启用成功只表示本地接口已接受写入。
4. 键鼠支持拖动、触摸板和速度调节。手柄支持两个摇杆和 16 个按键，适用于识别通用 HID 手柄的游戏，不提供 XInput。点 ■ 或离开页面停止输入。连接中断可能在下一次写入时才被发现。

## 系统接口

每个节点对应一个独立的 HID 接口。使用普通报告协议，subclass 和 protocol 均为 0。下表给出 report_length 和 report_desc 的十六进制内容。每条输入报告直接从第一个数据字节开始，无报告 ID 前缀。键鼠需同时具备前两个节点，手柄仅使用第三个。

| 设备 / Device | 节点 / Node | 字节 / Bytes | 描述符 / Descriptor | 布局 / Layout |
| --- | --- | ---: | --- | --- |
| 键盘 / Keyboard | `/dev/hidg0` | 8 | [keyboard.hex](usb-hid/keyboard.hex) | Modifiers, 0, 6 usages |
| 鼠标 / Mouse | `/dev/hidg1` | 4 | [mouse.hex](usb-hid/mouse.hex) | Buttons, ΔX, ΔY, wheel |
| 手柄 / Gamepad | `/dev/hidg2` | 6 | [gamepad.hex](usb-hid/gamepad.hex) | Buttons (low, high), X, Y, Rx, Ry |

手柄按位从低到高依次为 A、B、X、Y、L1、R1、L2、R2、Select、Start、L3、R3、上、下、左、右。四个轴取值 −127 到 127，中心为 0。USB 键盘不读取电脑返回的指示灯状态。

## English

In 0.8.10, connect the phone as a USB peripheral with a data cable and open **USB input** or **USB gamepad** under Tools. The computer uses its standard HID driver. No helper, tethering or USB debugging is required.

Most stock phones do not expose writable [HID Gadget](https://docs.kernel.org/usb/gadget_hid.html) nodes to apps. Installing the APK cannot add them. From 0.8.7, Tools hides each USB option if its nodes are missing or inaccessible. Collapse and reopen Tools to refresh after a configuration change. The app does not request root, configure USB or fall back to Bluetooth or the network.

Confirm the phone uses the interfaces in the table before tapping **Enable**. Each has subclass and protocol 0 and one unnumbered input report. The linked files encode report descriptors in hex. Keyboard and mouse require both of the first two nodes. The gamepad uses the third alone. A successful write does not verify the descriptor or host recognition. Tap ■ or leave to stop. A disconnect may only appear on the next write.

Gamepad bits from low to high are A, B, X, Y, L1, R1, L2, R2, Select, Start, L3, R3, up, down, left and right. Stick axes range from −127 to 127 with zero at rest. Games must support generic HID gamepads. XInput and USB keyboard LED feedback are unavailable.
