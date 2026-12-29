# (b) Desliga o relay do outbox e religa. A propriedade exige reiniciar a aplicação, o que interrompe a carga.
param([int]$Rate = 5, [int]$OffSeconds = 120, [int]$AfterSeconds = 60)
. "$PSScriptRoot\common.ps1"
Initialize-Scenario 'relay'
try {
    Start-App @('--bafafa.outbox.relay-enabled=false')
    Write-Event "inicial: $(Get-Verification)"
    Start-Load $OffSeconds $Rate 'writes'
    Wait-Load
    Write-Event "com o relay desligado: $(Get-Verification)"
    Stop-App
    Write-Event 'religando o relay'
    Start-App
    Start-Load $AfterSeconds $Rate 'writes'
    Wait-Load
    Wait-Drain
} finally {
    Complete-Scenario
}
