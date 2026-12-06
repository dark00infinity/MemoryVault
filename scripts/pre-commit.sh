#!/bin/sh
# Refuses a commit unless scripts/verify.sh passed on exactly the code being committed.
cd "$(git rev-parse --show-toplevel)" || exit 1
stamp="$(git rev-parse --git-path verified-tree)"
now=$(sh scripts/tree-fingerprint.sh)
if [ ! -f "$stamp" ]; then
  echo "pre-commit: the checks have not been run. Stage your change, then run scripts/verify.sh (or scripts/verify.ps1)." >&2
  exit 1
fi
if [ "$(cat "$stamp")" != "$now" ]; then
  echo "pre-commit: the code changed since the checks passed. Run scripts/verify.sh again." >&2
  exit 1
fi
exit 0
