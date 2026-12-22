'use strict';

const fs = require('node:fs');

const ROW = /^lt_(steady|ramp[123])_(home|profile|write|interaction|mixed)(?:_(small|medium|large))?_started$/;
const phaseNames = { steady: 'Estável', ramp1: 'Rampa 1', ramp2: 'Rampa 2', ramp3: 'Rampa 3' };

function value(metric, key, name) {
  const data = metric && (metric.values || metric);
  const result = data && data[key];
  if (typeof result !== 'number' || !Number.isFinite(result)) {
    throw new Error(`Métrica ausente ou inválida: ${name}.${key}`);
  }
  return result;
}

function report(summary) {
  if (!summary || typeof summary.metrics !== 'object' || summary.metrics === null) {
    throw new Error('Summary inválido: objeto metrics ausente');
  }
  const metrics = summary.metrics;
  const rows = [];
  for (const [name, metric] of Object.entries(metrics)) {
    const match = name.match(ROW);
    if (!match) continue;
    const [, phase, scenario, bucket] = match;
    const prefix = name.slice(0, -'_started'.length);
    const started = value(metric, 'count', name);
    const completed = metrics[`${prefix}_completed`]
      ? value(metrics[`${prefix}_completed`], 'count', `${prefix}_completed`) : 0;
    const duration = metrics[`${prefix}_duration`];
    const errorRate = completed ? value(metrics[`${prefix}_errors`], 'value', `${prefix}_errors`) : null;
    const seconds = value(metrics[`lt_${phase}_window_seconds`], 'value', `lt_${phase}_window_seconds`);
    if (seconds <= 0 || completed < 0 || started < completed
        || (errorRate !== null && (errorRate < 0 || errorRate > 1))) {
      throw new Error(`Dados inválidos para ${prefix}`);
    }
    rows.push({
      phase, scenario, bucket: bucket || 'todas',
      p50: completed ? value(duration, 'p(50)', `${prefix}_duration`) : null,
      p95: completed ? value(duration, 'p(95)', `${prefix}_duration`) : null,
      p99: completed ? value(duration, 'p(99)', `${prefix}_duration`) : null, throughput: completed / seconds,
      count: completed, started, errorRate,
    });
  }
  if (!rows.length) throw new Error('Nenhuma métrica medida encontrada; verifique se a fase estável foi executada');
  const order = ['steady', 'ramp1', 'ramp2', 'ramp3'];
  rows.sort((a, b) => order.indexOf(a.phase) - order.indexOf(b.phase)
    || a.scenario.localeCompare(b.scenario) || a.bucket.localeCompare(b.bucket));
  const lines = [
    '# Relatório k6',
    '',
    'Aquecimento excluído. Latência e erros por transação; throughput = transações concluídas / duração programada da fase.',
    'As linhas por faixa são subconjuntos, não devem ser somadas à linha geral. Em `mixed`, as faixas abrangem somente home.',
    '',
    '| Fase | Cenário | Seguindo | p50 (ms) | p95 (ms) | p99 (ms) | Transações/s | Iniciadas | Concluídas | Erros (%) |',
    '|---|---|---|---:|---:|---:|---:|---:|---:|---:|',
    ...rows.map(r => `| ${phaseNames[r.phase]} | ${r.scenario} | ${r.bucket} | ${format(r.p50)} | ${format(r.p95)} | ${format(r.p99)} | ${r.throughput.toFixed(3)} | ${r.started} | ${r.count} | ${format(r.errorRate === null ? null : r.errorRate * 100)} |`),
    '',
  ];
  if (metrics.dropped_iterations) {
    const dropped = value(metrics.dropped_iterations, 'count', 'dropped_iterations');
    lines.push(`Iterações descartadas pelo k6 (execução inteira, inclusive aquecimento): ${dropped}.`);
    lines.push('Se houver descartes ou interrupções, a taxa oferecida pode não ter sido atingida; não interprete os percentis isoladamente.');
  } else {
    lines.push('O summary não contém dropped_iterations; confira o console do k6 para descartes ou interrupções.');
  }
  lines.push('Transações iniciadas e não concluídas não entram nos percentis nem na taxa de erros; investigue a diferença.',
    'O limiar http_req_failed exclui o aquecimento, mas inclui requisições auxiliares.', '');
  return lines.join('\n');
}

function format(number) {
  return number === null ? '—' : number.toFixed(2);
}

if (require.main === module) {
  try {
    if (process.argv.length !== 4) throw new Error('Uso: node loadtest/report/report.js <summary.json> <relatorio.md>');
    const input = JSON.parse(fs.readFileSync(process.argv[2], 'utf8'));
    fs.writeFileSync(process.argv[3], report(input), 'utf8');
  } catch (error) {
    console.error(error.message);
    process.exitCode = 1;
  }
}

module.exports = { report };
