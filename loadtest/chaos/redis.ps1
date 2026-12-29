# (a) Derruba o Redis durante a carga.
param([int]$Rate = 5, [int]$BeforeSeconds = 60, [int]$DownSeconds = 60, [int]$AfterSeconds = 120,
    [ValidateSet('pull', 'push', 'hybrid')][string]$Strategy = 'hybrid')
. "$PSScriptRoot\common.ps1"
Initialize-Scenario 'redis'
try {
    Start-App @("--bafafa.timeline.strategy=$Strategy")
    Write-Event "inicial: $(Get-Verification)"
    Start-Load ($BeforeSeconds + $DownSeconds + $AfterSeconds) $Rate
    Start-Sleep -Seconds $BeforeSeconds
    Invoke-Compose stop redis
    try { Start-Sleep -Seconds $DownSeconds } finally { Invoke-Compose start redis }
    Wait-Load
    Wait-Drain
} finally {
    Complete-Scenario
}
