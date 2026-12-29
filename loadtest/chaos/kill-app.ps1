# (c) Mata a aplicação (Stop-Process -Force) no meio das escritas e sobe de novo.
param([int]$Rate = 5, [int]$BeforeSeconds = 45, [int]$DownSeconds = 10, [int]$AfterSeconds = 60)
. "$PSScriptRoot\common.ps1"
Initialize-Scenario 'kill'
try {
    Start-App
    Write-Event "inicial: $(Get-Verification)"
    # A carga continua enquanto a aplicação reinicia; a sobra cobre o tempo de subida.
    Start-Load ($BeforeSeconds + $DownSeconds + $AfterSeconds) $Rate 'writes'
    Start-Sleep -Seconds $BeforeSeconds
    Stop-App
    Write-Event "aplicação morta: $(Get-Verification)"
    Start-Sleep -Seconds $DownSeconds
    Start-App
    Wait-Load
    # Mensagens reservadas pelo processo morto só voltam à fila quando a reserva (1 min) vence.
    Wait-Drain
} finally {
    Complete-Scenario
}
