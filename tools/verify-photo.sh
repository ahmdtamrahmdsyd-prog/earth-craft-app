#!/usr/bin/env bash
# Decides whether the picture-picker run proved what it had to prove.
fail=0
check() { grep -q "$1" "$2" 2>/dev/null || { echo "FAILED: $3"; fail=1; }; }

check 'EC: picture chooser asked' shots-photo/photo-logcat.txt \
  "tapping the picture button never reached the app's file chooser"
check 'EC: picture back' shots-photo/photo-logcat.txt \
  "the picked picture never came back to the page"
if grep -q 'EC: picture back none' shots-photo/photo-logcat.txt; then
  echo "FAILED: the picker came back empty (nothing was chosen)"; fail=1
fi
if grep -q 'first unreadable' shots-photo/photo-logcat.txt; then
  echo "FAILED: the app could not read the picture it was given"; fail=1
fi
grep -q 'EC: picture back [0-9]* uri(s).*bytes=[1-9]' shots-photo/photo-logcat.txt \
  || { echo "FAILED: no picture bytes reached the page"; fail=1; }

[ -s shots-photo/3-picker.png ] || { echo "FAILED: no screenshot of the picker"; fail=1; }
[ -s shots-photo/4-after-pick.png ] || { echo "FAILED: no screenshot after picking"; fail=1; }

if grep -q 'Process: com.mohmed.earthcraft' shots-photo/photo-logcat.txt 2>/dev/null; then
  echo "FAILED: the app crashed"; grep -A5 'Process: com.mohmed.earthcraft' shots-photo/photo-logcat.txt | head -20; fail=1
fi

grep -h 'EC: picture' shots-photo/photo-logcat.txt || true
[ $fail -eq 0 ] && echo "OK: the picture button opens the system picker and the picked picture reaches the page"
exit $fail
