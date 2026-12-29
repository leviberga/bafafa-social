# Testes de carga locais

Esta suíte usa o dataset gerado pelo perfil `seed` e mede a estratégia atual
**pull**. Não há baseline preenchido: `results/environment.md` e
`results/baseline-pull.md` são modelos para resultados reais.

## Pré-requisitos e segurança

- Windows com Docker Desktop ativo, JDK 21+, Node.js e k6 instalado; opcionalmente,
  use a imagem `grafana/k6:1.2.3`.
- Execute **somente na própria máquina**. `BASE_URL` aceita exclusivamente
  `localhost`, `127.0.0.1` ou `[::1]`, sem caminhos, credenciais ou redirecionamentos.
  O script fixa `localhost` em `127.0.0.1`.
- Use bancos **descartáveis e isolados**. Escritas, likes e reposts alteram o
  dataset; execuções sucessivas podem encontrar cache e dados diferentes. O reset
  do seed **recusa** apagar interações e posts não marcados criados pela carga.
  Para comparar execuções, restaure previamente uma cópia consistente dos bancos
  e do Redis ou recrie um ambiente descartável e regenere o seed. Não apague
  volumes que possam conter dados importantes.
- `data/users.json` é gerado localmente, é ignorado pelo Git e contém **tokens**.
  Não compartilhe o arquivo. Tokens expiram em 24 horas; dados já existentes com
  menos de 450 ou 1.500 seguidos precisam ser regenerados com o seed atualizado.

## Preparação no PowerShell

Na raiz do repositório, com as ferramentas acima disponíveis:

```powershell
.\mvnw.cmd "-DskipTests" package
docker compose --profile observability up -d
$env:MANAGEMENT_SERVER_ADDRESS = "0.0.0.0"
java -Xms1g -Xmx1g -jar target\bafafa-0.0.1-SNAPSHOT.jar --spring.profiles.active=seed,loadtest
```

O exemplo fixa heap inicial e máximo em 1 GiB; escolha e registre o mesmo valor
para todas as execuções. A abertura de gestão para todas as interfaces é necessária
para a raspagem em Docker: **nunca exponha 8081 publicamente** e restrinja-a por
firewall. Aguarde a linha `Seed:` e a criação de `loadtest\data\users.json`.
O seed verifica os endereços dos bancos e recusa `prod` e conexões não locais.

Se já houver seed e não houver dados externos que impeçam o reset, acrescente
`--bafafa.seed.reset=true` ao comando da primeira inicialização. A opção remove
somente os dados marcados pelo seed; em caso de recusa, restaure um ambiente
isolado em vez de apagar registros manualmente. A configuração padrão cria 5.000
usuários e 20 posts por usuário. O instante de referência é salvo no banco;
`--bafafa.seed.reference-time=2026-06-01T12:00:00Z` pode fixá-lo explicitamente.
Veja o README principal para senha local e demais opções.

Após o seed, pare a aplicação com `Ctrl+C` e inicie o **mesmo jar**, agora sem o
perfil de geração:

```powershell
java -Xms1g -Xmx1g -jar target\bafafa-0.0.1-SNAPSHOT.jar --spring.profiles.active=loadtest
```

Em outro terminal, confirme `http://localhost:8080/actuator/health`, Grafana em
`http://localhost:3000` (`admin`/`admin`) e o alvo Prometheus em
`http://localhost:9090/targets`. A porta 8081 só deve ficar acessível na rede local
necessária à coleta.

## Executar

Execute cada cenário separadamente, a partir da raiz. Troque o sufixo do arquivo
para cada execução, sem sobrescrever resultados:

```powershell
k6 run -e BASE_URL=http://127.0.0.1:8080 -e WORKLOAD=home --summary-export loadtest/results/home-1.json loadtest/k6/run.js
node loadtest/report/report.js loadtest/results/home-1.json loadtest/results/home-1-report.md
```

Substitua `home` por `profile`, `write`, `interaction` ou `mixed`. Repita três
vezes para cada cenário e condição. Os JSONs e relatórios locais são ignorados pelo
Git; preencha os modelos em `results/` somente com resultados efetivamente obtidos.

No Docker Desktop para Windows, a opção `--network host` exige que **host networking**
esteja habilitado nas configurações do Docker Desktop. Ela permite que o `localhost`
do container alcance apenas o host local para esta execução:

```powershell
docker run --rm --network host -v "${PWD}:/work" -w /work grafana/k6:1.2.3 run -e BASE_URL=http://127.0.0.1:8080 -e WORKLOAD=home --summary-export loadtest/results/home-1.json loadtest/k6/run.js
```

Sem host networking, execute o k6 nativamente no Windows. Não use
`host.docker.internal`, túnel, proxy ou endereço remoto como alternativa.

Parâmetros opcionais são passados com `-e NOME=valor`:

| Nome | Padrão | Significado |
|---|---:|---|
| `RATE` | 5 | Chegadas/s na fase estável e início da rampa |
| `STEADY_SECONDS` | 180 | Duração da carga estável |
| `STEP_SECONDS` | 60 | Duração de cada uma das três rampas |
| `PREALLOCATED_VUS` | 50 | VUs pré-alocados por executor |
| `MAX_VUS` | 500 | Teto de VUs por executor |
| `RANDOM_SEED` | 42 | Semente de seleção por VU |

Esses valores são **configuração de execução**, não metas ou resultados. Defina
taxas adequadas à máquina e aumente-as entre ensaios até observar saturação; a
rampa não garante saturação por si só. O escalonamento concorrente pode variar
entre execuções mesmo com a mesma semente.

## Comparativo entre pull, push e hybrid

O seed precisa ter as coortes exatas de 10, 50, 200, 500, 1.000 e 2.000 contas seguidas;
regenere-o se `users.json` for anterior a elas. Com o compose no ar, o jar empacotado e
**nenhuma aplicação rodando**:

```powershell
.\loadtest\run-comparison.ps1 -Heap 1g -Rate 5 -Runs 3
```

Em Linux/macOS: `RUNS=3 ./loadtest/run-comparison.sh`. Para cada estratégia o script
executa **`FLUSHDB` no Redis do compose**, inicia o jar, pré-aquece os ZSETs
(push/hybrid, propriedade `bafafa.timeline.prewarm-file`, só no perfil `loadtest`), roda
`curve`, `home` e `write` (cada um com seu aquecimento) e salva summaries, métricas e
estatísticas do Redis em `results/<data>-<estrategia>/`.

- A curva (`k6/scenarios/curve.js`) mede a primeira página, uma coorte por vez, na mesma
  taxa de chegada (`CURVE_SECONDS`, padrão 60).
- O custo da escrita é o `POST /posts` do cenário `write` mais o fan-out assíncrono.
- O `write` acumula posts, então a ordem das estratégias pode favorecer a primeira. Alterne
  `-Strategies` entre rodadas ou restaure os bancos.
- O Redis tem 128 MB: confira evicções e fallbacks no relatório. `-RedisMaxMemory 512mb`
  muda o limite em execução (vale até recriar o container); registre o valor usado.

O relatório (`comparativo.md`, `.csv` e `p95-por-seguidos.svg`) é gerado ao final ou com:

```powershell
node loadtest\report\compare.js <saida> <dir-pull> <dir-push> <dir-hybrid>
```

## Modelo e interpretação

Um aquecimento de um minuto usa `ramping-arrival-rate`; depois de até 30 segundos
para concluir iterações em andamento, a fase estável usa `constant-arrival-rate`.
Após outra janela de conclusão de 30 segundos, três rampas lineares sobem de
`RATE` para 2×, 3× e 4× `RATE`, respectivamente, usando `ramping-arrival-rate`.
Até 30 segundos adicionais permitem concluir transações iniciadas. Iterações que
excederem essa janela podem ser interrompidas. Fases e janelas estão separadas para
o aquecimento não contaminar as medições.

Cada iteração representa uma **transação**; a taxa configurada é de transações
iniciadas/s, não de requisições HTTP. `home` escolhe igualmente entre usuários com
até 50, 450–550 e pelo menos 1.500 seguidos e consulta de 1 a 3 páginas conforme
os cursores disponíveis. `profile` lê uma timeline de perfil; `write` cria um
post; `interaction` consulta explorar para obter um post real e então escolhe like
ou repost. `mixed` sorteia 50% home, 35% perfil, 10% interação e 5% postagem:
85% leituras em termos de transações escolhidas. A busca auxiliar de post na
interação também gera tráfego de leitura. As escolhas são probabilísticas, logo
proporções observadas em amostras finitas variam.

As Trends e as requisições de home têm tag `follow_bucket` (`small`, `medium`,
`large`). Os percentis do relatório são durações **totais das transações**, inclusive
paginação ou busca auxiliar; a linha `mixed` por faixa corresponde somente às
transações home do cenário misto. Taxa de erro é a proporção de transações
concluídas com resposta inesperada ou inválida. A vazão é o número de transações
concluídas dividido pela duração programada da respectiva fase; a execução inteira
do k6 inclui pausas e aquecimento, por isso o `rate` global do summary não é usado.
O único threshold é `http_req_failed{phase:measured} < 1%`, incluindo requisições
auxiliares mas excluindo aquecimento. Não há threshold de latência.

Confira `dropped_iterations` no console do k6 e a diferença entre iniciadas e
concluídas em cada linha do relatório. Descartes por falta de VUs e transações
interrompidas não entram nos percentis: resultados nessas condições exigem análise
e não provam que a taxa oferecida foi alcançada.

## Checklist de medição

1. Registre CPU, RAM, limites Docker, sistema, JDK, heap, versão do k6, commit,
   configuração e contagens do dataset na [ficha](results/environment.md).
2. Use a mesma máquina e configuração, sem tarefas pesadas concorrentes; confirme
   CPU/RAM disponíveis, estado dos bancos e raspagem de métricas.
3. Restaure a mesma condição inicial, regenere tokens válidos quando necessário e
   registre se caches estavam frios ou quentes. Use os mesmos parâmetros e workload.
4. Execute três vezes, preserve os três summaries, anote descartes e interrupções,
   e registre em [baseline-pull.md](results/baseline-pull.md) cada resultado e a
   mediana de cada coluna. Para mediana de p95, use a mediana dos três valores p95,
   não uma fusão sem amostras originais.

Para validar o gerador de relatório sem fazer carga:

```powershell
node --test loadtest\report\report.test.js
```
