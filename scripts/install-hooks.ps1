# Installs the commit guard. Git for Windows runs hooks with its own sh, so the installed hooks call the .sh scripts.
Set-Location (git rev-parse --show-toplevel)
& sh scripts/install-hooks.sh
