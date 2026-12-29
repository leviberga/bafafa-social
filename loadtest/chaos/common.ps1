# Funções compartilhadas pelos cenários de falha. Somente localhost.
$ErrorActionPreference = 'Stop'
$script:Root = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
Set-Location $script:Root

function Initialize-Scenario($name) {
    $script:Jar = Get-ChildItem target -Filter '*.jar' -ErrorAction SilentlyContinue | Select-Object -First 1
    if (-not $script:Jar) { throw 'Jar não encontrado; rode .\mvnw.cmd -DskipTests package' }
    if (-not (Test-Path loadtest\data\users.json)) { throw 'loadtest\data\users.json não encontrado; gere o seed' }
    if (-not (Get-Command k6 -ErrorAction SilentlyContinue)) { throw 'k6 não encontrado no PATH' }
    if (Test-Health) { throw 'Já existe uma aplicação na porta 8080; o script inicia a própria' }
    $script:Out = "loadtest/results/chaos-$name-$(Get-Date -Format 'yyyyMMdd-HHmm')"
    New-Item -ItemType Directory -Force $script:Out | Out-Null
    $script:App = $null
    $script:Load = $null
    $script:Starts = 0
}

function Write-Event($text) {
    $line = "$(Get-Date -Format 'HH:mm:ss') $text"
    Write-Host $line
    Add-Content -Encoding utf8 "$script:Out/events.log" $line
}

function Test-Health {
    try { (Invoke-RestMethod http://127.0.0.1:8080/actuator/health -TimeoutSec 3).status -eq 'UP' } catch { $false }
}

function Start-App([string[]]$extra = @()) {
    $script:Starts++
    $arguments = @('-Xms1g', '-Xmx1g', '-jar', "target\$($script:Jar.Name)",
        '--spring.profiles.active=loadtest') + $extra
    $script:App = Start-Process java -ArgumentList $arguments -PassThru -NoNewWindow `
        -RedirectStandardOutput "$script:Out/app-$($script:Starts).log" `
        -RedirectStandardError "$script:Out/app-$($script:Starts).err.log"
    $deadline = (Get-Date).AddMinutes(5)
    while (-not (Test-Health)) {
        if ($script:App.HasExited) { throw "A aplicação encerrou; veja $script:Out" }
        if ((Get-Date) -gt $deadline) { throw "Tempo esgotado aguardando a aplicação; veja $script:Out" }
        Start-Sleep -Seconds 2
    }
    Write-Event "aplicação pronta $($extra -join ' ')"
}

function Stop-App {
    if ($script:App -and -not $script:App.HasExited) {
        Stop-Process -Id $script:App.Id -Force
        $script:App.WaitForExit()
    }
}

function Start-Load([int]$seconds, [int]$rate, [string]$mode = 'mixed') {
    $arguments = @('run', '-e', 'BASE_URL=http://127.0.0.1:8080', '-e', "RATE=$rate",
        '-e', "STEADY_SECONDS=$seconds", '-e', "MODE=$mode",
        '--summary-export', "$script:Out/k6-$($script:Starts).json", 'loadtest/chaos/load.js')
    $script:Load = Start-Process k6 -ArgumentList $arguments -PassThru -NoNewWindow `
        -RedirectStandardOutput "$script:Out/k6-$($script:Starts).log" `
        -RedirectStandardError "$script:Out/k6-$($script:Starts).err.log"
    Write-Event "carga iniciada: $rate req/s por $seconds s ($mode)"
}

function Wait-Load {
    $script:Load.WaitForExit()
    Write-Event 'carga encerrada'
}

function Invoke-Compose($action, $service) {
    & docker compose $action $service
    if ($LASTEXITCODE -ne 0) { throw "docker compose $action $service falhou" }
    Write-Event "docker compose $action $service"
}

function Get-Verification {
    $output = Get-Content -Raw loadtest\chaos\verify.js |
        & docker compose exec -T mongo mongosh bafafa --quiet
    $match = $output | Select-String 'divergentes=\d+ pending=\d+ dead=\d+' | Select-Object -Last 1
    if (-not $match) { throw 'A verificação no MongoDB falhou' }
    $match.Matches[0].Value
}

# Espera o outbox esvaziar e registra o estado final; a diferença para o inicial é o que importa.
function Wait-Drain([int]$timeoutSeconds = 600) {
    $start = Get-Date
    do {
        $state = Get-Verification
        if ($state -match 'pending=0 ') { break }
        Start-Sleep -Seconds 5
    } while (((Get-Date) - $start).TotalSeconds -lt $timeoutSeconds)
    Write-Event "estado final após $([int]((Get-Date) - $start).TotalSeconds) s de drenagem: $state"
}

function Complete-Scenario {
    if ($script:Load -and -not $script:Load.HasExited) { Stop-Process -Id $script:Load.Id -Force }
    Stop-App
    Write-Host "Registros em $script:Out"
}
