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
adb shell am start -W -n com.mohmed.earthcraft/.MainActivity
sleep 35
timeout 60 adb exec-out screencap -p > shots/1-open-from-apk.png || true
timeout 60 adb logcat -d | grep -E 'ECAPP|ECWEB|chromium' > shots/1-logcat.txt || true

adb shell am force-stop com.mohmed.earthcraft
adb logcat -c
adb shell am start -n com.mohmed.earthcraft/.MainActivity -e ec_base http://10.0.2.2:8080/
sleep 32
timeout 60 adb exec-out screencap -p > shots/2-download-run.png || true
timeout 60 adb logcat -d | grep -E 'ECAPP|ECWEB|chromium' > shots/2-logcat.txt || true
adb shell am force-stop com.mohmed.earthcraft
sleep 3

adb logcat -c
adb shell am start -n com.mohmed.earthcraft/.MainActivity -e ec_base http://10.0.2.2:8080/
sleep 32
timeout 60 adb exec-out screencap -p > shots/3-after-update.png || true
timeout 60 adb logcat -d | grep -E 'ECAPP|ECWEB|chromium' > shots/3-logcat.txt || true

echo "----- what each launch served -----"
grep -h 'EC: serve=' shots/*-logcat.txt || true
echo "----- update lines -----"
grep -h 'EC: ' shots/2-logcat.txt | head -20 || true

fail=0
grep -q 'EC: serve=assets' shots/1-logcat.txt || { echo "FAILED: first launch did not come from the APK copy"; fail=1; }
grep -q '"canvas":true' shots/1-logcat.txt || { echo "FAILED: no canvas on the page"; fail=1; }
grep -q '"three":true' shots/1-logcat.txt || { echo "FAILED: three.js did not load inside the WebView"; fail=1; }
grep -q '"fb":true' shots/1-logcat.txt || { echo "FAILED: Firebase did not load inside the WebView"; fail=1; }
grep -q 'EC: serve=live' shots/3-logcat.txt || { echo "FAILED: the app did not switch to the downloaded version on the next launch"; fail=1; }
grep -q 'TESTV2' shots/3-logcat.txt || { echo "FAILED: the downloaded page is not the one on screen"; fail=1; }
[ $fail -eq 0 ] || exit 1
echo "OK: opens from the APK, three.js + Firebase load, and the server update is in use after reopen"
