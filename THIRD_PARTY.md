# 第三方许可与来源 / Third-party notices

本页只列出外部组件的来源和许可。项目没有在此为 robotou Mobile 自有代码、图标、打赏码或独立服务端授予新许可。
这些组件各自的许可仍然适用。可在原生应用的「设置 → 第三方许可与来源」中离线阅读声明和条款。

This inventory covers external components. It grants no new license for robotou Mobile, its artwork, payment codes or the separate server. Each component retains its own terms. In the native client, open **Settings → Third-party licenses** to read the bundled notices offline.

## 原生客户端 / Native client

| 组件 / Component | 来源和许可 / Source and terms |
| --- | --- |
| [commonmark-java 0.24.0](https://github.com/commonmark/commonmark-java) | [BSD-2-Clause](native/src/main/assets/commonmark-LICENSE.txt) |
| [jsoup 1.21.2](https://jsoup.org/) | [MIT](native/src/main/assets/jsoup-LICENSE.txt) |
| Termux v0.118.3 | [Upstream license and exceptions](https://github.com/termux/termux-app/blob/v0.118.3/LICENSE.md) · [GPL-3.0-only](native/src/main/assets/GPL-3.0-only.txt) · [Apache-2.0](native/src/main/assets/Apache-2.0.txt) |
| WcWidth | [jquast/wcwidth](https://github.com/jquast/wcwidth) · [MIT and Markus Kuhn notice](native/src/main/assets/wcwidth-LICENSE.txt) |
| [JSch 2.28.9](https://github.com/mwiede/jsch) | [BSD-style license](app/src/main/assets/jsch-LICENSE.txt) · [JZlib](app/src/main/assets/JZlib-LICENSE.txt) · [jBCrypt](app/src/main/assets/jBCrypt-LICENSE.txt) |
| [Bouncy Castle bcprov-jdk18on 1.83](https://www.bouncycastle.org/about/license/) | [Bouncy Castle license](app/src/main/assets/bc-LICENSE.txt) |
| [robotou v0.8.1](https://github.com/12Tall/robotou/tree/v0.8.1) | [Linux archives](https://github.com/12Tall/robotou/releases/tag/v0.8.1) · [Checksums and preparation](prepare-servers.py) |

[构建脚本](prepare-native.py)校验 Termux 源码压缩包，选取 terminal-emulator 的九个 Java 类和 terminal-view 的 TerminalRenderer。上游将仓库标为 GPL-3.0-only，并说明源自 [Android Terminal Emulator](https://github.com/jackpal/Android-Terminal-Emulator) 的代码适用 Apache-2.0。请按具体代码来源核实例外范围。终端改动见[随包声明](native/src/main/assets/NOTICE.txt)。原始归档由脚本按版本和摘要定位。

The [build script](prepare-native.py) verifies the Termux archive and selects nine Java classes from terminal-emulator and TerminalRenderer from terminal-view. Termux specifies GPL-3.0-only with an Apache-2.0 exception for code from Android Terminal Emulator. Review the origin of each part before relying on the exception. See the [bundled notice](native/src/main/assets/NOTICE.txt) for modifications.

应用附带独立的 Linux 服务端归档，用于向用户选择的主机部署。v0.8.1 源码根目录与发布归档中未找到项目许可文件。请向权利人核实再分发范围，另行审阅服务端依赖。该清单没有审计服务端静态链接的全部库。

The bundled Linux archives run on user-selected remote hosts. No project license file was found at the root of v0.8.1 or in the release archives. Confirm redistribution rights separately. This inventory does not audit every library linked into those binaries.

## 设备工具 / Device tools

- [usb-serial-for-android 3.12.0](https://github.com/mik3y/usb-serial-for-android/tree/3.12.0) 提供 Android 端 USB 串口驱动。Android USB serial drivers, [MIT](native/src/main/assets/usb-serial-LICENSE.txt).
- [jSerialComm 2.11.4](https://github.com/Fazecast/jSerialComm/tree/v2.11.4) 仅随电脑助手分发。Desktop serial access, copyright Fazecast, Inc., distributed under the [Apache-2.0](native/src/main/assets/Apache-2.0.txt) option.
- [ZXing core 3.5.3](https://github.com/zxing/zxing/tree/zxing-3.5.3/core) 用于生成和离线识别二维码，适用 [Apache-2.0](native/src/main/assets/Apache-2.0.txt)。Android generates OTP QR codes and decodes OTP and desktop pairing codes locally.
- The desktop helper uses Bouncy Castle bcprov, bcpkix and bcutil 1.83 for ephemeral certificates. See [license](app/src/main/assets/bc-LICENSE.txt).
- 免安装包内的 Eclipse Temurin 17 保留运行时中的 legal 目录。The bundled runtime retains its own legal notices and license terms. [Temurin source and release archives](https://github.com/adoptium/temurin17-binaries/releases/tag/jdk-17.0.21.1%2B2) · [OpenJDK source](https://github.com/openjdk/jdk17u).

## OTP 服务图标 / OTP service icons

[Google](https://www.google.com/images/branding/googleg/1x/googleg_standard_color_128dp.png)、[GitHub](https://github.githubassets.com/images/modules/logos_page/GitHub-Mark.png)、[GitLab](https://gitlab.com/apple-touch-icon.png) 和 [Microsoft](https://learn.microsoft.com/en-us/media/logos/logo-ms-social.png) 的图标仅用于识别账号所属服务。各商标归相应权利人所有。

The bundled logos identify account providers. All trademarks belong to their respective owners.

## 旧版与开发工具 / Legacy client and tooling

旧版 WebView 客户端也使用 JSch、Bouncy Castle 及上述服务端。它还使用 MIT 许可的 [xterm.js 6.0.0](https://www.npmjs.com/package/@xterm/xterm/v/6.0.0) 与 [addon-fit 0.11.0](https://www.npmjs.com/package/@xterm/addon-fit/v/0.11.0)。[旧版构建脚本](app/build.gradle)复制这两个包的 LICENSE 到应用资源。原生版未打包 xterm.js。

The legacy WebView client packages both xterm.js MIT licenses alongside the shared SSH dependencies. Development tools include the [Gradle wrapper](https://github.com/gradle/gradle/blob/v8.13.0/LICENSE), [JUnit](https://github.com/junit-team/junit4), [Apache MINA SSHD](https://mina.apache.org/sshd-project/) and [Playwright](https://github.com/microsoft/playwright). They are used for building or testing.
