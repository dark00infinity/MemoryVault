#!/bin/sh
# Refuses a commit message that carries a Co-Authored-By trailer (this project's commits have no co-author lines).
if grep -qi '^[[:space:]]*co-authored-by:' "$1"; then
  echo "commit-msg: remove the Co-Authored-By line; this project's commits carry no co-author trailer." >&2
  exit 1
fi
exit 0
