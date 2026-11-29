#!/usr/bin/env bash
# Chaos drills for a connected phone (task P8.3). Each drill breaks something while the app is working, then checks that the
# saved items are still sound (HealthCheckTest: SQLCipher integrity check, no orphan chunks) and that the app starts.
#
#   scripts/chaos.sh            all drills
#   scripts/chaos.sh kill trim  only the named ones: kill, trim, airplane, timezone
#
# The app and the test APK must be installed (./gradlew :app:installDebug :app:installDebugAndroidTest). The drills do not
# delete anything and use adb only. Read the expected outcome printed before each drill, and compare it with what you see.
set -u
PKG=com.memoryvault.app
RUNNER=$PKG.test/androidx.test.runner.AndroidJUnitRunner
export MSYS_NO_PATHCONV=1

adb get-state >/dev/null 2>&1 || { echo "no phone connected"; exit 1; }
# These drills run on the real vault. Export it first (Settings -> Export vault) and say so:  VAULT_EXPORTED=yes scripts/chaos.sh
[ "${VAULT_EXPORTED:-}" = yes ] || { echo "export the vault first (Settings -> Export vault), then run: VAULT_EXPORTED=yes scripts/chaos.sh"; exit 1; }

health() {
  adb logcat -c
  out=$(adb shell am instrument -w -e vaultExported yes -e class $PKG.HealthCheckTest $RUNNER 2>&1)
  adb logcat -d -s HEALTH | tail -1 | cut -c34-
  echo "$out" | grep -q "^OK" && echo "  HEALTH: ok" || { echo "  HEALTH: FAILED"; echo "$out" | tail -8; }
}

starts() {
  adb logcat -c
  adb shell am start -n $PKG/.MainActivity >/dev/null
  sleep 8
  if adb logcat -d | grep -q "FATAL EXCEPTION"; then echo "  START: crashed"; adb logcat -d | grep -A6 "FATAL EXCEPTION" | head -10; else echo "  START: ok"; fi
  adb logcat -d | grep -E "DatabaseModule: database" | tail -1 | cut -c34-
}

drill_kill() {
  echo "== kill: the process is killed while the app is working (re-embedding or ingesting)"
  echo "   expected: after a restart the app opens, no data is lost, interrupted work resumes by itself"
  adb shell am start -n $PKG/.MainActivity >/dev/null; sleep 4
  adb shell cmd jobscheduler run -f $PKG 1 >/dev/null 2>&1   # nudges WorkManager's background work
  sleep 2
  adb shell am kill $PKG
  adb shell am force-stop $PKG
  starts; health
}

drill_trim() {
  echo "== trim: the system asks for memory back during an answer"
  echo "   expected: the answer ends (the model is freed after it) and the next question loads the model again"
  adb shell am start -n $PKG/.MainActivity >/dev/null; sleep 4
  adb shell am send-trim-memory $PKG RUNNING_CRITICAL
  sleep 3
  starts; health
}

drill_airplane() {
  echo "== airplane: the network is cut and restored (start a model download first for the real test)"
  echo "   expected: a download pauses and resumes; searching and asking keep working offline"
  adb shell cmd connectivity airplane-mode enable
  sleep 5
  starts
  adb shell cmd connectivity airplane-mode disable
  sleep 3; health
}

drill_timezone() {
  echo "== timezone: the time zone changes before a 'this week' question is asked"
  echo "   expected: day boundaries follow the new zone; nothing breaks (ask 'what did I save today' before and after)"
  old=$(adb shell getprop persist.sys.timezone | tr -d '\r')
  adb shell service call alarm 3 s16 Pacific/Kiritimati >/dev/null 2>&1
  sleep 2; starts
  adb shell service call alarm 3 s16 "${old:-Asia/Kolkata}" >/dev/null 2>&1
  health
}

drills=("$@"); [ ${#drills[@]} -eq 0 ] && drills=(kill trim airplane timezone)
for d in "${drills[@]}"; do
  case $d in
    kill) drill_kill ;; trim) drill_trim ;; airplane) drill_airplane ;; timezone) drill_timezone ;;
    *) echo "unknown drill: $d" ;;
  esac
  echo
done
