# (d) Para o MongoDB por alguns segundos durante a carga.
param([int]$Rate = 5, [int]$BeforeSeconds = 60, [int]$DownSeconds = 10, [int]$AfterSeconds = 120)
. "$PSScriptRoot\common.ps1"
Initialize-Scenario 'mongo'
try {
    Start-App
    Write-Event "inicial: $(Get-Verification)"
    Start-Load ($BeforeSeconds + $DownSeconds + $AfterSeconds) $Rate
    Start-Sleep -Seconds $BeforeSeconds
    Invoke-Compose stop mongo
    try { Start-Sleep -Seconds $DownSeconds } finally { Invoke-Compose start mongo }
    Wait-Load
    Wait-Drain
} finally {
    Complete-Scenario
}
