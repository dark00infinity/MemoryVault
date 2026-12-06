#!/bin/sh
# Installs the commit guard: pre-commit (checks must have passed on this tree) and commit-msg (no Co-Authored-By).
# Git for Windows runs these hooks with its own sh, so the .sh versions are the ones installed.
set -eu
cd "$(git rev-parse --show-toplevel)"
hooks="$(git rev-parse --git-path hooks)"
mkdir -p "$hooks"
printf '#!/bin/sh\nexec sh "$(git rev-parse --show-toplevel)/scripts/pre-commit.sh" "$@"\n' > "$hooks/pre-commit"
printf '#!/bin/sh\nexec sh "$(git rev-parse --show-toplevel)/scripts/commit-msg.sh" "$@"\n' > "$hooks/commit-msg"
chmod +x "$hooks/pre-commit" "$hooks/commit-msg"
echo "installed pre-commit and commit-msg in $hooks"
