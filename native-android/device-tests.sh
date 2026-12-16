#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
case "$1" in
    cover) resolution=1080x2520 ;;
    unfolded) resolution=1968x2184 ;;
    *) exit 2 ;;
esac
adb shell wm size "$resolution"
adb shell wm density 420
adb shell wm size
adb shell wm density
mkdir -p screenshots
adb shell rm -rf /sdcard/Download/planner-tests
status=0
gradle --no-daemon :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.expectedResolution="$resolution" || status=$?
adb pull /sdcard/Download/planner-tests screenshots/ || true
# The instrumentation runner uninstalls the tested package after completing.
# Reinstall the same debug APK before capturing the visual matrix.
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell wm size "$resolution"
adb shell wm density 420
adb shell wm size
adb shell wm density
adb shell am force-stop ru.planner.standalone
adb shell am start -n ru.planner.standalone/.MainActivity
sleep 3
for scale in 0.5 0.75 1.0 1.25 1.5; do
    adb shell settings put system font_scale "$scale"
    for mode in no yes; do
        adb shell cmd uimode night "$mode"
        # Wait for the activity to render after configuration recreation, not a fixed blank launch frame.
        for attempt in $(seq 1 12); do
            adb shell uiautomator dump /sdcard/planner-window.xml >/dev/null 2>&1 || true
            if adb shell cat /sdcard/planner-window.xml 2>/dev/null | grep -q 'Планировщик'; then break; fi
            sleep 1
        done
        adb exec-out screencap -p > "screenshots/$1-$scale-$mode.png"
    done
done
# Capture every primary section at the normal font scale, in both themes.
adb shell settings put system font_scale 1.0
for mode in no yes; do
    adb shell cmd uimode night "$mode"
    sleep 2
    for label in План Покупки Заметки Рецепты Меню; do
        adb shell uiautomator dump /sdcard/planner-window.xml >/dev/null
        adb pull /sdcard/planner-window.xml screenshots/window.xml >/dev/null
        xy=$(python3 - "$label" <<'PYXML'
import sys,re,xml.etree.ElementTree as ET
label=sys.argv[1]
matches=[]
for node in ET.parse("screenshots/window.xml").iter("node"):
    if label in (node.get("text"),node.get("content-desc")):
        nums=list(map(int,re.findall(r"\d+",node.get("bounds",""))))
        if len(nums)==4: matches.append(nums)
if not matches: raise SystemExit(f"Navigation label not found: {label}")
x,y,r,b=max(matches,key=lambda v:v[3])
print((x+r)//2,(y+b)//2)
PYXML
)
        adb shell input tap $xy
        sleep 2
        adb exec-out screencap -p > "screenshots/$1-section-$label-$mode.png"
    done
done
# Prove physical screenshot dimensions instead of assuming wm overrides took effect.
python3 - "$resolution" <<'PYSIZE'
import pathlib,struct,sys
expected=tuple(map(int,sys.argv[1].split("x")))
for p in pathlib.Path("screenshots").glob("*.png"):
    with p.open("rb") as f:
        header=f.read(24)
    size=struct.unpack(">II",header[16:24])
    print(f"{p.name}: {size[0]}x{size[1]}")
    if size!=expected: raise SystemExit(f"Unexpected physical screenshot size {size}; expected {expected}")
PYSIZE
adb shell wm size reset
adb shell wm density reset
adb shell settings put system font_scale 1.0
exit "$status"
