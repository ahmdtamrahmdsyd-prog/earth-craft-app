#!/usr/bin/env bash
# The emulator step sometimes hangs while GitHub tears the emulator down, after the
# test itself has finished. So the emulator step is allowed to fail, and this script
# is what decides whether the run is good.
fail=0
check() { grep -q "$1" "$2" || { echo "FAILED: $3"; fail=1; }; }
check 'EC: serve=assets' shots/1-logcat.txt "first launch did not come from the copy inside the APK"
check 'canvas[^,]*true'  shots/1-logcat.txt "no canvas on the page"
check 'three[^,]*true'   shots/1-logcat.txt "three.js did not load inside the WebView"
check 'fb[^,]*true'      shots/1-logcat.txt "Firebase did not load inside the WebView"
check 'EC: newer copy ready' shots/2-logcat.txt "the app did not see the newer copy while running"
check 'EC: hot-applied'  shots/2-logcat.txt "the update did not switch on in the same session"
check 'EC: serve=live'   shots/3-logcat.txt "did not switch to the downloaded version on the next launch"
check 'TESTV2'           shots/3-logcat.txt "the page on screen is not the downloaded one"
[ -s shots/4-keyboard-open.png ] || { echo "FAILED: no screenshot with the keyboard open"; fail=1; }
[ -s shots/5-keyboard-closed.png ] || { echo "FAILED: no screenshot with the keyboard closed"; fail=1; }
[ -s shots/1-open-from-apk.png ] || { echo "FAILED: no screenshot from launch 1"; fail=1; }
[ -s shots/3-after-update.png ] || { echo "FAILED: no screenshot after the update"; fail=1; }
[ -s shots/6-launcher.png ] || { echo "FAILED: no screenshot of the launcher"; fail=1; }
[ -s shots/0-launch.png ] || { echo "FAILED: no screenshot of the first launch frame"; fail=1; }
if grep -q 'FATAL EXCEPTION' shots/*-logcat.txt 2>/dev/null; then
  echo "FAILED: the app crashed"; grep -h -A3 'FATAL EXCEPTION' shots/*-logcat.txt | head -20; fail=1
fi
grep -h 'EC: serve=' shots/*-logcat.txt || true
[ $fail -eq 0 ] && echo "OK: opens from the APK copy, three.js + Firebase load, a newer copy shows up in the same session and after reopen"
exit $fail
