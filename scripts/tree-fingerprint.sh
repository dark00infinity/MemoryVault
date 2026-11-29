#!/bin/sh
# Prints a fingerprint of what is staged and can change the build or the tests. Notes, reports, research scripts and
# these guard scripts are left out, so updating PROGRESS.md after the checks does not invalidate them.
# Honours GIT_INDEX_FILE, so it also works inside `git commit -a`.
git ls-files -s -- . ':!docs' ':!reports' ':!research' ':!scripts' ':!*.md' ':!.github' | git hash-object --stdin
