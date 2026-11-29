# Runs the four checks the commit guard needs and, only if all pass, records the tree they passed on.
# Same job as verify.sh. Needs JDK 17 (JDK 25 breaks Robolectric).
#
# Usage:  git add -A; scripts\verify.ps1; git commit -m "..."
$ErrorActionPreference = 'Stop'
Set-Location (git rev-parse --show-toplevel)

$java = (& java -version 2>&1 | Select-Object -First 1) -as [string]
if ($java -match 'version "(\d+)') {
    if ([int]$Matches[1] -gt 21) { Write-Error "verify: java $($Matches[1]) found; use JDK 17 (set JAVA_HOME). Robolectric fails on newer JDKs."; exit 1 }
}

$stamp = git rev-parse --git-path verified-tree
Remove-Item -Force -ErrorAction SilentlyContinue $stamp
& .\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleDebugAndroidTest --console=plain
if ($LASTEXITCODE -ne 0) { Write-Error "verify: a check failed; no commit is allowed until all four pass."; exit 1 }
# The fingerprint comes from the same sh script as in verify.sh, so both agree byte for byte.
$print = (& sh scripts/tree-fingerprint.sh).Trim()
[System.IO.File]::WriteAllText((Join-Path (Get-Location) $stamp), "$print`n")
Write-Host "verify: all four tasks passed; recorded $print"
