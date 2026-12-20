#!/bin/sh
# Install only the desktop client for this release, with no background services.
set -eu
install_robotou_clipboard() (
    base=https://github.com/12Tall/robotou_mobile/releases/download/android-v0.7.0
    case "$(uname -s)/$(uname -m)" in
        Linux/x86_64)
            file=robotou-clipboard-linux-x86_64
            expected=6ce5e7d279c615b0a06396131b39c4de7c6489677a6072c12b4a1e9ebb3cb19e
            ;;
        Darwin/arm64|Darwin/x86_64)
            file=robotou-clipboard-macos-universal
            expected=e378ef5d91464a7613c81eefc5849816769a7133cbf7337abe5c1b3beecb78a8
            ;;
        *) echo 'Supported: Linux x86_64, macOS arm64 and x86_64.' >&2; exit 1 ;;
    esac
    dir="$HOME/.local/bin"
    mkdir -p "$dir"
    tmp=$(mktemp "$dir/.robotou-clipboard.XXXXXXXX")
    trap 'rm -f "$tmp"' EXIT
    curl --proto '=https' --proto-redir '=https' -fsSL "$base/$file" -o "$tmp"
    if command -v sha256sum >/dev/null; then
        digest=$(sha256sum <"$tmp")
    else
        digest=$(shasum -a 256 <"$tmp")
    fi
    [ "${digest%% *}" = "$expected" ] || { echo "SHA-256 mismatch" >&2; exit 1; }
    chmod 755 "$tmp"
    "$tmp" --version
    mv -f "$tmp" "$dir/robotou-clipboard"
    printf 'Installed %s\n' "$dir/robotou-clipboard"
    if [ "$(uname -s)" = Linux ]; then
        if [ -n "${WAYLAND_DISPLAY:-}" ]; then tools='sdptool wl-copy wl-paste'; else tools='sdptool xclip'; fi
        for tool in $tools; do
            command -v "$tool" >/dev/null || printf 'Missing runtime tool: %s\n' "$tool" >&2
        done
    fi
)
install_robotou_clipboard
