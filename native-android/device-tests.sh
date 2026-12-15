#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
case "$1" in
    cover) adb shell wm size 1080x2520 ;;
    unfolded) adb shell wm size 1968x2184 ;;
    *) exit 2 ;;
esac
adb shell wm density 420
mkdir -p screenshots
adb shell rm -rf /sdcard/Download/planner-tests
status=0
gradle --no-daemon :app:connectedDebugAndroidTest || status=$?
adb pull /sdcard/Download/planner-tests screenshots/ || true
# The instrumentation runner uninstalls the tested package after completing.
# Reinstall the same debug APK before capturing the visual matrix.
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am force-stop ru.planner.standalone
adb shell am start -n ru.planner.standalone/.MainActivity
sleep 3
for scale in 0.5 0.75 1.0 1.25 1.5; do
    adb shell settings put system font_scale "$scale"
    for mode in no yes; do
        adb shell cmd uimode night "$mode"
        sleep 2
        adb exec-out screencap -p > "screenshots/$1-$scale-$mode.png"
    done
done
# Capture every primary section at the normal font scale, in both themes.
adb shell settings put system font_scale 1.0
case "$1" in
    cover) width=1080; height=2520 ;;
    unfolded) width=1968; height=2184 ;;
esac
for mode in no yes; do
    adb shell cmd uimode night "$mode"
    sleep 2
    for i in 0 1 2 3 4; do
        adb shell input tap "$((width*(2*i+1)/10))" "$((height-130))"
        sleep 2
        adb exec-out screencap -p > "screenshots/$1-section-$i-$mode.png"
    done
done
adb shell wm size reset
adb shell wm density reset
adb shell settings put system font_scale 1.0
exit "$status"
