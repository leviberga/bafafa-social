# Bafafá

[![CI](https://github.com/leviberga/bafafa-social/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/leviberga/bafafa-social/actions/workflows/ci.yml)

Rede social brasileira no estilo microblog, construída como projeto de estudo e portfólio: um **monolito modular** em Java com Spring Boot, com fronteiras claras entre módulos desde o primeiro dia e decisões documentadas, para que cada parte possa evoluir (ou ser extraída para um serviço) com base em medição.

> **Status:** em desenvolvimento. O backend cobre autenticação, perfis, busca de pessoas, sugestões, posts com respostas, curtidas, reposts, grafo de seguidores e feed (timeline), com rate limiting, cache e entrega confiável de eventos (outbox). O front-end está em [bafafa-web](https://github.com/leviberga/bafafa-web).
## Por que existe

Dois objetivos: aprender e exercitar arquitetura de backend num problema real e conhecido (feed, grafo social, cache, filas, consistência entre armazenamentos), e ter um bom projeto de portfólio. Há também uma motivação de fundo: com o tema de soberania digital em alta, vale ter alternativas nacionais de redes sociais, sujeitas à legislação brasileira.

## Stack

| Camada | Tecnologia |
|---|---|
| Linguagem | Java 21 |
| Framework | Spring Boot 4 (Web MVC, Security, Validation, Actuator, Scheduling) |
| Modularização | Spring Modulith |
| Dados relacionais | PostgreSQL 17, Spring Data JPA, Flyway |
| Documentos | MongoDB 8 (replica set de um nó, para transações), Spring Data MongoDB |
| Cache e rate limiting | Redis 7 (script Lua) |
| Autenticação | JWT (HS256, via OAuth2 Resource Server do Spring Security) + refresh token opaco |
| Testes | JUnit, MockMvc, Testcontainers, Awaitility |
| Ambiente local | Docker Compose |

## Arquitetura

Um único deployável, dividido em módulos que só conversam por APIs públicas e eventos. As fronteiras são **verificadas por teste** (`ModularityTests`), então uma dependência indevida quebra o build.

```mermaid
flowchart LR
    post --> identity
    post --> ratelimit
    post --> outbox
    engagement --> post
    engagement --> ratelimit
    engagement --> outbox
    social["graph"] --> identity
    social --> profile
    social --> ratelimit
    profile --> identity
    timeline --> social
    timeline --> post
    timeline --> profile
    timeline --> engagement
    timeline --> identity
    discovery --> profile
    discovery --> social
    discovery --> ratelimit
    identity -. AccountRegistered .-> profile
    post -. PostReposted / RepostRemoved .-> engagement
```

| Módulo | Responsabilidade | Armazenamento |
|---|---|---|
| `identity` | Contas, login, JWT, refresh tokens | PostgreSQL (schema `identity`) |
| `profile` | Perfil público (nome de exibição, bio), criado por evento | PostgreSQL (schema `profile`) |
| `post` | Posts, respostas e reposts; paginação por cursor; cache de leitura | MongoDB (`posts`) e Redis |
| `engagement` | Curtidas e contadores de curtidas e reposts | MongoDB (`likes`, `post_stats`, `processed_events`) |
| `graph` | Seguir e deixar de seguir | MongoDB (`follows`) |
| `timeline` | Feeds hidratados (home, explorar e perfil); compõe os demais módulos | não tem armazenamento próprio |
| `discovery` | Busca de pessoas e sugestões de perfis para seguir | não tem armazenamento próprio |
| `ratelimit` | Limitação de taxa por usuário, ação e IP | Redis |
| `outbox` | Outbox transacional e transações do MongoDB | MongoDB (`outbox_messages`) |

Regras de convivência:

- O pacote raiz de cada módulo é a sua **API pública**; qualquer subpacote (`domain`, `application`, `infra`, `web`) é interno.
- As dependências permitidas são declaradas em cada `package-info.java` (`allowedDependencies`).
- Efeitos colaterais entre módulos passam por **eventos de domínio**, nunca por chamadas diretas.
- Não há chaves estrangeiras nem joins entre módulos: cada um é dono do seu armazenamento e referencia os outros por ID.

Estrutura de cada módulo (versão leve de arquitetura hexagonal, com pureza só onde compensa):

```
<modulo>
├── package-info.java      // dependências permitidas
├── <API pública>          // interfaces, eventos e exceções expostas
├── domain                 // entidades e repositórios
├── application            // casos de uso
├── infra                  // segurança, JWT, Redis, configuração
└── web                    // controllers, DTOs, tratamento de erros
```

## Decisões de arquitetura

**Monolito modular em vez de microsserviços.** Microsserviços resolvem problemas de escala de times e custam caro em deploy, consistência distribuída e observabilidade. Com fronteiras verificadas e comunicação por eventos, extrair um módulo depois (provavelmente a timeline e as notificações) é uma decisão baseada em medição.

**Persistência poliglota.** Dados relacionais e transacionais (contas, tokens, perfis) ficam no PostgreSQL; posts, curtidas e o grafo social são documentos no MongoDB. Como não existe transação entre os dois bancos, a consistência entre módulos é feita por eventos, com o outbox abaixo.

**Autenticação.**
- *Access token*: JWT curto (15 min), com `sub` e expiração, sem dados sensíveis.
- *Refresh token*: valor aleatório opaco (não é JWT); no banco guardamos apenas o **hash SHA-256**. Chega ao cliente em cookie `HttpOnly`, `SameSite=Strict`, restrito ao caminho de autenticação.
- *Rotação*: cada uso do refresh o revoga e emite um novo. A revogação é um `UPDATE ... WHERE revoked_at IS NULL`, atômico no banco; se duas requisições disputarem o mesmo token, só uma vence.
- *Detecção de reuso*: apresentar um refresh já usado revoga a **família inteira** de tokens da sessão.
- *Login*: a resposta de erro é idêntica para conta inexistente e senha errada, e um hash falso é verificado quando a conta não existe, para não vazar a informação pelo tempo de resposta.
- Senhas com BCrypt.

**`@handle` no `identity`, perfil por evento.** O handle é único e identifica a conta, então vive em `identity`. Ao cadastrar, `identity` publica `AccountRegistered` e `profile` cria o perfil de forma assíncrona e idempotente (`@ApplicationModuleListener`, com o registro de publicação de eventos do Modulith no PostgreSQL). A dependência vai numa direção só (`profile → identity`).

**Posts.**
- Uma coleção só, com `type` (`POST`, `REPLY` ou `REPOST`), `parentId` e `rootId`. Reply de reply e busca de reply funcionam sem código duplicado.
- `_id` é um `ObjectId`, ordenável por tempo: a paginação é **por cursor** (`_id < cursor`), nunca por offset.
- Índices: `(authorId, _id desc)` para listar posts de um autor, `(type, _id desc)` para explorar posts recentes, `(parentId, _id)` para abrir as respostas de um post e um índice único parcial `(authorId, repostOfId)` para os reposts.
- Apagar é *soft delete* (`deletedAt`): a estrutura das conversas se mantém e as consultas ignoram o que foi apagado.
- Contadores ficam fora do documento, para não invalidar o cache a cada interação.

**Reposts.** Um repost é um documento `REPOST` na mesma coleção, apontando para o original (`repostOfId`); assim aparece no mesmo fluxo ordenado dos posts do autor. Há no máximo um repost por usuário por original (índice único parcial), as operações são idempotentes e desfazer apaga o ponteiro de fato. Reposts não recebem respostas, curtidas nem outros reposts: quem interage usa o original.

**Curtidas.** A relação (post, usuário) fica numa coleção própria com índice único, que é a fonte da verdade; as operações são idempotentes. A curtida e o evento correspondente são gravados na mesma transação (outbox, abaixo), e o contador é atualizado de forma assíncrona.

**Outbox transacional.** Curtidas e reposts gravam a mudança e o evento **na mesma transação do MongoDB** (replica set de um nó). Um relay agendado reserva cada mensagem de forma atômica e a entrega aos consumidores, com retentativa exponencial e *dead-letter* após 8 tentativas. A entrega é *at-least-once*, então os consumidores são idempotentes: o registro do evento processado e o ajuste do contador acontecem na mesma transação, e os incrementos comutam (+1 e -1 sem limite em zero), de modo que a ordem de entrega não importa. Consequência assumida: os contadores são **eventualmente consistentes**, com defasagem típica de cerca de meio segundo. Dois detalhes que valem registro: atualizar o contador dentro da transação do usuário criaria um ponto de contenção nos posts populares, e um erro dentro de uma transação do Mongo (inclusive chave duplicada) a aborta, então o tratamento de duplicidade fica fora dela, com retentativa para erros transitórios.

**Grafo social.** Seguir é uma aresta `(followerId, followeeId)` com índice único, no MongoDB, com as mesmas garantias de idempotência das curtidas e um limite de 2.000 contas seguidas por usuário (que também limita o custo do feed). As listas de seguidores e seguindo são ordenadas pelo `_id` da relação, com índices em `(followeeId, _id desc)` e `(followerId, _id desc)`, e perfis hidratados em lote. Os totais de seguidores e seguindo são obtidos por contagem; quando isso pesar, podem virar contadores mantidos por eventos, como os de curtidas.

**Busca e sugestões de pessoas.** O perfil guarda uma cópia do handle recebida no evento de cadastro, sem joins entre módulos em tempo de consulta. O PostgreSQL normaliza caixa e acentos com `unaccent` e usa índices trigram para buscar handle ou nome, priorizando handle exato, prefixo e similaridade do nome; e-mails não participam da busca. As sugestões agregam seguidores no MongoDB, excluem o próprio usuário e quem ele já segue e completam com perfis recentes. O estado de seguimento é consultado em lote. Perfis novos só aparecem após o processamento assíncrono do cadastro.

**Timeline (feed).** Estratégia de *fan-out on read*: ao abrir o feed, buscamos os posts e reposts de quem o usuário segue (mais os próprios), do mais novo ao mais antigo, com paginação por cursor, apoiados no índice `(authorId, _id)`. A resposta já vem **hidratada** (autor, contadores e estado do usuário) por consultas em lote, sem N+1, para que o front não precise de várias chamadas; reposts mostram o original e somem do feed se ele for apagado, e respostas ficam fora do feed. É deliberadamente simples e sempre consistente (apagar ou deixar de seguir vale na hora); o plano é medir com k6 e então evoluir para *fan-out on write*, ou um modelo híbrido, com números de antes e depois.

**Rate limiting.** Token bucket com recarga contínua, implementado em **script Lua no Redis**, o que o torna atômico e compartilhável entre várias instâncias da aplicação. A chave é por usuário e por ação, o relógio usado é o do próprio Redis (sem *clock skew*) e as chaves expiram sozinhas. Ao exceder o limite, a resposta é `429` com `Retry-After`. Limites por usuário: 10 posts, 30 respostas, 30 reposts, 60 curtidas e 60 ações de seguir, todos por minuto. Se o Redis estiver indisponível, o limiter deixa passar (*fail-open*) e registra um aviso: para ações do dia a dia, disponibilidade pesa mais que rigor.

**Limite por IP em login e cadastro.** Três baldes configuráveis (`bafafa.auth.rate-limit.*`): cadastro por IP, login por IP e login por conta. O de IP freia varredura de muitas contas; o de conta freia força bruta contra um alvo, mesmo vinda de vários IPs. Trade-offs assumidos: o limite por conta conta toda tentativa, então permite "trancar" o login de alguém por até um minuto, e IPs compartilhados dividem o balde de cadastro. Atrás de proxy, é preciso `server.forward-headers-strategy: native` para enxergar o IP real.

**Cache de leitura de posts.** Cache-aside no Redis (`post:v1:{id}`, TTL de 10 minutos com variação de ±10% contra avalanche de expiração). Só leituras populam o cache, então ficam quentes apenas os posts realmente lidos; apagar um post invalida a chave. Decisões de autorização leem sempre do banco, e falhas do Redis caem para o Mongo. O contador `bafafa.post.cache` (`hit`, `miss`, `error`) permite medir a taxa de acerto. Listagens não são cacheadas.

**CORS.** Configurável por `bafafa.cors.allowed-origins` (padrão `http://localhost:5173`, o Vite), com credenciais habilitadas para o cookie de refresh.

## API

Todas as rotas ficam sob `/api/v1`. Erros seguem o formato `ProblemDetail` (RFC 9457).

| Método | Rota | Acesso | Descrição |
|---|---|---|---|
| POST | `/auth/register` | público | Cria conta (e-mail, senha, handle, nome de exibição) |
| POST | `/auth/login` | público | Devolve o access token e define o cookie de refresh |
| POST | `/auth/refresh` | cookie | Troca o refresh por um novo par de tokens |
| POST | `/auth/logout` | cookie | Revoga a sessão e limpa o cookie |
| GET | `/auth/me` | autenticado | Conta autenticada |
| GET | `/profiles/{handle}` | público | Perfil público |
| GET | `/profiles/me` | autenticado | Meu perfil |
| PUT | `/profiles/me` | autenticado | Edita nome de exibição e bio |
| PUT | `/profiles/{handle}/follow` | autenticado | Segue um perfil (idempotente) |
| DELETE | `/profiles/{handle}/follow` | autenticado | Deixa de seguir (idempotente) |
| GET | `/profiles/{handle}/follow-stats` | público | Seguidores, seguindo e se o usuário já segue |
| GET | `/profiles/{handle}/followers` | público (token opcional) | Seguidores recentes, hidratados e paginados por `cursor`; `limit` padrão 20, máximo 50 |
| GET | `/profiles/{handle}/following` | público (token opcional) | Perfis seguidos recentemente, hidratados e paginados por `cursor`; `limit` padrão 20, máximo 50 |
| POST | `/posts` | autenticado | Cria um post (até 280 caracteres) |
| GET | `/posts/{id}` | público | Lê um post |
| DELETE | `/posts/{id}` | autenticado (autor) | Apaga o próprio post |
| POST | `/posts/{id}/replies` | autenticado | Responde a um post |
| GET | `/posts/{id}/replies` | público | Respostas diretas, paginadas por `cursor` e `limit` |
| GET | `/posts?author={handle}` | público | Posts de um autor, do mais novo ao mais antigo, paginados |
| PUT | `/posts/{id}/like` | autenticado | Curte (idempotente) |
| DELETE | `/posts/{id}/like` | autenticado | Descurte (idempotente) |
| PUT | `/posts/{id}/repost` | autenticado | Reposta; devolve sempre o mesmo repost |
| DELETE | `/posts/{id}/repost` | autenticado | Desfaz o repost |
| GET | `/posts/{id}/engagement` | público | Curtidas, reposts e se o usuário curtiu ou repostou |
| GET | `/timeline/home` | autenticado | Feed de quem sigo e meus posts, hidratado e paginado |
| GET | `/timeline/explore` | público (token opcional) | Posts recentes de todos, hidratados, sem respostas ou reposts; `cursor` por ID e `limit` padrão 20, máximo 50 |
| GET | `/timeline/users/{handle}` | público | Posts e reposts de um perfil, hidratados e paginados |
| GET | `/discovery/people?q={texto}&limit=10` | público (token opcional) | Busca de pessoas por handle ou nome; mínimo de 2 caracteres, máximo de 20 resultados |
| GET | `/discovery/suggestions?limit=5` | autenticado | Sugestões por seguidores, completadas por perfis recentes; máximo de 20 resultados |

## Como rodar

Requisitos: JDK 21 ou superior e Docker (Docker Desktop no Windows) em execução.

```bash
./mvnw spring-boot:run        # no Windows: mvnw.cmd spring-boot:run
```

O `compose.yaml` sobe PostgreSQL, MongoDB (como replica set de um nó, requisito das transações) e Redis automaticamente (Spring Boot Docker Compose) e configura as conexões. A API fica em `http://localhost:8080`.

Configuração relevante:

| Propriedade / variável | Descrição |
|---|---|
| `JWT_SECRET` | Segredo de assinatura do JWT, com no mínimo 32 bytes. O valor padrão serve **apenas para desenvolvimento**; em produção, defina a variável de ambiente. |
| `bafafa.auth.access-token-ttl` | Validade do access token (padrão `15m`) |
| `bafafa.auth.refresh-token-ttl` | Validade do refresh token (padrão `30d`) |
| `bafafa.auth.refresh-cookie-secure` | `false` em desenvolvimento local (http); deve ser `true` em produção (https) |
| `bafafa.auth.rate-limit.*` | Limites de cadastro por IP, login por IP e login por conta (`capacity` e `period`) |
| `bafafa.discovery.rate-limit.*` | Limites compartilhados entre busca e sugestões, por IP visitante ou usuário autenticado (`capacity` e `period`) |
| `bafafa.post.cache.ttl` | Validade do cache de posts (padrão `10m`) |
| `bafafa.outbox.*` | Tentativas máximas, atraso base de retentativa, reserva e tamanho do lote do relay |
| `bafafa.cors.allowed-origins` | Origens permitidas pelo CORS (padrão `http://localhost:5173`) |

Problemas comuns no ambiente local:

- **Porta 27017 ocupada**: se houver um MongoDB instalado no Windows como serviço, ele atende antes do container e, por não ser um replica set, as transações falham (`Transaction numbers are only allowed on a replica set member`). Pare o serviço.
- **`There are already Docker Compose services running, skipping startup`**: o Spring Boot só sobe os containers quando nenhum serviço do compose está rodando. Se só parte deles estiver de pé, rode `docker compose down` (sem `-v`, que apagaria os dados) e deixe a aplicação subir o conjunto.

## Estratégia de timeline

`bafafa.timeline.strategy` (padrão `pull`) escolhe como o feed home é montado:

- `pull`: consulta, a cada leitura, os posts das contas seguidas.
- `push`: cada post ou repost é copiado, via outbox, para o ZSET `timeline:v1:{accountId}`
  do autor e de todos os seguidores (até 800 itens, TTL de 7 dias).
- `hybrid`: igual a `push`, mas contas com mais de `bafafa.timeline.celebrity-threshold`
  seguidores (padrão 1000) não são copiadas; os posts delas são consultados na leitura.

Em `push` e `hybrid` o feed ? **eventualmente consistente**: um post novo, ou o backfill
dos 50 itens mais recentes de quem acabou de ser seguido, costuma aparecer em até 1 s
(mais se o Redis ou o relay do outbox estiverem com falha). Se o ZSET não existir, estiver
incompleto ou o Redis falhar, a resposta vem do banco e o ZSET é reconstruído em segundo
plano (métrica `bafafa.timeline.fallback`). A chave `timeline:v1:{accountId}:ready` marca
os feeds completos. Uma conta que deixa de ser celebridade não tem os posts antigos
copiados de volta até o feed ser reconstruído. Ao trocar de estratégia, apague as chaves
`timeline:*`.

## Reconciliação e mensagens DEAD

`likeCount` e `repostCount` são atualizados por eventos. Um job (desligado por padrão) confere
`post_stats` contra `likes` e os reposts:

| Propriedade | Padrão | Efeito |
|---|---|---|
| `bafafa.reconciliation.cron` | `-` (desligado) | ex.: `0 */15 * * * *` liga a cada 15 min |
| `bafafa.reconciliation.dry-run` | `true` | só registra no log e conta; `false` corrige |
| `bafafa.reconciliation.quiet-period` | `10m` | ignora contadores ajustados há menos tempo |
| `bafafa.reconciliation.batch-size` | `500` | documentos por lote |

Só corrige a diferença repetida em duas execuções seguidas. Métricas:
`bafafa.reconciliation.checked`, `.diverged` e `.fixed`.
**Atenção:** antes de `dry-run=false`, confira se o outbox não tem backlog nem DEAD antigos: um
evento entregue depois da correção é somado de novo (uma execução posterior corrige).

Situação do outbox (somente leitura, porta de gestão):

```powershell
curl.exe http://127.0.0.1:8081/actuator/outbox
```

Reenfileirar as mensagens DEAD (depois de resolver a causa; o processo encerra sozinho e a
aplicação em execução entrega as mensagens):

```powershell
java -jar target\bafafa-0.0.1-SNAPSHOT.jar --bafafa.outbox.requeue-dead=true --server.port=0 --management.server.port=-1
```

## Desempenho

Comportamento sob falhas: [roteiro e scripts](loadtest/chaos/README.md).

> As medições são feitas em uma máquina local e não representam produção.
> Ambiente: {{modelo}}, {{núcleos}} núcleos, {{RAM}} de RAM, Docker com {{CPUs e memória}}.

| Métrica | pull | push | hybrid |
|---|---|---|---|
| p95 do feed, 500 seguidos (ms) | {{...}} | {{...}} | {{...}} |
| p95 do feed, 2.000 seguidos (ms) | {{...}} | {{...}} | {{...}} |
| p95 de POST /posts (ms) | {{...}} | {{...}} | {{...}} |

Como reproduzir em [loadtest/README.md](loadtest/README.md); decisão registrada no
[ADR 0001](docs/adr/0001-estrategia-de-timeline.md).

## Observabilidade

Por padrão a gestão escuta somente em `127.0.0.1:8081`, com `health`, `prometheus` e `outbox` (somente leitura).
Para o Prometheus em Docker alcançar a aplicação executada no host, inicie a aplicação
em desenvolvimento com `MANAGEMENT_SERVER_ADDRESS=0.0.0.0` e suba:

```shell
docker compose --profile observability up -d
```

No PowerShell, defina `$env:MANAGEMENT_SERVER_ADDRESS = "0.0.0.0"` antes de iniciar
a aplicação. A abertura em todas as interfaces é apenas para desenvolvimento:
**nunca publique a porta 8081 em ambiente público**; restrinja-a por firewall e rede.

- Métricas: http://localhost:8081/actuator/prometheus
- Saúde: http://localhost:8081/actuator/health
- Prometheus: http://localhost:9090
- Grafana: http://localhost:3000 — usuário `admin`, senha `admin` (locais).

O dashboard provisionado **Bafafá** aparece no Grafana. As credenciais e configurações
acima são destinadas exclusivamente ao desenvolvimento local.

## Dados para teste de carga

O gerador é restrito aos perfis `seed,loadtest`, recusa o perfil `prod` e exige
PostgreSQL, MongoDB e Redis standalone em `localhost`. Use bancos locais de desenvolvimento isolados
e mantenha outras instâncias da aplicação paradas durante a geração ou o reset.
O perfil `loadtest` sozinho aumenta os limites de taxa e o TTL dos access tokens
para 24 horas; ele também é incompatível com `prod`.

Com Docker em execução, para gerar o dataset padrão:

```shell
./mvnw spring-boot:run "-Dspring-boot.run.profiles=seed,loadtest"
```

No Windows, use `.\mvnw.cmd` no lugar de `./mvnw`. A aplicação permanece em execução
após a geração. Para recriar os dados, pare-a e execute:

```shell
./mvnw spring-boot:run "-Dspring-boot.run.profiles=seed,loadtest" "-Dspring-boot.run.arguments=--bafafa.seed.reset=true"
```

O reset remove apenas documentos marcados e contas/perfis registrados pelo próprio
seed; ele é recusado se houver interações externas ou refresh tokens associados
às contas geradas. Um handle ou ID já ocupado por dados externos causa erro em vez
de sobrescrita. Não execute contra um banco de produção, mesmo que esteja local.

Por padrão são 5.000 contas, 20 posts por conta e semente `42`. Ajuste com
`bafafa.seed.users`, `bafafa.seed.posts-per-user` e `bafafa.seed.random-seed`.
O instante de referência é registrado na primeira execução e reutilizado no reset;
`bafafa.seed.reference-time` permite fixá-lo explicitamente, em UTC, por exemplo
`2026-06-01T12:00:00Z`. Com a mesma configuração e referência, o dataset lógico é
reproduzível; o salt BCrypt e os horários dos tokens são novos em cada execução.

A senha compartilhada local padrão é `senha-seed-local-123`; substitua-a pela
variável `BAFAFA_SEED_PASSWORD`. O arquivo gerado `loadtest/data/users.json`,
ignorado pelo Git, contém handles, IDs, tokens válidos por 24 horas e quantidades de
contas seguidas. **Trate-o como credencial**, não o compartilhe nem o use fora do
ambiente local. A saída do gerador informa contagens de usuários, posts, follows,
curtidas e reposts, além dos percentis p50/p95/p99 e máximo de seguidores.

## Testes

```bash
./mvnw test
```

O GitHub Actions executa a mesma suíte com Java 21 em pushes e pull requests para `main`; o Docker do runner é usado pelo Testcontainers.

Os testes de integração usam **Testcontainers** com PostgreSQL, MongoDB (como replica set) e Redis reais (nada de bancos em memória), então o Docker precisa estar rodando. Eles sobem o Flyway do zero e deixam o Hibernate validar o schema, o que também garante que as migrações funcionam. A estratégia:

- `ModularityTests`: valida as fronteiras entre módulos.
- Testes unitários: composição e paginação da timeline, backoff e dead-letter do relay e raízes de respostas em `Post.reply`.
- Autenticação: cadastro, login, `/me`, senha errada, e-mail duplicado, rotação e **reuso do refresh token revogando a sessão**, logout, e os limites por IP e por conta.
- Perfil: o perfil nasce do evento de cadastro e pode ser editado.
- Posts: criação, respostas em thread com a mesma raiz, paginação por cursor, exclusão apenas pelo autor, ids e cursores inválidos, cache de leitura (o dado some do banco e a API continua respondendo) e rate limit por usuário e por ação.
- Curtidas e reposts: idempotência, contadores corretos (eventualmente consistentes, verificados com Awaitility), regras de elegibilidade e **testes de concorrência** (várias requisições simultâneas contam uma vez por usuário).
- Outbox: entrega, rollback sem rastro, retentativa e dead-letter.
- Grafo e timeline: seguir e deixar de seguir, ordenação e paginação do feed, exclusão de respostas e de desconhecidos, hidratação dos contadores, reposts que mostram o original e somem se ele for apagado.
- Discovery: normalização e ranking de busca, seguimento em lote, sugestões, backfill do handle e limites por IP e usuário.
- Rate limiter: capacidade, rejeição com `Retry-After`, chaves independentes e recarga de tokens ao longo do tempo.

Uma configuração compartilhada de containers (`TestcontainersConfiguration`) permite reaproveitar os mesmos containers e o mesmo contexto Spring entre as classes de teste.

## Roadmap

- [x] `identity`: cadastro, login, refresh com rotação e detecção de reuso, logout
- [x] `profile`: perfil criado por evento, leitura pública e edição
- [x] `post`: posts, respostas, paginação por cursor, exclusão lógica
- [x] `ratelimit`: token bucket em Lua no Redis, aplicado a posts e respostas
- [x] Limite por IP em login e cadastro (configurável)
- [x] Cache de leitura de posts mais lidos no Redis
- [x] Curtidas e reposts, com contadores fora do documento do post
- [x] *Outbox* transacional no MongoDB, com consumidores idempotentes
- [x] Grafo de seguidores
- [x] Timeline por leitura (*fan-out on read*), hidratada e paginada por cursor
- [ ] Front-end em React (Vite + TypeScript)
- [ ] Reconciliação dos contadores (rede de segurança para mensagens em dead-letter)
- [ ] Observabilidade e testes de carga (k6), com números de antes e depois de cada otimização
- [ ] Timeline por escrita (*fan-out on write*) ou híbrida, comparada com a atual
- [ ] Busca com Elasticsearch, alimentada por eventos
- [ ] Notificações, como novos consumidores do outbox
- [ ] Mídia: armazenamento compatível com S3 (MinIO em desenvolvimento)
- [ ] Moderação básica (denúncias e remoção)
- [ ] Deploy

## Limitações conhecidas

- Os contadores de curtidas e reposts são eventualmente consistentes (cerca de meio segundo). Mensagens que esgotam as tentativas ficam em *dead-letter* até alguém tratá-las, e ainda não há job de reconciliação.
- O relay do outbox funciona melhor com uma instância ativa: com várias, a reserva atômica evita entregas duplicadas na maioria dos casos, mas a ordem entre mensagens não é garantida (os contadores toleram isso; consumidores sensíveis à ordem vão exigir ordenação por agregado).
- Os endpoints de `/posts` ainda devolvem apenas o `authorId`; a versão hidratada (com autor e contadores) está nos endpoints de `/timeline`.
- No feed, um mesmo post pode aparecer duas vezes (o original e o repost de alguém que você segue), e uma página pode vir com menos itens que o `limit` quando reposts de posts apagados são descartados; o `nextCursor` indica se há mais.
- O feed por leitura tem custo proporcional a quanto o usuário segue (limitado a 2.000 contas); é a primeira candidata a medição e otimização.
- Os totais de seguidores e seguindo usam contagem direta, simples e exata, mas pesada para contas muito grandes.
- A configuração de segurança está centralizada no módulo `identity` e já conhece caminhos de outros módulos. Quando houver mais módulos, o ideal é movê-la para um módulo compartilhado.
- Após o logout, o access token continua válido até expirar (no máximo 15 minutos), uma característica de JWT sem estado e o motivo de ele ser curto.
- Entre apagar no Mongo e invalidar o Redis existe uma janela de milissegundos em que uma leitura pode ver a cópia antiga.

## Licença

A definir.