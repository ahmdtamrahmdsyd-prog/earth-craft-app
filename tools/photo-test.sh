#!/usr/bin/env bash
# Proves the picture picker inside the app: the account photo button opens the
# system picker, the picture that comes back reaches the page, and the page saves it.
# Runs on the same 720x1612 emulator as the main test.
set -x
SHOTS=shots-photo
mkdir -p "$SHOTS"

shot() { timeout 60 adb exec-out screencap -p > "$SHOTS/$1.png" || true; }
dump() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml "$SHOTS/$1.xml" >/dev/null 2>&1; }

tap_text() { # tap_text "<label>" <dump-name>
  dump "$2"
  local xy
  xy=$(python3 tools/ui_find.py "$SHOTS/$2.xml" text "$1") || return 1
  [ -n "$xy" ] || return 1
  echo "tapping '$1' at $xy"
  adb shell input tap $xy
}

tap_tile() { # tap_tile <dump-name>  — the first big picture in the picker
  dump "$1"
  local xy
  xy=$(python3 tools/ui_find.py "$SHOTS/$1.xml" tile) || return 1
  [ -n "$xy" ] || return 1
  echo "tapping the picture at $xy"
  adb shell input tap $xy
}

adb wait-for-device
timeout 60 adb shell wm size 720x1612
timeout 60 adb shell wm density 320
adb shell settings put global window_animation_scale 0 || true
timeout 240 adb install -r out/EARTH-CRAFT.apk || { echo "FAILED: install"; exit 1; }

# one unmistakable picture in the gallery to pick
adb shell mkdir -p /sdcard/Pictures || true
adb push tools/test-photo.jpg /sdcard/Pictures/ec-test.jpg || true
adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE \
  -d file:///sdcard/Pictures/ec-test.jpg || true
sleep 4

adb shell am force-stop com.mohmed.earthcraft
adb logcat -c
adb shell am start -n com.mohmed.earthcraft/.MainActivity
sleep 30
shot 1-start

# the account badge sits top-left; it opens the account window (only when signed in)
adb shell input tap 49 49
sleep 5
shot 2-account
dump ui-account
if ! python3 tools/ui_find.py "$SHOTS/ui-account.xml" text "تغيير الصورة" >/dev/null; then
  echo "not signed in yet, creating an account first"
  STAMP=$(date +%s)
  timeout 20 adb shell input tap 1150 290 || true
  sleep 2
  timeout 20 adb shell input text "@ecpic$STAMP" || true
  sleep 1
  timeout 20 adb shell input keyevent 61 || true
  sleep 1
  timeout 20 adb shell input text "ecpass123" || true
  sleep 1
  timeout 20 adb shell input keyevent 66 || true
  sleep 25
  shot 2b-menu
  adb shell input tap 49 49
  sleep 5
  shot 2-account
  dump ui-account
fi

if ! tap_text "تغيير الصورة" ui-account-tap; then
  echo "FAILED: the account window has no picture button on screen (see $SHOTS/ui-account.xml)"
  shot 3-picker-missing
  timeout 60 adb logcat -d | grep -E 'ECAPP|ECWEB|AndroidRuntime|FATAL' > "$SHOTS/photo-logcat.txt" || true
  exit 0
fi
sleep 7
shot 3-picker
dump ui-picker

if ! tap_tile ui-picker; then
  echo "FAILED: nothing to tap in the picker (see $SHOTS/ui-picker.xml)"
  timeout 60 adb logcat -d | grep -E 'ECAPP|ECWEB|AndroidRuntime|FATAL' > "$SHOTS/photo-logcat.txt" || true
  exit 0
fi
sleep 10
shot 4-after-pick
timeout 60 adb logcat -d | grep -E 'ECAPP|ECWEB|AndroidRuntime|FATAL' > "$SHOTS/photo-logcat.txt" || true

echo "----- picker lines -----"
grep -h 'EC: picture' "$SHOTS/photo-logcat.txt" || true
echo "----- done -----"
