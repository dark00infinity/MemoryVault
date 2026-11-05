#!/usr/bin/env bash
# Runs IndexingStepsTest one step at a time on the lab build and counts phone restarts per step.
#
#   scripts/index_steps.sh [out-file] [items] [step ...]     default steps: ocr embedcpu embedgpu db
#
# EXTRA="-e threads 2" passes more arguments to the test.
#
# A restart is a change of the phone's boot counter. The script waits for the phone to come back after one, then records how
# far the step got from its report file. Nothing here touches the real app: everything runs under com.memoryvault.app.lab.
set -u
export MSYS_NO_PATHCONV=1
OUT=${1:-index_steps.txt}
ITEMS=${2:-300}
shift 2 2>/dev/null
STEPS=${*:-ocr embedcpu embedgpu db}
LAB=com.memoryvault.app.lab
RUNNER=$LAB.test/androidx.test.runner.AndroidJUnitRunner

boots() { adb shell settings get global boot_count 2>/dev/null | tr -d '\r'; }
back() {
  until [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && [ -n "$(boots)" ]; do
    adb wait-for-device 2>/dev/null
    python -c "import time; time.sleep(5)"
  done
}

back
for step in $STEPS; do
  adb shell pm list instrumentation | grep -q lab || { adb install -r "${APKS:-app/build/outputs/apk/androidTest/lab}/app-lab-androidTest.apk" >/dev/null; adb shell sync; python -c "import time; time.sleep(30)"; }
  before=$(boots)
  started=$(date +%s)
  echo "== $step started $(date +%H:%M:%S), boot count $before" | tee -a "$OUT"
  result=$(adb shell "am instrument -w -e class com.memoryvault.app.quality.IndexingStepsTest -e step $step -e items $ITEMS ${EXTRA:-} $RUNNER" 2>&1 | tail -3 | tr -d '\r' | tr '\n' ' ')
  ended=$(date +%s)
  # A restart takes the link down a little after the test stops, so look only once the phone has had time to go.
  python -c "import time; time.sleep(20)"
  back
  after=$(boots)
  echo "$step: restarts $((after - before)), ran $((ended - started)) s, result: $result" | tee -a "$OUT"
  adb shell "run-as $LAB tail -n 3 files/index_step_$step.txt" 2>&1 | tr -d '\r' | tee -a "$OUT"
  [ "$after" != "$before" ] && adb shell "dumpsys dropbox | grep SYSTEM_LAST_KMSG | tail -n 1" | tee -a "$OUT"
  # The phone settles before the next step, so that one step's heat and load do not count against the next.
  python -c "import time; time.sleep(120)"
done
echo "ALL DONE $(date +%H:%M:%S)" | tee -a "$OUT"
