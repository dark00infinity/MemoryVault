#!/usr/bin/env bash
# Stops indexing dead, then checks that it resumes with nothing lost or doubled (RestartRecoveryDeviceTest).
#
#   scripts/restart_check.sh kill      kills the process in the middle of the work
#   scripts/restart_check.sh reboot    restarts the phone in the middle of the work
#
# Runs on the lab build, on a database of its own; the real vault is not touched.
set -u
export MSYS_NO_PATHCONV=1
MODE=${1:-kill}
LAB=com.memoryvault.app.lab
RUNNER=$LAB.test/androidx.test.runner.AndroidJUnitRunner
TEST=com.memoryvault.app.quality.RestartRecoveryDeviceTest
wait_s() { python -c "import time; time.sleep($1)"; }

adb logcat -c
adb shell "am instrument -e class $TEST#startPhase -e phase start $RUNNER" >/dev/null
# Half the items are finished when the slow part begins.
until adb logcat -d -s RESTART 2>/dev/null | grep -q "finished 22"; do wait_s 1; done
if [ "$MODE" = reboot ]; then
  adb reboot
  wait_s 20
  adb wait-for-device
  until [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; do wait_s 3; done
  wait_s 20
else
  adb shell "am force-stop $LAB"
  wait_s 3
fi
adb logcat -c
adb shell "am instrument -w -e class $TEST#verifyPhase -e phase verify $RUNNER" 2>&1 | tail -n 4
adb logcat -d -s RESTART | cut -c34-
