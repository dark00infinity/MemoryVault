# Refuses a commit message that carries a Co-Authored-By trailer. Same job as commit-msg.sh.
# Usage (by git): commit-msg.ps1 <path to the message file>
param([Parameter(Mandatory = $true)][string]$MessageFile)
if (Select-String -Path $MessageFile -Pattern '^\s*co-authored-by:' -CaseSensitive:$false -Quiet) {
    [Console]::Error.WriteLine("commit-msg: remove the Co-Authored-By line; this project's commits carry no co-author trailer.")
    exit 1
}
exit 0
