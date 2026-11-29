#!/bin/sh
# Runs the four checks the commit guard needs and, only if all pass, records the tree they passed on.
#
#   :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest
#
# The stamp (.git/verified-tree) holds a fingerprint of the staged code. scripts/pre-commit.sh refuses a commit whose
# fingerprint differs, so a change made after the checks must be checked again. Needs JDK 17 (JDK 25 breaks Robolectric).
#
# Usage:  git add -A && scripts/verify.sh && git commit -m "..."
set -eu
cd "$(git rev-parse --show-toplevel)"

major=$(java -version 2>&1 | sed -n 's/.*version "\([0-9]*\).*/\1/p' | head -1)
if [ -n "$major" ] && [ "$major" -gt 21 ]; then
  echo "verify: java $major found; use JDK 17 (set JAVA_HOME). Robolectric fails on newer JDKs." >&2
  exit 1
fi

rm -f "$(git rev-parse --git-path verified-tree)"
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest --console=plain
sh scripts/tree-fingerprint.sh > "$(git rev-parse --git-path verified-tree)"
echo "verify: all four tasks passed; recorded $(cat "$(git rev-parse --git-path verified-tree)")"
