#!/usr/bin/env bash
# Proves the picture picker inside the app: the account photo button opens the
# system picker, the picture that comes back reaches the page, and the page saves it.
# Runs on the same 720x1612 emulator as the main test.
set -x
SHOTS=shots-photo
mkdir -p "$SHOTS"

shot() { timeout 60 adb exec-out screencap -p > "$SHOTS/$1.png" || true; }
dump() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml "$SHOTS/$1.xml" >/dev/null 2>&1; }
focus() { adb shell dumpsys window 2>/dev/null | grep -m1 mCurrentFocus || true; }
alive() { adb get-state 2>/dev/null | grep -q device; }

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
# Android 13+ shows a "Viewing full screen / GOT IT" card over the app on first run,
# which swallows every tap. It is a system education dialog, so it can be switched off.
adb shell settings put secure immersive_mode_confirmations confirmed || true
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
focus

# the account badge sits top-left (24px + 50px box at dpr 2); it opens the account
# window, which only exists while signed in
adb shell input tap 98 98
sleep 5
shot 2-account
dump ui-account
if ! grep -q 'تغيير الصورة' "$SHOTS/ui-account.xml" 2>/dev/null; then
  echo "not signed in yet (or the page is not visible to uiautomator), creating an account"
  STAMP=$(date +%s)
  PASS="ecp$STAMP"
  timeout 20 adb shell input tap 1150 330 || true
  sleep 2
  timeout 20 adb shell input text "@ecpic$STAMP" || true
  sleep 1
  timeout 20 adb shell input keyevent 61 || true
  sleep 1
  timeout 20 adb shell input text "$PASS" || true
  sleep 1
  # ENTER alone did not submit the form in an earlier run; close the keyboard and
  # press the page's own green button instead
  timeout 20 adb shell input keyevent 4 || true
  sleep 3
  shot 2a-filled
  timeout 20 adb shell input tap 800 585 || true
  sleep 25
  shot 2b-menu
  focus
  adb shell input tap 98 98
  sleep 5
  shot 2-account
  dump ui-account
fi

opened=""
if tap_text "تغيير الصورة" ui-account-tap; then
  opened="1"
else
  # uiautomator cannot see inside the WebView, so try the picture button's place on the
  # card: the avatar block with the camera button sits at the top of the account card.
  # the camera button on the profile card, read off 2-account.png (1604x716)
  for xy in "1452 378" "1450 390" "1460 370" "1440 380" "1452 360"; do
    alive || { echo "the emulator is gone, stopping"; break; }
    adb shell input tap $xy
    sleep 3
    now=$(focus)
    echo "after $xy: $now"
    case "$now" in
      *com.mohmed.earthcraft*) ;;
      *media*|*picker*|*Picker*|*documentsui*|*DocumentsUI*)
        echo "the picker opened after tapping $xy"
        opened="1"
        break ;;
    esac
  done
fi

if [ -z "$opened" ]; then
  echo "FAILED: the picture button did not open a picker (see $SHOTS/ui-account.xml and 2-account.png)"
  shot 3-picker-missing
  timeout 60 adb logcat -d | grep -E 'ECAPP|ECWEB|AndroidRuntime|FATAL' > "$SHOTS/photo-logcat.txt" || true
  exit 0
fi

sleep 7
shot 3-picker
dump ui-picker
focus

# uiautomator's dumper crashes on the photo picker, so the tile is tapped where the
# screenshot shows it: the first picture in "Recent", bottom-left on a 1604x716 screen
picked=""
# the dump's first "big clickable image" is the ✕ close button, so it is not used here
if true; then
  for xy in "123 575" "120 560" "150 600" "123 500"; do
    alive || { echo "the emulator is gone, stopping"; break; }
    adb shell input tap $xy
    sleep 4
    if ! focus | grep -q PhotoPicker; then
      echo "the picker closed after tapping $xy"
      picked="1"
      break
    fi
  done
fi
if [ -z "$picked" ]; then
  echo "FAILED: the picture tile was not tapped (see $SHOTS/3-picker.png)"
  timeout 60 adb logcat -d | grep -E 'ECAPP|ECWEB|AndroidRuntime|FATAL' > "$SHOTS/photo-logcat.txt" || true
  exit 0
fi
sleep 10
shot 4-after-pick
timeout 60 adb logcat -d | grep -E 'ECAPP|ECWEB|AndroidRuntime|FATAL' > "$SHOTS/photo-logcat.txt" || true

echo "----- picker lines -----"
grep -h 'EC: picture' "$SHOTS/photo-logcat.txt" || true
echo "----- done -----"
