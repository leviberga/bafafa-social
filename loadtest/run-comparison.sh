#!/usr/bin/env bash
# Mede pull, push e hybrid em sequência, somente em localhost.
# ATENÇÃO: executa FLUSHDB no Redis do compose e o cenário write cria posts no banco.
# Variáveis: STRATEGIES, WORKLOADS, RUNS, HEAP, RATE, STARTUP_TIMEOUT, REDIS_MAXMEMORY.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."

STRATEGIES=${STRATEGIES:-"pull push hybrid"}
WORKLOADS=${WORKLOADS:-"curve home write"}
RUNS=${RUNS:-3}
HEAP=${HEAP:-1g}
RATE=${RATE:-5}
STARTUP_TIMEOUT=${STARTUP_TIMEOUT:-900}

jar=$(ls target/*.jar 2>/dev/null | head -n1) || true
[[ -n "$jar" ]] || { echo "Jar não encontrado; rode ./mvnw -DskipTests package" >&2; exit 1; }
[[ -f loadtest/data/users.json ]] || { echo "users.json não encontrado; gere o seed" >&2; exit 1; }
[[ -z "$(find loadtest/data/users.json -mmin +1380)" ]] || { echo "Tokens quase expirados; regenere o seed" >&2; exit 1; }
command -v k6 >/dev/null || { echo "k6 não encontrado" >&2; exit 1; }

healthy() { curl -fs -m 5 http://127.0.0.1:8080/actuator/health 2>/dev/null | grep -q '"status":"UP"'; }
redis() { docker compose exec -T redis redis-cli "$@"; }
snapshot() {
  curl -fsS http://127.0.0.1:8081/actuator/prometheus > "$1/metrics-$2.prom"
  redis info stats > "$1/redis-$2.txt"
}

app=""
stop_app() { if [[ -n "$app" ]]; then kill "$app" 2>/dev/null || true; wait "$app" 2>/dev/null || true; app=""; fi; }
trap stop_app EXIT

if healthy; then echo "Já existe uma aplicação na porta 8080; pare-a antes de medir" >&2; exit 1; fi
stamp=$(date +%Y%m%d-%H%M)
directories=()
for strategy in $STRATEGIES; do
  dir="loadtest/results/$stamp-$strategy"
  mkdir -p "$dir"
  directories+=("$dir")

  redis flushdb >/dev/null
  [[ -z "${REDIS_MAXMEMORY:-}" ]] || redis config set maxmemory "$REDIS_MAXMEMORY" >/dev/null
  redis config get maxmemory > "$dir/redis-maxmemory.txt"

  args=("-Xms$HEAP" "-Xmx$HEAP" -jar "$jar" --spring.profiles.active=loadtest "--bafafa.timeline.strategy=$strategy")
  [[ "$strategy" == pull ]] || args+=(--bafafa.timeline.prewarm-file=loadtest/data/users.json)
  java "${args[@]}" > "$dir/app.log" 2>&1 &
  app=$!

  deadline=$((SECONDS + STARTUP_TIMEOUT))
  until { [[ "$strategy" == pull ]] || grep -q 'aquecimento conclu' "$dir/app.log"; } && healthy; do
    kill -0 "$app" 2>/dev/null || { echo "A aplicação encerrou; veja $dir/app.log" >&2; exit 1; }
    (( SECONDS < deadline )) || { echo "Tempo esgotado; veja $dir/app.log" >&2; exit 1; }
    sleep 2
  done

  for workload in $WORKLOADS; do
    for run in $(seq 1 "$RUNS"); do
      script=loadtest/k6/run.js
      k6_workload=$workload
      if [[ "$workload" == curve ]]; then script=loadtest/k6/scenarios/curve.js; k6_workload=home; fi
      snapshot "$dir" "$workload-$run-before"
      status=0
      k6 run -e BASE_URL=http://127.0.0.1:8080 -e "WORKLOAD=$k6_workload" -e "RATE=$RATE" \
        --summary-export "$dir/$workload-$run.json" "$script" || status=$?
      # 99 = threshold de erro violado: o summary é válido e o erro aparece no relatório.
      (( status == 0 || status == 99 )) || { echo "k6 falhou ($status) em $workload" >&2; exit 1; }
      sleep 15
      snapshot "$dir" "$workload-$run-after"
    done
  done
  stop_app
done
node loadtest/report/compare.js "loadtest/results/$stamp-comparativo" "${directories[@]}"
echo "Comparativo em loadtest/results/$stamp-comparativo"
