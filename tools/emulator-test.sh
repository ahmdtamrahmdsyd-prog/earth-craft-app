#!/usr/bin/env bash
# Runs the built APK on an emulator set to Mohamed's phone size (720x1612).
# 1) cold start from the copy inside the APK
# 2) point the updater at a test hosting that has a "new version"
# 3) reopen: the downloaded version must be the one on screen
set -x
mkdir -p shots

adb wait-for-device
timeout 60 adb shell wm size 720x1612
timeout 60 adb shell wm density 320
adb shell settings put global window_animation_scale 0 || true
timeout 240 adb install -r out/EARTH-CRAFT.apk || { echo "FAILED: install"; exit 1; }

( cd update-server && nohup python3 -m http.server 8080 >/tmp/httpd.log 2>&1 & )
sleep 2
curl -sS http://127.0.0.1:8080/version.json | head -5

adb shell am force-stop com.mohmed.earthcraft
adb logcat -c
adb shell am start -n com.mohmed.earthcraft/.MainActivity
sleep 2
timeout 60 adb exec-out screencap -p > shots/0-launch.png || true
sleep 33
timeout 60 adb exec-out screencap -p > shots/1-open-from-apk.png || true
timeout 60 adb logcat -d | grep -E 'ECAPP|ECWEB|chromium|AndroidRuntime|FATAL' > shots/1-logcat.txt || true

adb shell am force-stop com.mohmed.earthcraft
adb logcat -c
adb shell am start -n com.mohmed.earthcraft/.MainActivity -e ec_base http://10.0.2.2:8080/
sleep 40
timeout 60 adb exec-out screencap -p > shots/2-download-run.png || true
timeout 60 adb logcat -d | grep -E 'ECAPP|ECWEB|chromium|AndroidRuntime|FATAL' > shots/2-logcat.txt || true
adb shell am force-stop com.mohmed.earthcraft
sleep 3

adb logcat -c
adb shell am start -n com.mohmed.earthcraft/.MainActivity -e ec_base http://10.0.2.2:8080/
sleep 40
timeout 60 adb exec-out screencap -p > shots/3-after-update.png || true
timeout 60 adb logcat -d | grep -E 'ECAPP|ECWEB|chromium|AndroidRuntime|FATAL' > shots/3-logcat.txt || true

echo "----- what each launch served -----"
grep -h 'EC: serve=' shots/*-logcat.txt || true
echo "----- update lines -----"
grep -h 'EC: ' shots/2-logcat.txt | head -20 || true

# 4) the login page with the keyboard open and closed: no gap may show
adb shell am force-stop com.mohmed.earthcraft
adb logcat -c
adb shell am start -n com.mohmed.earthcraft/.MainActivity
sleep 25
adb shell settings put secure show_ime_with_hard_keyboard 1 || true
timeout 20 adb shell input tap 840 450 || true
sleep 3
timeout 20 adb shell input text ecapp || true
sleep 5
timeout 60 adb exec-out screencap -p > shots/4-keyboard-open.png || true
timeout 20 adb shell input keyevent 4 || true
sleep 3
timeout 60 adb exec-out screencap -p > shots/5-keyboard-closed.png || true
timeout 60 adb logcat -d | grep -E 'ECAPP|ECWEB|AndroidRuntime|FATAL' > shots/4-logcat.txt || true

# 6) the app icon as the launcher shows it
adb shell am force-stop com.mohmed.earthcraft
timeout 20 adb shell input keyevent KEYCODE_HOME || true
sleep 5
timeout 60 adb exec-out screencap -p > shots/6-home.png || true
timeout 20 adb shell input swipe 360 1200 360 300 300 || true
sleep 6
timeout 60 adb exec-out screencap -p > shots/6-launcher.png || true

# 7) create an account from the login page: the menu must show, with the account
#    badge fully inside the screen (it used to sit on the edge)
adb shell am force-stop com.mohmed.earthcraft
adb logcat -c
adb shell am start -n com.mohmed.earthcraft/.MainActivity
sleep 30
STAMP=$(date +%s)
timeout 60 adb exec-out screencap -p > shots/7-before-signup.png || true
timeout 20 adb shell input tap 1150 290 || true
sleep 2
timeout 20 adb shell input text "@ecauto$STAMP" || true
sleep 1
timeout 20 adb shell input keyevent 61 || true
sleep 1
timeout 20 adb shell input text "ecpass123" || true
sleep 1
timeout 20 adb shell input keyevent 66 || true
sleep 25
timeout 60 adb exec-out screencap -p > shots/7-after-signup.png || true
timeout 60 adb logcat -d | grep -E 'ECAPP|ECWEB|AndroidRuntime|FATAL' > shots/7-logcat.txt || true

echo "----- done, see tools/verify-shots.sh for the checks -----"
