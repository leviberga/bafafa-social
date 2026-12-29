# ADR 0001 — Estratégia de timeline

- Status: proposta (decisão pendente das medições)
- Data da decisão: {{data}}

## Contexto

O feed home junta os posts e reposts das contas seguidas (até 2.000) e da própria conta.
O uso esperado é dominado por leitura e a popularidade das contas tem cauda longa.

## Alternativas

1. **pull** (fan-out na leitura): consulta `authorId $in` no MongoDB a cada leitura.
2. **push** (fan-out na escrita): o outbox copia cada item para o ZSET de cada seguidor no Redis.
3. **hybrid**: push, exceto para contas acima de `celebrity-threshold` seguidores, lidas por consulta.

## Critérios

- p95/p99 da primeira página do feed em função das contas seguidas.
- Latência de `POST /posts` e custo assíncrono do fan-out.
- Memória do Redis, evicções e taxa de fallback.
- Consistência (atraso até o item aparecer) e complexidade operacional.

## Resultados

Medidos com `loadtest/run-comparison`; somente números de execuções reais.

| Critério | pull | push | hybrid |
|---|---|---|---|
| p95 do feed, 10 seguidos (ms) | {{...}} | {{...}} | {{...}} |
| p95 do feed, 500 seguidos (ms) | {{...}} | {{...}} | {{...}} |
| p95 do feed, 2.000 seguidos (ms) | {{...}} | {{...}} | {{...}} |
| p95 de POST /posts (ms) | {{...}} | {{...}} | {{...}} |
| Fan-out médio (ms) / destinatários | não se aplica | {{...}} | {{...}} |
| Evicções / fallbacks | não se aplica | {{...}} | {{...}} |

Ambiente: {{modelo da máquina, CPU/núcleos, RAM, recursos do Docker, JDK, heap, dataset, commit}}

## Decisão

{{estratégia escolhida e justificativa}}

## Consequências

Valem independentemente dos números:

- **pull** não duplica dados e é imediatamente consistente; o custo de leitura depende das contas seguidas.
- **push** lê de um ZSET, mas escreve proporcionalmente aos seguidores, ocupa memória no Redis,
  é eventualmente consistente e precisa de fallback e reconstrução.
- **hybrid** limita o custo de escrita das contas populares, à custa de dois caminhos de leitura.
- Em push e hybrid, uma indisponibilidade longa do Redis pode levar mensagens do outbox a `DEAD`.
