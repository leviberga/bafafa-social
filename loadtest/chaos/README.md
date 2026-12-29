# Roteiro de falhas

Carga leve (padrão 5 req/s) com uma falha provocada, observada no Grafana. Somente ambiente local.
Os cenários **criam posts, curtidas e reposts** no banco.

## Preparação

```powershell
.\mvnw.cmd -DskipTests package
$env:MANAGEMENT_SERVER_ADDRESS = "0.0.0.0"   # para o Prometheus alcançar a porta 8081
docker compose --profile observability up -d
```

É preciso ter o k6 no PATH, o seed gerado há menos de 24 h e **nenhuma aplicação rodando**
(o script inicia e encerra a própria). Grafana em http://localhost:3000 (`admin`/`admin`),
dashboard "Bafafá", intervalo "Last 15 minutes".

Cada script grava `loadtest/results/chaos-<cenário>-<data>/`: `events.log` (horários das ações e
verificações), `k6-*.json` e os logs. A verificação (`verify.js`, somente leitura) imprime
`divergentes`, `pending` e `dead`. Compare o estado **final com o inicial**: o banco pode já ter
divergências antes do teste.

## (a) Redis fora

```powershell
.\loadtest\chaos\redis.ps1            # -Strategy pull|push|hybrid -DownSeconds 60
```

Esperado pelo desenho (confirme): rate limit e cache falham abertos; em push/hybrid o feed usa o
banco; as mensagens de fan-out são retentadas.

Observe: **Erros HTTP 4xx e 5xx**, **Latência HTTP por rota** (o timeout do Redis é 1 s),
**Fallback do feed por motivo** (`error` durante a queda), **Taxa de acerto do cache**,
**Outbox backlog/lag** e **Pool Hikari**. O `/actuator/health` fica `DOWN` enquanto o Redis está fora.

Uma queda de cerca de 2 min ou mais esgota as 8 tentativas e leva mensagens a `DEAD`; trate-as como
descrito no README principal ("Reconciliação e mensagens DEAD").

## (b) Relay desligado

```powershell
.\loadtest\chaos\relay.ps1            # -OffSeconds 120
```

Desligar e religar exige reiniciar a aplicação (`bafafa.outbox.relay-enabled`), então há uma
interrupção da carga entre as duas fases.

Observe: **Outbox backlog** e **Outbox lag** crescendo e depois drenando; **Requisições por rota**.
No final, `pending=0` e `divergentes` igual ao inicial indicam convergência.

## (c) Aplicação morta no meio das escritas

```powershell
.\loadtest\chaos\kill-app.ps1         # usa Stop-Process -Force
```

Em Linux/macOS o equivalente é `kill -9 <pid>` e reiniciar a aplicação.

Observe: erros no k6 durante a indisponibilidade, **JVM** reiniciando, **Outbox lag** (mensagens
reservadas voltam após 1 min) e o estado final: `pending=0`, `dead` e `divergentes` sem aumento.

## (d) MongoDB reiniciado

```powershell
.\loadtest\chaos\mongo.ps1            # -DownSeconds 10
```

Observe: **Erros HTTP 4xx e 5xx** durante a queda, **Latência HTTP por rota** (o driver espera um
primário por até 30 s), **Outbox backlog/lag** e o estado final. Erros do relay aparecem no log.

## Observado

Preencha somente com o que você mediu. Erro % vem de `http_req_failed` nos `k6-*.json`
(inclui o período normal); o tempo de recuperação vai do religamento até erros e lag voltarem ao normal.

| Cenário | Data / commit | Erro % | Recuperação (s) | `dead` | `divergentes` (inicial → final) | Observações |
|---|---|---|---|---|---|---|
| (a) Redis fora | {{...}} | {{...}} | {{...}} | {{...}} | {{...}} | {{...}} |
| (b) Relay desligado | {{...}} | {{...}} | {{...}} | {{...}} | {{...}} | {{...}} |
| (c) Aplicação morta | {{...}} | {{...}} | {{...}} | {{...}} | {{...}} | {{...}} |
| (d) MongoDB reiniciado | {{...}} | {{...}} | {{...}} | {{...}} | {{...}} | {{...}} |
