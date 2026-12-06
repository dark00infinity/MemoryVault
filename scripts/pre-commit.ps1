# Refuses a commit unless scripts\verify.ps1 (or verify.sh) passed on exactly the code being committed.
# Same job as pre-commit.sh.
Set-Location (git rev-parse --show-toplevel)
$stamp = git rev-parse --git-path verified-tree
$now = (& sh scripts/tree-fingerprint.sh).Trim()
if (-not (Test-Path $stamp)) {
    [Console]::Error.WriteLine("pre-commit: the checks have not been run. Stage your change, then run scripts\verify.ps1 (or scripts/verify.sh).")
    exit 1
}
if ((Get-Content -Raw $stamp).Trim() -ne $now) {
    [Console]::Error.WriteLine("pre-commit: the code changed since the checks passed. Run scripts\verify.ps1 again.")
    exit 1
}
exit 0
