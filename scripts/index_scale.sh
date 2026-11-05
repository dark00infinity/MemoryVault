#!/usr/bin/env bash
# Runs IndexingScaleTest until all items are indexed, starting it again after every phone restart, and counts the restarts.
#
#   scripts/index_scale.sh [out-file] [items]
#
# Uses the app's own engine and an encrypted database file, on the lab build; the real vault is not touched. The test apk is
# installed again if a restart lost it (a restart can undo the last minute of writes on the phone).
set -u
export MSYS_NO_PATHCONV=1
OUT=${1:-index_scale_run.txt}
ITEMS=${2:-1000}
LAB=com.memoryvault.app.lab
RUNNER=$LAB.test/androidx.test.runner.AndroidJUnitRunner
TEST_APK=${APKS:-app/build/outputs/apk/androidTest/lab}/app-lab-androidTest.apk

wait_s() { python -c "import time; time.sleep($1)"; }
boots() { adb shell settings get global boot_count 2>/dev/null | tr -d '\r'; }
back() {
  until [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && [ -n "$(boots)" ]; do
    adb wait-for-device 2>/dev/null
    wait_s 5
  done
}

back
first=$(boots)
fresh="-e fresh on"
begun=$(date +%s)
for attempt in 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20; do
  adb shell pm list instrumentation | grep -q lab || { adb install -r "$TEST_APK" >/dev/null; adb shell sync; wait_s 30; }
  started=$(date +%s)
  result=$(adb shell "am instrument -w -e class com.memoryvault.app.quality.IndexingScaleTest -e sharedEngine on -e items $ITEMS $fresh $RUNNER" 2>&1 | tail -3 | tr -d '\r' | tr '\n' ' ')
  ended=$(date +%s)
  fresh=""
  wait_s 25
  back
  echo "attempt $attempt ran $((ended - started)) s, restarts so far $(($(boots) - first)): $result" | tee -a "$OUT"
  adb shell "run-as $LAB tail -n 2 files/index_scale.txt" 2>&1 | tr -d '\r' | cut -c1-220 | tee -a "$OUT"
  adb shell "run-as $LAB tail -n 1 files/index_scale.txt" 2>/dev/null | grep -q "^END" && break
  wait_s 60
done
echo "ALL DONE: restarts $(($(boots) - first)), $(($(date +%s) - begun)) s from start to end" | tee -a "$OUT"
adb shell "run-as $LAB cat files/index_scale.txt" 2>&1 | tr -d '\r' | cut -c1-220 >> "$OUT"
