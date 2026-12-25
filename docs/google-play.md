# robotou SSH 首次上架 Google Play

本次准备的是独立的 Google Play 发行包。尚未在 Play Console 创建应用、上传或送审。GitHub 版和 Play 版可同时安装，主机、密钥和会话记录分别保存。

| 项目 | Play 版 | GitHub 版 |
| --- | --- | --- |
| 名称 | robotou SSH | robotou Native |
| 包名 | `io.github.robotou.ssh.play` | `io.github.robotou.ssh.nativeui` |
| 本次版本 | 0.8.21（37） | 0.8.21（37） |
| 最低 / 目标 API | 28 / 36 | 28 / 35 |
| 更新 | Google Play | GitHub Releases 提醒，用户确认后安装 |
| 文件 | `robotou-play-0.8.21.aab` | `robotou-android-0.8.21.apk` |

## 1. 首次上传前

- 打开 [Play Console](https://play.google.com/console/)，按首页任务验证身份、联系方式和设备。新个人账号按要求用真实 Android 设备上的 Play Console 应用完成[设备验证](https://support.google.com/googleplay/android-developer/answer/14316361?hl=zh-Hans)。
- 进入「所有应用 → 创建应用」，填默认语言、应用名称 **robotou SSH**，选择应用、免费，阅读并确认相关声明。建议使用「工具」分类。[创建应用指南](https://support.google.com/googleplay/android-developer/answer/9859152?hl=zh-Hans)
- 首次上传前核对包名和 [目标 API 要求](https://support.google.com/googleplay/android-developer/answer/11926878?hl=en-en)。包名会永久关联到该应用。准备好公开支持邮箱，在商店联系信息中自行填写。
- 审阅[第三方声明](../THIRD_PARTY.md)。确认 Termux 相关代码的例外适用范围、必要的源代码和许可义务，以及随包 Linux 服务端和图标的再分发权。该清单没有为项目新增许可。
- 打赏页仅显示 PayPal、支付宝两张码。上架前确认打赏全额归创作者，用户完全自愿，付款不换取功能、内容、徽章或其他权益。若不满足[付款政策中的条件](https://support.google.com/googleplay/android-developer/answer/10281818?hl=en)，先移除入口或调整后重新构建。

## 2. 商店资料和应用内容

**隐私政策网址**请填 [公开的中英文隐私政策](https://raw.githubusercontent.com/12Tall/robotou_mobile/main/PRIVACY.txt)。应用内「设置 → 隐私政策」也打开同一网址。政策通过 [12Tall 项目 Issues](https://github.com/12Tall/robotou_mobile/issues) 接收一般问题。请用未登录浏览器核对可访问性，确保商店开发者名称与政策署名一致。[隐私政策要求](https://support.google.com/googleplay/android-developer/answer/9859455?hl=zh-Hans)

**商店文案草稿**

- 简介可用「在手机或平板上连接 SSH，接回远端会话，用 SFTP 管理文件。」
- 详情可用「robotou SSH 支持密码和私钥登录，可在多台主机之间切换。使用 robotou 或 tmux 时可以接回仍在运行的会话。使用普通 SSH 时无需安装远端服务。终端支持中文输入、方向键和自定义快捷键。平板侧栏可切换会话、浏览远端目录。连接需要你有权访问的 SSH 主机。」
- 准备 512 × 512 应用图标、1024 × 500 置顶大图，以及至少两张符合要求的实际应用截图。建议用测试数据展示主机页、终端、平板文件树，避免出现真实凭据和主机信息。[素材规范](https://support.google.com/googleplay/android-developer/answer/9866151?hl=zh-Hans)

**应用内容**按实际情况完成广告、内容分级、目标受众、应用访问权限、数据安全及控制台列出的其他表单。

- 操作 SSH 需要外部主机。说明无需注册开发者账号，给审核人员写清添加主机、选择普通 SSH、核对指纹和进入终端的步骤。若需要受限访问，在 Play Console 的审核专用字段提供可用的隔离测试环境及说明。不要使用生产主机或公开凭据。
- 对照[数据安全表单](https://support.google.com/googleplay/android-developer/answer/10787469?hl=zh-Hans)逐项判断。核对本机保存的主机和凭据、用户指定主机的 SSH/SFTP 流量、远端安装、[SSH 剪贴板与旧版蓝牙助手](clipboard.md)、远程文件预览、外部链接、第三方库。区分设备内处理、用户主动传输和开发者收集，不能仅凭没有广告或统计 SDK 推断所有选项。
- 0.8.21 的蓝牙手柄与蓝牙键鼠分别注册 HID。USB 键鼠、USB 手柄仅使用系统已提供的 HID Gadget 节点。Wi-Fi 键鼠使用电脑助手。扫码在本机解码，拒绝相机权限后可手动配对。请在商店详情、隐私政策和数据安全说明中披露输入控制、助手配对和相机使用。Play 版没有 GitHub 版的实验入口，不声明 USB Host，不包含串口驱动。参见 [Google Play 功能透明度要求](https://support.google.com/googleplay/android-developer/answer/17006354)。
- 0.8.21 的 Play 包声明网络、网络状态、振动、相机和蓝牙相关权限。蓝牙键鼠由手机发起连接，Android 12 及以上使用 BLUETOOTH_SCAN 搜索电脑，不申请定位权限。它不含 APK 安装权限、下载更新组件或 GitHub 更新检查，应用内「检查更新」打开商店页面。
- 含 OTP 的构建还需核对「工具箱 → OTP 密钥管理」。使用测试密钥验证扫码、备注与图标编辑、用户主动加载 HTTPS 图片、拒绝相机权限后手动输入、复制验证码、导出和恢复。核对本机加密保存、明文文件与二维码导出、系统文件提供方及剪贴板说明。
- 本版支持局域网 SSH 服务发现、只读查看已保存的工作区、蓝牙键鼠、远端会话名称共享和用户主动触发的 SFTP 文件预览。上架前核对公开隐私政策和数据安全表单，实测附近设备授权、撤销权限、配对和断开。

## 3. 上传和测试

1. 本机签名文件位于 `native/build/distributions/android-v0.8.21/robotou-play-0.8.21.aab`。先备份到私有位置，Gradle 清理任务可能移除构建目录。
2. 建议从「测试 → 内部测试 → 创建新版本」开始，选择由 Google 生成并管理应用签名密钥。上传已签名的 AAB，核对包名、版本号和权限。保存版本说明，按控制台要求验证并发布给内部测试人员。[Play 应用签名](https://developer.android.com/studio/publish/app-signing?hl=zh-cn)
3. 在真实设备通过 Play 测试链接安装，检查首次启动、主机指纹、输入法、文件传输、方向键、隐私政策、返回手势和更新入口。通过 bundletool 本机安装的调试签名包与 Play 分发签名不同。若有冲突，先备份必要资料再移除测试包。
4. 创建封闭测试轨道，选择国家和地区，添加测试者名单或 Google 群组，选择已上传的同一版本，提交并发布到封闭测试。把加入链接发给测试者，请他们用名单中的账号主动加入、安装并持续试用。仅加入邮箱名单或参加内部测试不计入封闭测试要求。
5. 新个人账号申请正式发布前，需至少 **12 名测试者连续 14 天保持加入封闭测试**。建议多邀请几人，记录真实反馈、发现的问题和修复情况。以控制台显示的达标时间为准。
6. 达标后在控制台首页申请正式发布权限，如实填写测试参与度、反馈和发布准备情况。获批后再创建正式版本、选择地区并送审。满 14 天不会自动上线。[个人账号测试要求](https://support.google.com/googleplay/android-developer/answer/14151465?hl=zh-Hans)

## 4. 维护上传密钥与后续版本

本机使用独立的 PKCS12 上传密钥，别名为 `robotou-play-upload`。私钥与密码请分别加密备份，限制访问。只上传签名 AAB。目录里的 `upload_certificate.pem` 是公钥证书，可用于核对控制台的上传证书指纹。不要把密钥库和密码发给他人、放进仓库或附在 Release 中。

更新时保留 Play 包名和上传密钥。在 `native/build.gradle` 增加 versionCode 并更新 versionName，确保新编号大于所有已上传版本。复用已有包时直接从控制台版本库选择。需要重新构建时，在仓库根目录准备 JDK 17、Android SDK 36、Build Tools 35.0.0 和 Python 3，按实际版本调整下列输出文件名。

```sh
set -eu
python3 prepare-native.py
./gradlew -Pdistribution=play :native:bundleRelease :native:lintRelease
KS="$HOME/.local/share/robotou/android-signing/robotou-play-upload.p12"
PASS="$HOME/.config/robotou/android-signing/robotou-play-upload.pass"
OUT=native/build/distributions/android-v0.8.21
mkdir -p "$OUT"
AAB="$OUT/robotou-play-0.8.21.aab"
test ! -e "$AAB"
jarsigner -keystore "$KS" -storepass:file "$PASS" -signedjar "$AAB" \
  native/build/play/outputs/bundle/release/native-release.aab robotou-play-upload
jarsigner -verify -strict -keystore "$KS" -storepass:file "$PASS" "$AAB"
java -jar "$BUNDLETOOL_JAR" validate --bundle="$AAB"
java -jar "$BUNDLETOOL_JAR" dump manifest --bundle="$AAB" --module=base
```

`BUNDLETOOL_JAR` 指向本机下载并核实的 [bundletool](https://github.com/google/bundletool/releases)。发布前确认清单中的包名、版本、目标 API 和权限，备份签名包并保存校验值。
