#!/usr/bin/env bash
# Run from a prepared Linux checkout. Only the dedicated image test packages are installed.
set -euo pipefail
cd "$(dirname "$0")/.."
if [[ $# != 2 || -z "$1" || ! -x "$2" || ! -f "$2" ]]; then
    echo 'Usage: tools/check-image-device.sh DEVICE_SERIAL /path/to/robotou' >&2
    exit 2
fi
export ROBOTOU_TEST_IMAGE_DEVICE="$1"
export ROBOTOU_TEST_IMAGE_SERVER
ROBOTOU_TEST_IMAGE_SERVER=$(realpath "$2")
unset ROBOTOU_TEST_AVD
[[ -x /usr/lib/openssh/sftp-server ]] || { echo 'Install openssh-sftp-server first.' >&2; exit 1; }
device=(adb -s "$1")
[[ "$("${device[@]}" get-state)" == device ]]
api=$("${device[@]}" shell getprop ro.build.version.sdk | tr -d '\r')
[[ "$api" =~ ^[0-9]+$ && "$api" -ge 29 ]] || { echo 'Android 10 or newer is required for instrumentation.' >&2; exit 1; }
build=("${GRADLE:-./gradlew}" -PimageProbe --max-workers=3)
"${build[@]}" :native:assembleDebug :native:assembleDebugAndroidTest
apk=native/build/outputs/apk
"${device[@]}" install -r "$apk/debug/native-debug.apk"
"${device[@]}" install -r -t "$apk/androidTest/debug/native-debug-androidTest.apk"
"${build[@]}" :native:testDebugUnitTest --tests '*DeviceLoopTest.manualResume' --rerun
report=native/build/test-results/testDebugUnitTest/TEST-io.github.robotou.ssh.DeviceLoopTest.xml
grep 'stage=image loop' "$report"
grep -q 'stage=image loop done' "$report"
log="$report"
platform="未检测到模拟器标记的设备（请核实）"
if [[ "$1" == emulator-* || "$("${device[@]}" shell getprop ro.kernel.qemu | tr -d '\r')" == 1 ]]; then
    platform="Android 模拟器"
fi
dir=native/build/reports/image-check
mkdir -p "$dir"
path=$(mktemp "$dir/image-check-XXXXXXXX.md")
if ! LC_ALL=C awk -v api="$api" -v platform="$platform" -v timestamp="$(date -u '+%Y-%m-%d %H:%M:%S UTC')" \
        -f tools/image-check-report.awk "$log" > "$path"; then
    rm -f -- "$path"
    exit 1
fi
echo "Report saved to $path"
