#!/usr/bin/env bash
# Repeats the short mixed-indexing run (RestartRecoveryDeviceTest#stoppedIndexingResumes) and counts phone restarts.
#
#   scripts/short_runs.sh <out-file> <runs> [arguments for the test, such as "-e pollMillis 200"]
#
# APKS=<folder with app-lab-androidTest.apk> keeps a test apk that a build in the meantime cannot change.
set -u
export MSYS_NO_PATHCONV=1
OUT=$1
RUNS=$2
EXTRA=${3:-}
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

restarts=0
echo "== $RUNS runs, arguments: ${EXTRA:-none}, started $(date +%H:%M)" | tee -a "$OUT"
for run in $(seq 1 "$RUNS"); do
  back
  wait_s 45
  adb shell pm list instrumentation | grep -q lab || { adb install -r "$TEST_APK" >/dev/null; adb shell sync; wait_s 30; }
  before=$(boots)
  started=$(date +%s)
  result=$(adb shell "am instrument -w -e sharedEngine on $EXTRA -e class com.memoryvault.app.quality.RestartRecoveryDeviceTest#stoppedIndexingResumes $RUNNER" 2>&1 | tail -3 | tr -d '\r' | tr '\n' ' ')
  ended=$(date +%s)
  wait_s 25
  back
  after=$(boots)
  restarts=$((restarts + after - before))
  echo "run $run: restarts $((after - before)), $((ended - started)) s, $result" | cut -c1-110 | tee -a "$OUT"
done
echo "TOTAL: $restarts restarts in $RUNS runs" | tee -a "$OUT"
