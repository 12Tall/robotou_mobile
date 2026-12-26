# robotou Mobile

[简体中文](README.md) · **English**

A free SSH client for Android 9 and later. Resume remote terminals, switch hosts, use command-line menus and transfer files over SFTP from your phone or tablet.

[Download 0.8.23](https://github.com/12Tall/robotou_mobile/releases/tag/android-v0.8.23) · [Build and test](#build-and-test) · [Support](#support) · [Upstream](https://github.com/12Tall/robotou)

<a id="google-play-closed-test"></a>

> [!IMPORTANT]
> **Help test robotou on Google Play**
>
> We're looking for at least 12 Android users to try robotou. Use the same Google account for all three steps and stay opted in for at least 14 consecutive days.
>
> **[1. Join the Google Group](https://groups.google.com/g/robotou-testers) → [2. Join the closed test](https://play.google.com/apps/testing/io.github.robotou.ssh.play) → [3. Install from Google Play](https://play.google.com/store/apps/details?id=io.github.robotou.ssh.play)**
>
> Steps 2 and 3 may be unavailable while the release is under review. Joining the group alone doesn't count. If you're in the internal test, leave it before step 2.
>
> Try signing in over SSH, resuming a session or transferring files over SFTP. Tell us what worked and what was difficult in [Issues](https://github.com/12Tall/robotou_mobile/issues). Please keep email addresses, host details and credentials private.

**GitHub edition** · Version 0.8.23 adds four color schemes to the [text editor](#text-editor-and-syntax-highlighting). Each uses ten colors to distinguish functions, types, variables and other syntax. Choose robotou Native as the default app for text files or edit remote code over SFTP and review your changes before saving. On 0.5.0 or later, use the host screen update prompt or check manually in Settings. On 0.4.3, download `robotou-android-0.8.23.apk` and install it over the old release. That version checks the upstream project.

**Google Play build** · robotou uses a separate package and Google Play updates. Both editions can coexist. Hosts and credentials stay separate. [Play publishing guide in Chinese](docs/google-play.md) · [Privacy policy](PRIVACY.txt)

## Screenshots

Hosts and sessions, terminal output and a selected path. Screenshots use sample data.

<p align="center">
  <img src="docs/images/en/hosts.png" width="31%" alt="Hosts and resumable sessions" />
  <img src="docs/images/en/terminal.png" width="31%" alt="Test output and coverage in the terminal" />
  <img src="docs/images/en/selection.png" width="31%" alt="Copy a selected path or expand it to the whole line" />
</p>

<details>
<summary>More screens · Search, quick keys, session menu, terminal font, key order and themes</summary>

<p align="center">
  <img src="docs/images/en/find.png" width="25%" alt="Current search match highlighted in the terminal" />
  <img src="docs/images/en/quick-keys.png" width="72%" alt="Bluetooth quick keys" />
</p>

<p align="center">
  <img src="docs/images/en/session-menu.png" width="24%" alt="Session menu and folder icon beside the title" />
  <img src="docs/images/en/terminal-font.png" width="24%" alt="Terminal font and size preview" />
  <img src="docs/images/en/shortcuts.png" width="24%" alt="Arrange shortcuts and number keys" />
  <img src="docs/images/en/themes.png" width="24%" alt="Theme picker" />
</p>

</details>

Sample OTP accounts and Bluetooth input. Tap **Devices** to choose a computer.

<p align="center">
  <img src="docs/images/otp.png" width="25%" alt="OTP accounts with fictional data" />
  <img src="docs/images/bluetooth.png" width="72%" alt="Bluetooth keyboard, mouse and touchpad" />
</p>

Bluetooth gamepad and Wi-Fi pairing.

<p align="center">
  <img src="docs/images/en/gamepad.png" width="48%" alt="Bluetooth gamepad controls" />
  <img src="docs/images/en/wifi.png" width="48%" alt="Pair Wi-Fi input by QR or pairing code" />
</p>

## Support

Buy the author a coffee. Thank you!

[PayPal](native/src/main/res/drawable-nodpi/support_paypal.png) · [Alipay](native/src/main/res/drawable-nodpi/support_alipay.jpg)

## Feedback

Stars and [issue reports](https://github.com/12Tall/robotou_mobile/issues) are welcome. Include steps to reproduce, device model and OS version. Remove account details, hostnames, keys and private terminal output.

## 0.8.10 · OTP authenticator

Open **Toolbox → OTP authenticator** on the hosts screen. Codes are generated offline. Tap a code to copy it or use **•••** to edit an account, show its QR code or delete it. TOTP and Steam codes refresh automatically. After using an HOTP code, select **Next code** to advance its counter.

- **Edit** names, notes and comma-separated tags under **••• → Edit account**. Pin frequent accounts to the top or search by name, note or tag.
- **Logos** match Google, GitHub, GitLab and Microsoft automatically. To override the match, select a brand or choose **Custom logo**, enter a direct HTTPS image link and tap **Load logo** before saving. Use PNG, JPEG or WebP up to 512 KiB and 2048 pixels on the longest side. Only loading contacts the image host. The saved thumbnail works offline.
- **Add** by scanning or pasting an `otpauth://` link or Google Authenticator migration QR payload. Scan each migration page separately. Manual setup takes a name and Base32 key and defaults to TOTP with SHA1, six digits and a 30-second period.
- **Import** a mobile backup or a UTF-8 file with one link per line. Select accounts before saving. Duplicate keys with matching generation parameters are skipped, preserving existing names and HOTP counters. The vault holds up to 500 accounts and 1 MiB of plaintext.
- **Export** a password-protected mobile `.otp` backup. Keep the password safe as it cannot be recovered. Use the plaintext `otpauth://` list to exchange entries with upstream robotou or other authenticators. Encrypted mobile backups and upstream Ente backups use different formats.
- **Metadata** travels with mobile backups and plaintext lists. Other authenticators may ignore notes, tags, pins and logo settings. Individual QR codes carry only the fields needed to generate codes.

Keys are stored locally with Android Keystore and AES-GCM. The app does not sync them or automatically send codes over SSH. Anyone who can open the app on your unlocked device can use or export the keys. Both plaintext files and QR codes expose secrets. Use trusted devices and delete plaintext files after transfer. Verify your backup before clearing app data or uninstalling.

## Remote file previews, languages, themes and keyboard layouts

Bluetooth input requires HID Device support. Pairing a physical phone with a computer still needs testing.

### Preview remote files in a session

In a Robotou, plain SSH or tmux session, tap the folder to the right of the session title, select a file and choose **Preview**. The tablet sidebar uses the same viewer. Previews use the current SFTP connection. URLs, paths and image numbers in terminal output are ordinary selectable text.

- **Documents** · Page through PDFs up to 64 MiB, pinch to zoom and drag to pan. UTF-8 text, HTML and Markdown are limited to 128 KiB. HTML and Markdown support tables, code blocks, inline styles and pinch zoom. Markdown also supports task lists and strikethrough. Scripts and automatic network requests are disabled. Other source files display as plain text.
- **Document images and links** · Tap **Load images** to read PNG, JPEG, GIF and WebP images from the document folder and its subfolders. A page can load up to 12 images, 6 MiB and 8 million pixels in total. Tap a relative link to check the path and confirm a file preview. External URLs can be inspected and copied.
- **Media** · Play, pause and seek after loading up to 256 MiB. Playback of MP3, WAV, M4A, MP4, WebM and other formats depends on device codecs. Closing the viewer or leaving the session releases temporary content.
- **Images** · Double-tap to switch between fit and original size, pinch to zoom or drag to pan. Images up to 6 MiB decode locally.
- **Large remote images** · In Robotou sessions, servers advertising `scoped-files` and `image-preview-v1` can preview PNG, JPEG and the first frame of GIF files over 6 MiB and up to 64 MiB under your home directory. The source limit is 32 million pixels and 32768 pixels per side. The client fetches an overview first, then PNG tiles for the visible area. With `image-pan-v1`, panning at original size reuses overlapping pixels. With `image-pan-scaled-v1`, this also works at a fixed manual zoom level. Reopen the preview if the file changes.
- SFTP and Robotou must report the same home directory. Paths with symbolic links are unsupported. The server may still read and decode the entire source. The bundled v0.8.1 server, older servers without these capabilities, plain SSH and tmux retain the 6 MiB limit. Previewing a file never automatically upgrades the server.

### Left-handed mode and screen timeout

Use **⚙ Global settings → Keep screen on** on the hosts screen. The setting applies to all screens, including terminals, input and serial tools. Each edition keeps its previous choice. Left-handed mode is also available under **••• → Settings** in a session and **?** on the input screen.

- **Left-handed mode** moves in-app dialog buttons, host and session actions, customizable shortcuts and upload controls to the left. Esc, Home and the modifier group move right. End and Enter move left. The direction pad stays centered. The tablet sidebar moves right so the terminal sits on the left. The Bluetooth trackpad moves left, with mouse buttons on the right. Tap the checked option again to restore the default. Text, key order, mouse button functions and pointer direction stay the same.
- **Keep screen on** uses the system default unless you choose 1, 5, 10, 15, 30 or 60 minutes after your last input, or **Always while in foreground**. Input restarts the timer. Terminal output alone does not. When the timer expires or you leave the app, Android controls when the screen turns off. Returning to the app starts a fresh timer. System settings stay unchanged.

### Phone controls and SSH clipboard

Switch Bluetooth input between paired computers. Only one receives input at a time. Mouse buttons, keyboard and trackpad share one screen. See the [legacy guide](docs/clipboard.md) for Bluetooth clipboard in 0.7.0–0.8.0.

**Bluetooth gamepad**　On a phone, choose **Tools → BT gamepad → Enable**, then open **Devices** to choose or pair a computer. Two sticks and 16 buttons use generic HID without root or a desktop helper. XInput-only games are unsupported. Tap ■ or leave the page before switching to BT input. The profiles register separately. Some computers may remember the previously paired role.

**Tools**　Bluetooth tools require a classic Bluetooth adapter. They stay visible with Bluetooth off or permission pending. Android confirms HID registration when you enable a role. Pair manually on devices without a camera. Key vibration is hidden on devices without a vibrator.

**USB input and USB gamepad**　The computer needs no helper. The phone must already expose writable [USB HID Gadget interfaces](docs/usb-hid.md#english). Most stock phones do not. Each USB tool appears only when its own nodes are writable. Reopen Tools to check again.

**Wi-Fi input**　Download and extract the robotou-remote helper for your platform from [0.8.23](https://github.com/12Tall/robotou_mobile/releases/tag/android-v0.8.23). Use the same LAN. Tap **Wi-Fi input**, scan or pair manually, compare the codes and approve on the computer. [Setup and platform limits](docs/network-input.md#english). Bluetooth input still works independently.

1. Open **BT input** from the hosts screen. Only **Enable** registers the Bluetooth input device. [Android temporarily suspends external Bluetooth keyboard and mouse input](https://developer.android.com/reference/android/bluetooth/BluetoothHidDevice#registerApp(android.bluetooth.BluetoothHidDeviceAppSdpSettings,android.bluetooth.BluetoothHidDeviceAppQosSettings,android.bluetooth.BluetoothHidDeviceAppQosSettings,java.util.concurrent.Executor,android.bluetooth.BluetoothHidDevice.Callback)). Tap ■ or leave to stop. The app leaves audio settings and pairings alone.
2. **Connect from the phone.** For paired computers, choose **Devices → computer name → Connect from phone**. For a new computer, make it discoverable, open **Devices → Find a computer** on the phone, select the computer, tap **Pair and connect** and check that both numbers match. Allow Nearby devices on Android 12 or later. On Android 9–11 or if scanning is unavailable, pair in the phone’s Bluetooth settings, then return to select and connect.
   Wait for HID and the computer name. The app sends no keystrokes to computers that initiate the connection. To switch, choose another computer under **Devices** and tap **Switch to this device**. A check mark indicates the current host. The app releases held keys and disconnects before switching. Choose **Rename** to set a local alias or save an empty name to restore the Bluetooth name.
3. **Middle-button scrolling** · Press the **Middle** button and slide up or down on it to scroll. Lift to stop. Tap for a middle click. To drag with a mouse button held, keep one finger still on that button and move another on the touchpad.
   Tap the pad to click, double-tap and hold to drag, or use two fingers to right-click or scroll. Left-handed mode swaps the two sides.
   Tap ⚡ for **Quick keys**. Tap a shortcut to copy, paste, undo, redo, select all or switch windows. Hold a button to choose modifiers (Ctrl, Shift, Alt, Meta) and one key. Saved shortcuts apply to all computers. **Reset** restores just that button. Copy and paste use the computer’s clipboard.
4. ABC, #+= and Fn select letters, symbols and extended keys including F1–F12, navigation, numpad, locks and Print Screen. Tap a modifier to apply it to the next chord with up to six ordinary keys. The host keyboard layout determines text.
5. Text transfer over SSH is available from **••• → Clipboard** in an online terminal.
6. On phones the host list and terminal sessions stay in portrait. Keyboard and mouse controls open in landscape. Closing them restores portrait. Tablets follow system rotation.

**Windows 11 asks to pair again** · If both devices show a second pairing prompt after you tap **Connect from phone** or **Reconnect from phone**, cancel the repeated prompt. Keep pairing codes private.

1. Keep the phone’s Bluetooth input screen open while Windows finishes device setup. If the phone shows **● HID · computer name**, try typing in a blank text editor.
2. If paired but HID is still disconnected after setup, select the computer under **Devices** and tap **Connect from phone** once.
3. If the problem repeats, tap ■ to stop input. Follow [Microsoft’s Bluetooth troubleshooting steps](https://support.microsoft.com/en-us/windows/hardware/bluetooth/troubleshoot-bluetooth-not-connecting-in-windows) to remove the phone under **Settings → Bluetooth & devices → Devices**. Forget this computer in the phone’s Bluetooth settings. Enable Bluetooth input in the app, make Windows discoverable and select it on the phone under **Devices → Find a computer**. Confirm once only if both numbers match.

**HID appears but input does not work** · Keep the controls open on the phone. If you see **● HID · computer name** and setup has finished but input still fails, tap **Devices → Reconnect from phone**. The phone releases held keys and disconnects. The phone makes one attempt to connect to the checked computer after verifying that it is still paired and HID is disconnected. The app keeps pairings and local names. If you see **HID send failed**, tap **Reconnect**. Bluetooth input needs no desktop helper.

Run this command on Linux before and after connecting the phone. It lists Bluetooth input handlers without reading keystrokes.

```sh
awk '/^I:/ { bt = ($2 == "Bus=0005") } bt && /^H:/ { print }' /proc/bus/input/devices
```

- New lines containing `kbd` and a handler such as `mouse0` indicate that Linux recognized the keyboard and mouse. Numbers may vary. Test typing in a blank text editor and moving the pointer separately.
- If no lines appear for the phone even after reconnecting from the phone, stop emulation and remove only this pairing on both devices. Enable input again, make Linux discoverable and pair from the phone under **Devices → Find a computer**.

**Keyboard and trackpad** · Bluetooth, USB and Wi-Fi input share the same keyboard. Home, End, PgUp and PgDn sit at the top right, with a wide Enter on the home row and inverted-T arrows at the bottom right.

Choose **Drag** or **Touchpad** in the top bar. Bluetooth, USB and Wi-Fi input remember the same selection.

- **Drag (default)** works like a joystick. Push away from the starting point to move continuously. Push farther for more speed. Return to the center or lift to stop. Open **?** to adjust drag sensitivity (25%–200%), minimum speed (default 5%) and maximum speed (default 75%). The reference speed of 100% is full deflection at default sensitivity without limits. The minimum applies only outside the center ring. Set both limits to the same value for constant speed, or set them to 0% and 200% to restore the original response.
- **Touchpad** follows your finger and stops when you stop. To sign, position the pointer, hold the left mouse button and draw with your other hand. To draw with one finger, double-tap and keep the second tap down while writing. Lift to end the stroke.

**Key vibration** · Open **? → Vibrate on key press** on the keyboard and mouse screen. The option starts off and remembers your choice. Enabling it previews the effect. Once connected, keyboard presses and mouse clicks request a short tap from the phone. Holding, dragging and scrolling do not repeat the effect. Feedback depends on device support and system touch settings. Session alerts have a separate setting.

**Keyboard layout** · Open **? → Keyboard layout** on the input screen. Bluetooth, USB and Wi-Fi share this setting. US is the default. Other key labels include Traditional Chinese Zhuyin, Japanese kana, German QWERTZ, French AZERTY, Spanish, Portuguese and Russian. Enable the matching layout or input method on the computer. Kana and Zhuyin use existing physical keys. Dedicated Japanese conversion keys are unavailable. This setting leaves the app language, SSH soft keyboard and clipboard typing unchanged.

**Bluetooth keyboard** · Caps sits beside A and Shift beside Z. Caps turns gold when the computer reports Caps Lock. Tap Shift for one chord or hold it for several. Shift turns green while active. On a US layout, Caps only affects letters. With both keys active, letters are lowercase and Shift + 1 still types `!`.

### SSH routing and host monitor

Tap the status line under the terminal title or open **Tabs → Host info**. In the connection center, expand **Remote IPv4 and IPv6 addresses**. A dot marks the current SSH peer. Edit **SSH routing** for that host or set a global default from the hosts screen. Hosts inherit the global setting unless overridden.

| Mode | Behavior |
|---|---|
| Automatic routing (default) | Follows the system route and compares eligible addresses every five minutes in the foreground. Skips literal IPs, detected proxies and hosts without alternatives. |
| System default | Uses the system route without comparing other addresses. |
| Choose networks | Restricts SSH to one network or ranks several by TCP connection time, failures and active connections. Retries stay within the selection. History expires after ten minutes. |

**Automatic routing** follows the [upstream v0.10.0 design](https://github.com/12Tall/robotou/blob/ea782f4cf501f7bdda2781a851e403e2c4619021/docs/usage.md#automatic-ssh-routing-on-linux). Alternatives must appear in both local DNS for the original host and the authenticated host inventory. Each round compares the current address with up to four alternatives on the original SSH port. These short TCP connections send no login data and may appear in server logs.

A suggestion requires the same address to save at least 20 ms and 30% in three consecutive rounds. Repeat notices for that address are muted for a day within the connection. Active terminals stay connected. Confirm to reconnect robotou or tmux now. Plain SSH uses the preference on the next login.

Preferences expire after eleven minutes. Reconnection checks the network and DNS again and retains the original host key identity. TCP failure allows another resolved address. Authentication failure or a changed host key stops login.

**Choose networks** offers available Wi-Fi, Ethernet, mobile data and VPN links. When a VPN is the default, only VPN links are eligible. Select VPN alone to require it. Mobile data charges may apply.

**Host monitor** refreshes details every two seconds by default. Adjust the interval or enable the terminal status bar to see CPU, temperature, memory, disk usage and I/O, network rates, battery, load, uptime and request round-trip time. A dash indicates an unavailable reading or a rate awaiting its second sample.

- The app uses `workspace_metrics` or `metrics` over the existing SSH connection. Disk space follows the directory reported by the terminal, defaulting to home. Linux fallback timing includes read-only command execution.
- Servers supporting `network-addresses-v1` check once a minute and only return changed address lists. Older hosts get one read-only query. Lists are limited to 256 rows.
- Only the focused foreground terminal is monitored. When details and the status bar are hidden, automatic routing can still request address updates once a minute. Sampling and comparisons stop on leaving the terminal or backgrounding the app.

### Session actions and scrolling

The folder beside the title opens files for the active session. The terminal menu offers search, clipboard, rename, settings, session management and disconnect. Find host details, terminal passwords, key installation and shutdown under **Manage session**. Local history scrolls by pixel. The hosts screen and sidebar reuse visible rows.

The host session picker shows shared names first, falling back to a saved name for the same host and remote ID when metadata is absent. IDs, client counts and directories help distinguish duplicates. Tap a terminal title or use its menu to rename it. An online robotou session shares its label with updated clients on the same SSH account. Use up to 64 UTF-16 units or clear the name to reset. The original attach and shutdown identifier stays unchanged. Plain SSH, tmux and offline edits use local names. Shared names take precedence on reconnect.

The app refreshes the label in memory on each connection and reconnect. Servers with `session-labels-v1` send live updates on a separate channel. Servers with [persistent labels](https://github.com/12Tall/robotou/pull/328) restore them for the same launch directory and terminal ID after a normal exit or server restart. Clear the name or use `server kill` to remove it. Memory-only servers forget labels when the terminal ends. With the bundled v0.8.1 server, Android stores labels in `~/.robotou/session-labels-v1/` and watches for changes about every two seconds while connected in the foreground. These files remain until removed. Reusing a terminal ID can reuse its label. Desktop display requires updated clients and server support. See upstream [issue #319](https://github.com/12Tall/robotou/issues/319) and [PR #320](https://github.com/12Tall/robotou/pull/320).

## Terminal and tablet controls

These instructions use the default layout. Left-handed mode swaps the control groups.

- **Search terminal** · Choose **••• → Search terminal** in the active online session or press Ctrl+Shift+F. Select text first to prefill the query. Search ignores case and starts at the newest match. Use ↑ / ↓ to cycle and **Copy** to copy the highlighted text in its original case. Reopen search to include newer output from local scrollback.
- **Copy terminal text** · Hold a word, path or URL to select it. The view stays still as output arrives. **Select line** includes the entire command even when it wraps across several rows.
- **Adjust the range** · Keep dragging or move either handle. The magnifier helps you position the endpoint. Pause at the top or bottom edge to scroll continuously. Tap elsewhere or press Back to cancel.
- **Copy** · Tap **Copy** or press Ctrl+Shift+C to copy to the phone clipboard. A message shows the character and line counts. You also get a light tap if system haptics are enabled.
- Tap plain text or empty space in the terminal to bring up the keyboard. Numbered text choices still ask for confirmation. Dragging, pinching and holding do not open the keyboard.
- Both rows use compact, equal-width keys that adapt to the screen. Home and Shift use text labels. The return arrow means Enter. Esc and Home stay on the left, End and Enter on the right. Only the digits in between scroll. Below it, Tab, Ctrl, Shift and Alt sit to the left of the centered direction pad. Swipe the right side to reach more shortcuts. On narrow screens, the left side scrolls independently. Extra space above system navigation and the on-screen keyboard lets you finish a downward swipe.
- Hold an arrow on the compact or expanded pad to repeat. Release to stop. Tap the compact pad to expand it. Home and End support Ctrl, Shift and Alt and follow the remote terminal mode. Custom layouts retain the relative order of the remaining keys.
- The terminal centers narrower glyphs such as Chinese characters and scales wide glyphs proportionally. Columns, cursors and box borders stay aligned.
- From the host screen, open **Global settings → Terminal font and size**. Choose monospace, bold monospace, sans serif or serif. Preview sizes from 9 to 26 (default 14). Save and open a terminal to use the new settings. Pinching also updates the global size. To restore the defaults, tap Reset and Save.
- Key order is available only in global settings on the host screen. In **Settings → Arrange keys**, tap a key, then its destination in the same group. Sort the right-hand shortcuts and digits separately. Put frequent keys first. Save to apply or reset to restore the default order.
- Tablets show a sidebar when both the smallest screen width and the current width reach 600 dp. Use ☰ to hide or show it. Select **Tabs** to switch connections. Hold a session for its menu.
- **Files** starts in the active session’s working directory. Tap folders to expand or collapse them. Tap a file or hold an item for actions. Use ↻ to refresh.
- The file manager checks the working directory each time it opens. Check the destination before uploading. Tap `~` in the sidebar to return to the SFTP home directory.

In left-handed mode, the tablet shows the SFTP tree on the right. Expand `docs` to open the `guide.txt` file listed in the terminal.

<p align="center">
  <img src="docs/images/en/tablet-sftp.png" width="88%" alt="Tablet terminal beside an expanded SFTP folder" />
</p>

### Two terminals on a tablet

Connect two sessions and tap **◫** in the top bar to choose the second live terminal. Both panes update independently. Tap the other pane once to focus it. The highlighted header shows which session receives keyboard input, pastes and file actions. Drag **⋮** to resize, tap it to restore equal widths, or tap **×** to return to one pane with both sessions connected.

<p align="center">
  <img src="docs/images/en/split.png" width="88%" alt="Side-by-side test results and API logs" />
</p>

### Text editor and syntax highlighting

Open **Tools → Text editor** on the hosts screen to start a document or open a local file with the system picker. Tap **Save as…** or press Ctrl+S to choose a name and location for a copy. New documents start as plain text. Select a language and use the matching extension when saving.

Open a text file in your Android file manager and choose **robotou Native**. If Android offers **Always**, select it to remember the app for that file type. Text, JSON, XML and other code documents are supported. If your file manager reports a generic binary type, use the picker under **Tools** instead.

The editor detects the language from the filename or interpreter line. Tap the language in the bottom bar to switch highlighting or choose **Plain text**. Local highlighting covers common syntax in Shell, Python, Java, Kotlin, JavaScript, TypeScript, C, C++, C#, Go, Rust, JSON, YAML, INI, TOML, SQL, HTML, XML and Markdown. Code mode numbers logical lines, including when text wraps.

In code mode, tap the three colored dots next to the language to choose Aurora, Ocean, Sunset or Orchid. Each scheme adapts to the app theme. Local and remote editors remember the same choice.

Swipe the toolbar for undo, redo, find, Tab and symbols. Ctrl+F opens search. F3 and Shift+F3 move between matches. A dot before the filename marks unsaved changes. Drafts stay in memory only.

Local and remote files support UTF-8 text up to 128 KiB. The editor preserves an existing BOM and consistent LF or CRLF endings.

### Remote text editing

Choose a regular file in **Remote files** and select **Edit text**. Tap **Review changes** or press Ctrl+S, check the removed and added lines, then tap **Save**. Copy your edits before closing if the connection drops or the remote file changes.

- To save, you must own the file and have write access to both the file and its directory. The server must support the OpenSSH POSIX rename extension. Saving stops if the temporary file in the same directory has a different owner or group.
- The editor checks the original content and permissions again before replacing the file. It preserves standard permission bits. Avoid concurrent edits during the short gap between the last check and replacement. Hard links and extended attributes may change.

<p align="center">
  <img src="docs/images/en/edit-review.png" width="88%" alt="Reviewing a remote text edit before saving" />
</p>

## Source and upstream sync

This project started from [the upstream Android directory](https://github.com/12Tall/robotou/tree/android-v0.4.3/android) with the local language changes preserved. Mobile and desktop have separate histories. The client uses pinned upstream Linux server builds and verifies their digests.

The last synchronized upstream commit is in `tools/upstream-revision`. Run from this repository’s root. The default upstream checkout is `../robotou`.

```sh
# Preview without changing the working tree
python3 tools/sync_android.py android-v0.4.3
# Preview a tag or commit available locally
python3 tools/sync_android.py "$REF" --source ../robotou
# After reviewing the patch, apply it and check the result
python3 tools/sync_android.py "$REF" --source ../robotou --apply
git status --short
git diff
```

Build and test after applying. The tool compares the committed Android subtrees of related revisions. It ignores uncommitted upstream changes and stops on local changes, out-of-scope paths or conflicts. It never commits, pushes or publishes.

Updates come from [robotou_mobile Releases](https://github.com/12Tall/robotou_mobile/releases), using tags like `android-vX.Y.Z` and files like `robotou-android-X.Y.Z.apk`. Older builds still check upstream. For the first migration, manually download a newer APK with the same signing identity from this repository.

## Installing 0.8.23

Download `robotou-android-0.8.23.apk` from [android-v0.8.23](https://github.com/12Tall/robotou_mobile/releases/tag/android-v0.8.23) and open **robotou Native**. The terminal uses Android Views and Canvas, connects directly over SSH and defaults to robotou sessions without requiring tmux. Only the HTML and Markdown viewer uses system WebView, with basic text formatting as a fallback.

The package is `io.github.robotou.ssh.nativeui`. The legacy WebView app and robotou Preview use separate packages. Preview keeps separate hosts, sessions and credentials. Releases 0.4.0 through 0.4.3 signed with the long-term key can upgrade in place with a manual download.

## Languages and themes

On the host screen, open **⚙ → Language**. Choose System default, Simplified or Traditional Chinese, English, Japanese, Spanish, French, German, Portuguese or Russian. The default follows your device preferences with English as the fallback. Android 13 and later sync this choice with the system app language setting. Korean, Italian and Arabic are unavailable in this version.

**⚙ → Theme** offers Classic (default), Paper and Iris. The choice is saved locally and applies to the interface and default terminal colors. Switching keeps SSH connections, host names, session aliases, key order and terminal output intact.

The legacy WebView interface supports Chinese and English.

## Changes in 0.4.3

| Action | Result |
| --- | --- |
| Manage session → Shut down and remove, or Delete in the session list | After confirmation, ends the named remote session and disconnects every attached client. Unsaved work can be lost. |
| Disconnect | Leaves the remote session running. After an app restart, select the Robotou terminal from the host or use the saved tmux record. |
| Remove record only | Forgets an offline shortcut without contacting the server. |
| Tap a mouse-enabled control | Sends a press and release at that cell. Scrolling, holding, cancelling a touch and browsing local history do not click. |
| Tap a numbered or labeled text option | Confirm the suggested key for prompts like `1. Allow` or `[Y/n]`. Sends one key without Enter. |
| Type Chinese | In 0.4.3 use ⌨. In 0.8.23 tap the terminal. Compose text and select a candidate before sending. |
| Enter an SSH password or key passphrase | Uses the system password keyboard by default. Enable Chinese input only with a trusted keyboard. |
| Enter a password requested by a remote command | Verify that remote echo is off. **Terminal password** masks input locally and sends without saving or pressing Enter. |

Shutting down a detached robotou or tmux session requires authentication. The app targets the exact session and retains its record on failure. Closing plain SSH can leave independently running jobs alive. Use keyboard input for prompts without explicit shortcuts or mouse support.

## Changes in 0.4.2

### Hosts, sessions and alerts

- Use **Tabs** to open or switch between up to eight connections. Each keeps its terminal. A dot indicates new output.
- Tap the terminal title or use the session menu to rename a session. Clear the name to restore the default. Updated clients on the same SSH account share online robotou names.
- Tap the status line or hold the title for user, address, mode, keepalive and duration. A separate channel reads the hostname, OS, load, uptime, memory and home filesystem usage. F5 refreshes. Some metrics require Linux and appropriate permissions.
- Edit a host to use 15, 30 or 60 second keepalives or disable them. The default is 15 seconds with up to three retries.
- Under **Settings**, control icons and vibration separately. ▶ means running, ⚠ needs attention, ✓ means finished and ✕ means failed. Vibrations are at least two seconds apart.
- The app observes terminal bells, common prompts, OSC notifications, OSC 133/633 markers and plain SSH exit status. It also tries to recognize a returning shell prompt. These hints can be wrong. They never confirm actions for you. Signals require a live process and connection. Android may suspend background work.

### Scrolling

Drag down for older messages and up for later ones. Auto mode sends wheel events to mouse-aware programs, page keys to alternate screens without mouse tracking and otherwise scrolls local history. Only local history has momentum.

Use **••• → Settings → Conversation scrolling** to override the mode for this connection. PgUp and PgDn always go to the host and can have other meanings in individual programs. The scroll indicator and local start/end commands cover only the history still on the device.

### Files and clipboard

- Tap the folder to the right of the session title. Each time you open the browser, Robotou queries the server for the current session directory, tmux uses the active pane and plain SSH uses the directory reported by the shell via OSC 7. Some servers report only the starting directory. If the path is unavailable or inaccessible, the browser opens the SFTP home directory.
- Tap a directory to enter it and ↑ to go up. Tap a file to preview it, [edit text](#remote-text-editing) or download it. Choose a destination in the system picker. Hold an item to rename, paste a path or confirm removal. Only files and empty directories can be deleted.
- **Upload** opens the system picker. When a readable content URI is on the clipboard, Paste uploads the first item after you choose a folder and confirm the name. Plain text still uses a preview.
- **Transfer progress** · Uploads and downloads show bytes transferred and speed. When size is known, a progress bar shows the percentage and estimated time remaining. If a transfer fails while still connected, **Retry** restarts the file from the beginning. A download retry rewrites the chosen local file.
- Choose a different name if a file exists. **Paste path** inserts a POSIX single-quoted path without Enter. Check it first in nested SSH sessions and other shells.
- Closing the file window cancels the transfer. Partial downloads or temporary remote files may remain. Listings stop at 5,000 entries, filter unsafe names and do not download symlinks directly.
- In 0.4.2 and 0.4.3 the first four shortcuts stay visible. See [current controls](#terminal-and-tablet-controls) for 0.8.23.

### Updates

The GitHub edition checks this repository at most once a day when returning to the foreground and displays available updates on the host screen. Use Settings to check manually or turn checks off. During the download the host screen shows a progress bar, percentage and bytes downloaded out of the total. You can cancel and start over. Once the transfer finishes, the status changes to verification while the client checks size, SHA-256, package name, version name, increasing version code and signature. Only a verified package reaches the Android installer for confirmation. Debug builds and releases have different signatures.

## Migrating from a native debug build

A release cannot replace a debug APK signed with a different key. Uninstalling removes hosts, trusted fingerprints, credentials and session records. Keep the original private keys and verify you can sign in again. Record remote session names, disconnect without running `exit` and finish any work in plain SSH.

Uninstall the debug app, install the release, add the same host and account, verify the fingerprint and select the running robotou session. You can manually reattach tmux sessions under the original remote account.

## First connection

1. Install the APK and add a host. Enter its address, username and port (default 22). Omit brackets around IPv6 addresses.
2. Choose password or private key file. By default only host settings are saved. Enter the password or select the file on each connection. Encrypted keys require a passphrase.
3. Automatic installation and robotou mode are enabled by default. Selecting tmux or plain SSH turns automatic installation off. Turning it on selects robotou again.
4. Save and tap the host. Compare the SHA256 fingerprint with the administrator’s value before trusting it. A change blocks the connection.
5. After the administrator confirms a key rotation, forget the old fingerprint in the host menu. Check the new one when reconnecting.

Use a test host first. The soft keyboard, file picker and network changes still need checks on physical Android devices.

## LAN address changes and remote sessions

Tap **Discover hosts** on the home screen. Android [network service discovery](https://developer.android.com/develop/connectivity/wifi/use-nsd) looks for advertised `_ssh._tcp` services for 15 seconds. Refresh or enter an address manually. Selecting a result fills the address and port. Check the SSH fingerprint before signing in.

For a trusted host use **••• → Discover hosts** to list matching ports and confirm a new address. Discovery never scans an address range or signs in automatically. On a trusted LAN with Avahi running, `avahi-publish-service "Robotou SSH" _ssh._tcp 22` advertises the service until Ctrl+C. Use the actual SSH port. Other devices on the LAN can see the advertisement.

Use a hostname your phone can resolve on the LAN. The app resolves it again on reconnect after a DHCP change. An old IP alone cannot locate the new one.

For a previously verified host, choose **••• → Reconnect at a new address** and enter the new IP or hostname. The account and port stay the same. The app saves the address only after the original host key matches and login succeeds. Enter the original address here to revert.

In Robotou mode, tap the host or **••• → View remote sessions**. After login, select a live terminal from the same account and server instance by name, ID, client count and directory. The directory can change with `cd`. [Stable workspace membership](https://github.com/12Tall/robotou/issues/329) needs server support.

Choose **Saved workspaces** in the terminal picker to see read-only names and roots saved under that account on the host. A saved workspace can have no live terminals. Snapshots kept only on a different computer are unavailable. For missing sessions compare `robotou server status` and `robotou server list` under the original account and server environment. A new attachment may only receive the last screen of output. See [issue #330](https://github.com/12Tall/robotou/issues/330).

New Robotou tabs stay in memory. After a restart or on another phone, sign in and select the terminal again. The app still saves tmux IDs. It retires verified legacy shortcuts after a successful connection. You can remove unmatched shortcuts and local-only labels with **Remove record only** without ending the remote shell.

## Reconnection and credentials

Enable automatic resume in the host editor. It defaults to on and requires saved credentials or an enabled device key.

- Local encrypted storage is opt-in in the password or passphrase dialog. For file login, the app keeps a copy of the key and its passphrase. The original file need not stay accessible.
- The app writes credentials after a successful connection, using AES-GCM with an [Android Keystore](https://developer.android.com/privacy-and-security/keystore) key. They are bound to the host record, address, port, username and authentication method.
- Anyone using the unlocked phone can connect with saved credentials. There is no additional app or biometric lock. Use a personal test device.
- Choose **Host → ••• → Login credentials → Clear credentials** to remove the local copy. This leaves the source file and active connections intact. Supply new credentials at the next login.
- Changing the host address, port, username or authentication method, or deleting the host, clears its credentials. Forgetting a fingerprint clears local credentials for all accounts at that address and port.

| Event | What happens |
| --- | --- |
| Unexpected loss of a connected robotou or tmux session | Resumes the original session if enabled and credentials are available. Tap Stop retrying to stop. |
| No network or app in background | Attempts pause until both network and foreground return. There is no persistent background service. |
| Repeated loss | Up to five attempts after 2, 4, 8, 16 and 30 seconds. The counter resets after 30 seconds online. |
| Manual disconnect, login failure, changed fingerprint or missing session | Stops retrying. No input replay or automatic fingerprint replacement. |
| App closed or process killed | Reopen and select the session manually. Authenticate again if necessary. |
| Plain SSH | Sign in again. No automatic resume. |

### Device key login

1. Connect using the original method. In the online session menu choose **Manage session → Install device public key · ssh-copy-id**. Verify the username, address and port before confirming.
2. The phone generates an ECDSA P-256 pair for this host record. It encrypts the private key with a Keystore-protected AES key. Cancelling before confirmation generates no key.
3. A separate SSH channel appends the public key to the account’s `~/.ssh/authorized_keys`. This requires a POSIX shell, awk, public key authentication and the default authorized keys location.
4. A second connection checks the same fingerprint and tests the new key. Success makes the key preferred. Failure preserves the previous method. Retrying reuses the device key and skips duplicate entries.
5. Check the enabled public key fingerprint under **Login credentials**. Switch back to the original login method to retain the device key without using it.

**Keep a backup login method.** Clearing credentials, forgetting a fingerprint, uninstalling or changing the account or login method can remove the local private key. Revoke the public key separately on the host.

### What has been tested

The Android 15 x86_64 KVM emulator tests cover host forms, invalid ports, split Chinese byte sequences, ANSI cursor handling, Keystore reads and writes, binding mismatches, late writes after clearing credentials, reconnection and stopping retries.

An isolated Linux loopback SSH fixture checks login, deployment, detaching during a task, resuming, checking output and continuing in the same shell PID. The sustained output test generates about 300 lines per second for 120 seconds and checks that the command ran once and the original process survived. An earlier 0.4.0 emulator test also exercised airplane mode. These checks do not measure public network latency or battery use on physical devices.

Only the current terminal is rendered. Each online session retains 2,000 to 10,000 lines in memory, including visible lines. Leaving an offline terminal releases its buffer. Remote snapshots may omit history. Terminal history is never written to disk. Remote clipboard escape sequences cannot trigger local copy or paste.

## Sharing a terminal with a computer

The client checks `~/.robotou/bin/robotou` and PATH and leaves existing installations in place. Choose **＋ New terminal** to create one. By default this also installs a missing server. Disable this in the host editor to require confirmation. Cancelling leaves no installation directory.

Choose a running session under the same account to share input and output, or create a new one. On a computer, list names with `robotou server list` and attach with `robotou server attach NAME`. The desktop command can create a missing session. The phone uses the original session ID to resume.

New installations use bundled v0.8.1 static Linux builds for x86_64 and ARM64. The remote host needs a POSIX shell, tar, sha256sum, mktemp and ln with -T support. SSH transfers the archive into the user account and verifies it before extraction. No sudo or remote internet access is required. Use plain SSH on other hosts. Existing tmux and plain SSH profiles retain their mode. Resuming does not reinstall the server.

## Continuing after disconnection

| Action | Result |
| --- | --- |
| Tap a saved host | Create a terminal or choose an existing session in native mode. |
| Tap a session record | Switch if online, otherwise authenticate and resume. |
| Back arrow | Return to the host list and keep the connection open. |
| Disconnect | Close the mobile SSH transport while robotou or tmux continues remotely. |
| Remove record only | Forget the phone shortcut. Save the full session name first. |
| Run `exit` | Exit the shell. Native sessions are released when the shell ends. |

If a robotou or tmux session is missing, tap **Resume** to retry or **New session** to use the same host and terminal mode. If the session picker opens, choose **＋ New terminal**. The original tab stays available during this run. The app never creates a replacement automatically or replays commands.

The phone stores hosts, trusted fingerprints, tmux session IDs and optional encrypted credentials. It does not save output or queue input for replay. Check the outcome of any command submitted around a disconnect. Plain SSH tasks can end on disconnection. Reboots, process cleanup or tmux settings can also end persistent sessions.

## Shortcut reference

| Context | Controls |
| --- | --- |
| Hosts | n adds a host. Ctrl+F or Alt+N searches. Enter opens, F2 edits and Delete asks before removal. |
| Forms | Tab and Shift+Tab change fields. Ctrl+S saves and Esc cancels. |
| Sessions | F2 renames, Enter opens and Alt+A opens actions. Pinch the terminal to zoom. |
| Files | n creates a folder, Enter opens, F5 refreshes, F2 renames, Delete asks before removal and Esc closes. |
| Direction pad | Drag 32 dp per step with at least 90 ms between steps. Tap to open a cross-shaped pad. Tap an arrow for one step or hold it to repeat every 90 ms. Release to stop. Tap × to cancel. |
| Modifiers | Ctrl, Shift and Alt apply to the next key. Tap again to cancel. Shift changes digits to symbols and combines with Tab and arrows. |
| Terminal | With a selection, Esc cancels and Ctrl+Shift+C copies. Otherwise Esc goes to the host and Ctrl+Shift+C opens the transcript. Ctrl+Shift+V previews a paste. |
| Screenshots | Hosts and terminals allow screenshots. Password and passphrase prompts stay protected. Check for private output before sharing. |
| Global | Alt+A opens actions, Alt+K shows help and Android Back returns one level. |

## Build and test

Run in the repository root with JDK 17, Android SDK 35, Build Tools 35.0.0 and Python 3. The wrapper verifies the Gradle 8.13 download. Native Linux x64 loopback tests need /usr/bin/script. The shell recovery test also uses /bin/bash. Compatibility tests also need /usr/bin/tmux.

The native app builds without Node.js or npm. The preparation script downloads and verifies pinned terminal sources and Linux server archives.

```sh
python3 prepare-native.py
./gradlew :native:assembleDebug :native:lintDebug :native:assembleDebugAndroidTest
adb install -r native/build/outputs/apk/debug/native-debug.apk
# Dedicated API 29+ test emulator only
adb install -r -t native/build/outputs/apk/androidTest/debug/native-debug-androidTest.apk
adb shell am instrument -w io.github.robotou.ssh.nativeui.test/io.github.robotou.ssh.NativeSmoke
```

Use `./gradlew :native:assembleRelease :native:lintRelease` for an unsigned release. Maintainers sign outside the repository. Never add signing keys or passwords.

NativeSmoke checks terminal taps, handedness, Bluetooth controls, language fallback, the privacy link, support codes, fingerprints, startup, Keystore, form validation, cancellation, modifiers, gestures and parsing. For the Linux x86_64 loopback suite, replace the serial below with the dedicated emulator from `adb devices`. It leaves temporary host records. Do not use a daily device.

```sh
ROBOTOU_TEST_AVD=emulator-5582 ./gradlew :native:testDebugUnitTest --tests '*DeviceLoopTest*' --rerun-tasks
```

Set `ROBOTOU_TEST_ADDRESS_SERVER`, `ROBOTOU_TEST_METRICS_SERVER` and `ROBOTOU_TEST_LEGACY_SERVER` to absolute paths of Linux v0.10.0, preview.2 and v0.8.1 binaries respectively. Run `./gradlew :native:testDebugUnitTest` for the address and monitoring protocol checks. Routing tests use loopback and simulated links. Multi-network behavior requires a separate device check.

Set `ROBOTOU_TEST_IMAGE_SERVER` to the absolute path of an image-capable Linux server binary to activate the optional `DeviceLoopTest.manualResume` image checks. They require `/usr/lib/openssh/sftp-server`. The test generates a 3840 × 2160 PNG, checks three original-size viewports pixel by pixel and logs tile bytes, overview time and peak process RSS in the JUnit XML.

One Android 15 emulator loopback run for 0.8.13 used [server commit 06876f2](https://github.com/12Tall/robotou/commit/06876f29b2da672b72f421d7d34f69d77ac70036) and a 24,897,566-byte PNG. Opening the preview channel and decoding the 960 × 540 overview took 1.22 seconds. Panning right by 192 original pixels reduced tile data from 1,556,678 to 311,744 bytes. Peak process RSS was about 261 MiB including instrumentation and other screens. Byte counts exclude SSH overhead. Physical devices and remote networks may differ.

**Physical device check** · On a Linux x86_64 host prepared for the native build, connect an Android 10 or newer test device with USB debugging authorized. Run `tools/check-image-device.sh SERIAL /path/to/robotou` with the device serial. The script installs Robotou Image Test and its instrumentation separately, then connects to the local SSH fixture over a temporary ADB reverse port. Test host records remain in the isolated app. After a successful run, the script writes a report in Chinese to `native/build/reports/image-check/` with results for 2,048 sampled pixels after dragging, timing and transfer sizes.

[Upstream #324](https://github.com/12Tall/robotou/pull/324) at a96e6c5 also supports `image-pan-scaled-v1`. The client can reuse overlapping pixels at the same zoom. At 50% and 33.3%, the test compares each pixel of the incremental and complete viewports and reports tile bytes for both. Earlier servers continue to send the full scaled viewport.

For the legacy WebView app and shared SSH layer, install Node.js and npm as well.

```sh
python3 prepare-servers.py
npm ci --ignore-scripts
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
# Point CHROME to an existing Chromium or Chrome executable
CHROME=/usr/bin/chromium npm test
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

| Tests | Coverage |
| --- | --- |
| DeviceLoopTest | Deployment, shortcut strips, tablet sidebar and SFTP tree, device key login, resume, clearing credentials and sustained output. |
| DeviceIdentityTest | Existing authorizations, restricted duplicates and symbolic links. |
| NativeSessionTest | Cancellation, checksums, deployment, shared terminals, offline completion, original process and missing sessions. |
| ResumeTest | Loopback password login, key resume, PID and environment, missing sessions and fingerprint mismatches. Skips without tmux or script. |
| SshConnectionTest | Hosts, ports, session IDs and resume without creating a replacement. |
| mobile.test.mjs | Chromium with a simulated Android message port, languages, forms, touch, rotation, multiple sessions and restart recovery. |

For a physical device check, run this in a persistent test session. After the PID appears, enable airplane mode, close the app and wait at least 30 seconds before reconnecting. Select the original Robotou session from the host or use the saved tmux record. Compare the completion time and PID with `echo $$`.

```sh
echo "PID=$$"; sleep 30; echo "finished PID=$$"; date
```

## Scope and dependencies

Both clients use JSch and Bouncy Castle. The native client uses the Java terminal parser and Canvas renderer from [Termux v0.118.3](https://github.com/termux/termux-app/tree/v0.118.3). It excludes the local shell, JNI and process manager. No Termux installation is required. Read the [third-party notices](THIRD_PARTY.md) or open **Settings → Third-party licenses** offline.

The legacy client uses WebView and local xterm.js. System WebView 124 and 133 crashed in the same emulator environment. SSH fingerprints are stored by address and port. Android native screens handle credentials. The limit is eight simultaneous sessions.

The native client supports SFTP transfers and remote text editing. Port forwarding, plugins, Git, an agent and LSP are outside its scope. Sharing a remote terminal does not synchronize local host profiles.
