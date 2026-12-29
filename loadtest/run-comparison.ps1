<#
.SYNOPSIS
Mede pull, push e hybrid em sequência, somente em localhost.
.DESCRIPTION
ATENÇÃO: executa FLUSHDB no Redis do compose antes de cada estratégia e cria posts no banco (cenário write).
Pré-requisitos: jar empacotado, compose no ar, seed gerado e nenhuma aplicação nas portas 8080/8081.
#>
param(
    [string[]]$Strategies = @('pull', 'push', 'hybrid'),
    [string[]]$Workloads = @('curve', 'home', 'write'),
    [int]$Runs = 3,
    [string]$Heap = '1g',
    [int]$Rate = 5,
    [int]$StartupTimeoutSeconds = 900,
    [string]$RedisMaxMemory = '',
    [switch]$UseDockerK6
)
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root

$jar = Get-ChildItem target -Filter '*.jar' -ErrorAction SilentlyContinue | Select-Object -First 1
if (-not $jar) { throw 'Jar não encontrado; rode .\mvnw.cmd -DskipTests package' }
if (-not (Test-Path loadtest\data\users.json)) { throw 'loadtest\data\users.json não encontrado; gere o seed' }
if ((Get-Item loadtest\data\users.json).LastWriteTime -lt (Get-Date).AddHours(-23)) {
    throw 'Os tokens do users.json expiram em 24h; regenere o seed'
}
if (-not $UseDockerK6 -and -not (Get-Command k6 -ErrorAction SilentlyContinue)) {
    throw 'k6 não encontrado; instale-o ou use -UseDockerK6 (exige host networking no Docker Desktop)'
}

function Test-Health {
    try { (Invoke-RestMethod http://127.0.0.1:8080/actuator/health -TimeoutSec 5).status -eq 'UP' } catch { $false }
}

function Invoke-Redis {
    $output = & docker compose exec -T redis redis-cli @args
    if ($LASTEXITCODE -ne 0) { throw "redis-cli falhou: $args" }
    $output
}

function Save-Snapshot($dir, $name) {
    (Invoke-WebRequest http://127.0.0.1:8081/actuator/prometheus -UseBasicParsing).Content |
        Set-Content -Encoding ascii (Join-Path $dir "metrics-$name.prom")
    Invoke-Redis info stats | Set-Content -Encoding ascii (Join-Path $dir "redis-$name.txt")
}

function Invoke-K6($workload, $summary) {
    $script = 'loadtest/k6/run.js'
    $k6Workload = $workload
    if ($workload -eq 'curve') { $script = 'loadtest/k6/scenarios/curve.js'; $k6Workload = 'home' }
    $arguments = @('run', '-e', 'BASE_URL=http://127.0.0.1:8080', '-e', "WORKLOAD=$k6Workload",
        '-e', "RATE=$Rate", '--summary-export', $summary, $script)
    if ($UseDockerK6) {
        & docker run --rm --network host -v "${root}:/work" -w /work grafana/k6:1.2.3 @arguments
    } else {
        & k6 @arguments
    }
    # 99 = threshold de erro violado: o summary é válido e o erro aparece no relatório.
    if ($LASTEXITCODE -ne 0 -and $LASTEXITCODE -ne 99) { throw "k6 falhou ($LASTEXITCODE) em $workload" }
}

if (Test-Health) { throw 'Já existe uma aplicação na porta 8080; pare-a antes de medir' }
$stamp = Get-Date -Format 'yyyyMMdd-HHmm'
$directories = @()
foreach ($strategy in $Strategies) {
    $relative = "loadtest/results/$stamp-$strategy"
    New-Item -ItemType Directory -Force $relative | Out-Null
    $directories += $relative

    Invoke-Redis flushdb | Out-Null
    if ($RedisMaxMemory) { Invoke-Redis config set maxmemory $RedisMaxMemory | Out-Null }
    Invoke-Redis config get maxmemory | Set-Content -Encoding ascii "$relative/redis-maxmemory.txt"

    $arguments = @("-Xms$Heap", "-Xmx$Heap", '-jar', "target\$($jar.Name)", '--spring.profiles.active=loadtest',
        "--bafafa.timeline.strategy=$strategy")
    if ($strategy -ne 'pull') { $arguments += '--bafafa.timeline.prewarm-file=loadtest/data/users.json' }
    $log = "$relative/app.log"
    $app = Start-Process java -ArgumentList $arguments -WorkingDirectory $root -PassThru -NoNewWindow `
        -RedirectStandardOutput $log -RedirectStandardError "$relative/app.err.log"
    try {
        $deadline = (Get-Date).AddSeconds($StartupTimeoutSeconds)
        while ($true) {
            if ($app.HasExited) { throw "A aplicação encerrou; veja $log" }
            $warm = $strategy -eq 'pull' -or (Select-String -Path $log -Pattern 'aquecimento conclu' -Quiet)
            if ($warm -and (Test-Health)) { break }
            if ((Get-Date) -gt $deadline) { throw "Tempo esgotado aguardando a aplicação; veja $log" }
            Start-Sleep -Seconds 2
        }
        foreach ($workload in $Workloads) {
            foreach ($run in 1..$Runs) {
                Save-Snapshot $relative "$workload-$run-before"
                Invoke-K6 $workload "$relative/$workload-$run.json"
                Start-Sleep -Seconds 15  # deixa o outbox drenar antes do retrato final
                Save-Snapshot $relative "$workload-$run-after"
            }
        }
    } finally {
        if (-not $app.HasExited) { Stop-Process -Id $app.Id -Force; $app.WaitForExit() }
    }
}
& node loadtest/report/compare.js "loadtest/results/$stamp-comparativo" @directories
if ($LASTEXITCODE -ne 0) { throw 'Falha ao gerar o comparativo' }
Write-Host "Comparativo em loadtest/results/$stamp-comparativo"
