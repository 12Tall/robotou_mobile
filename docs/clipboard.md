# 跨设备剪贴板 / Cross-device clipboard

**0.8.10**　在已连接的 SSH 会话中选择「••• → 剪贴板」。远端需能访问桌面剪贴板，并提供 wl-clipboard、xclip 或 macOS 的 pbcopy 和 pbpaste。蓝牙键鼠不读取剪贴板。

**0.8.10**　Choose **••• → Clipboard** in an active SSH session. The remote shell needs desktop clipboard access and wl-clipboard, xclip, or pbcopy and pbpaste. Bluetooth input does not read clipboard text.

## 旧版蓝牙助手 / Legacy Bluetooth helper (0.7.0–0.8.0)

以下安装步骤仅适用于 0.7.0 至 0.8.0。蓝牙配对时的安装提示可以跳过，助手不会自动安装或在后台监控剪贴板。请先检查当前内容，尤其是刚从密码管理器复制的文字。

## 在电脑安装 / Install on the computer

用当前桌面账号运行对应命令。请先查看 [PowerShell 脚本](../tools/install-clipboard.ps1) 或 [Shell 脚本](../tools/install-clipboard.sh)。它们从 [0.7.0 发布页](https://github.com/12Tall/robotou_mobile/releases/tag/android-v0.7.0) 下载程序并核对 SHA-256，无需管理员权限。

Review the scripts above before running the command for your desktop as a regular user. Each installer checks the binary against the SHA-256 digest pinned in the script. Pairing never runs these commands.

### Windows 10/11 x64 · PowerShell

```powershell
irm https://raw.githubusercontent.com/12Tall/robotou_mobile/android-v0.7.0/tools/install-clipboard.ps1 | iex
```

也可以从发布页下载 `robotou-clipboard-windows-x86_64-setup.exe`。安装后在开始菜单打开 **robotou Clipboard**，通过「设置 → 已安装的应用」卸载。安装包尚无 Authenticode 签名。

### Linux x86_64 · macOS 12+ (Intel / Apple silicon)

```sh
curl -fsSL https://raw.githubusercontent.com/12Tall/robotou_mobile/android-v0.7.0/tools/install-clipboard.sh | sh
```

助手安装到 `~/.local/bin/robotou-clipboard`，删除该文件即可卸载。Linux 需要 glibc 2.34+、BlueZ 的 `sdptool`，以及 Wayland 的 `wl-clipboard` 或 X11 的 `xclip`。macOS 通用程序使用临时签名，未获 Apple 公证。如果系统阻止运行，可用下方 SSH 方式。

## 蓝牙助手 · 每次传输

1. 手机在「蓝牙键盘与鼠标」或「手柄」中启用模拟，选择「设备」完成配对，核对标记 ✓ 的电脑。切到浏览器查看说明后可能需要重新启用。
2. 点「剪贴板 → 蓝牙助手」，选择「发送到电脑」或「从电脑接收」。发送前核对预览。手机只接受所选已配对电脑的一次连接，切换目标、退出或超时即取消。
3. 在 90 秒内打开 Windows 开始菜单中的助手并输入**手机的经典蓝牙地址**。Linux 和 macOS 在已登录的桌面终端执行下方命令，替换示例地址。地址可在「关于手机 → 状态」查找，Linux 上也可查看 `bluetoothctl devices Paired`。
4. 核对传输方向，电脑端输入 `y` 同意，直接回车拒绝。电脑收到后会替换当前剪贴板。手机收到后先显示预览，点「复制」才替换手机剪贴板。

```sh
~/.local/bin/robotou-clipboard AA:BB:CC:DD:EE:FF
```

手机预览只显示前 256 个 UTF-16 单元，实际传输完整文本。单次上限为 64 KiB，不支持空文本、NUL、图片或文件。助手每次传输后退出。Windows 和 Linux 也可在 Python 3.10+ 下运行 [Python 版](../tools/robotou_clipboard.py)，参数同上。

蓝牙助手使用独立的 [Android RFCOMM 服务](https://developer.android.com/develop/connectivity/bluetooth/connect-bluetooth-devices)。如果设备无法同时使用蓝牙 HID 和 RFCOMM，请使用 SSH。

## 不安装助手

- **模拟输入**　手机点「剪贴板 → 模拟美式键盘输入」，先在电脑选好输入框并切到美式键盘，确认预览后发送。单向输入最多 512 个单行可打印 ASCII 字符，可随时取消。不会读取或修改电脑剪贴板。
- **SSH**　在线会话的「••• → 剪贴板」或主机页「剪贴板 → SSH」可以收发 UTF-8 文本。复用当前已验证的会话，通过独立通道读写桌面剪贴板。Linux 需该账号已有可访问的 Wayland 或 X11 桌面环境及上述工具，macOS 需能调用 `pbcopy` 和 `pbpaste`。普通无桌面服务器、无图形会话权限的 SSH 账号和 Windows 默认 SSH Shell 请改用蓝牙助手。无需修改显示服务访问控制。

## English

Windows users can also download the x64 installer directly. Start **robotou Clipboard** from the Start menu and uninstall it from Installed apps. The installer has no Authenticode signature. On Linux, use glibc 2.34+, BlueZ with `sdptool` and either `wl-clipboard` (Wayland) or `xclip` (X11). The universal macOS build is ad hoc signed and has no Apple notarization. On Linux or macOS delete `~/.local/bin/robotou-clipboard` to uninstall. Use SSH if your system blocks the helper.

1. On Android, enable Bluetooth input and select the paired computer under **Devices**. Check the ✓ mark. The optional setup prompt can be skipped.
2. Choose **Clipboard → Bluetooth helper** and the direction. Review outgoing text. Within 90 seconds launch the Windows shortcut or run the example command above on Linux or macOS. Supply the **phone’s Classic Bluetooth address** from its device status screen.
3. Type `y` to allow this transfer or press Enter to decline. Receiving on the computer replaces its clipboard. On Android, review the preview and choose **Copy**. Each transfer carries up to 64 KiB of non-empty UTF-8 text without NUL. The phone preview shows up to 256 UTF-16 units.
4. The helper exits after one exchange. Repeat steps 2–3 as needed. Neither device runs a background clipboard monitor. Check clipboard contents for sensitive information before sending.

**Type text as US keys** sends up to 512 printable ASCII characters to the focused field using the US layout. It leaves the computer clipboard alone. **Clipboard** in an online SSH session supports two-way text without Bluetooth if the remote shell already has access to a Linux desktop with the tools above or macOS with `pbcopy` and `pbpaste`. Use the Bluetooth helper for the default Windows SSH shell.
