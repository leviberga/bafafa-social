'use strict';

const fs = require('node:fs');
const path = require('node:path');

const STRATEGIES = ['pull', 'push', 'hybrid'];
const COHORTS = [10, 50, 200, 500, 1000, 2000];
const COLORS = { pull: '#d9480f', push: '#1971c2', hybrid: '#2f9e44' };
const PERCENTILES = ['p(50)', 'p(95)', 'p(99)'];

function median(values) {
  const sorted = values.filter(v => typeof v === 'number' && Number.isFinite(v)).sort((a, b) => a - b);
  if (!sorted.length) return null;
  const mid = Math.floor(sorted.length / 2);
  return sorted.length % 2 ? sorted[mid] : (sorted[mid - 1] + sorted[mid]) / 2;
}

function runs(dir, workload) {
  const pattern = new RegExp(`^${workload}-(\\d+)\\.json$`);
  return fs.readdirSync(dir).filter(file => pattern.test(file)).sort().map(file => {
    const summary = JSON.parse(fs.readFileSync(path.join(dir, file), 'utf8'));
    return { run: Number(file.match(pattern)[1]), metrics: summary.metrics || {} };
  });
}

function read(metrics, name, key) {
  const metric = metrics[name];
  const data = metric && (metric.values || metric);
  return data ? data[key] : undefined;
}

// Soma as linhas de um contador (texto do Prometheus ou INFO do Redis); nulo se ausente.
function sample(file, name) {
  if (!fs.existsSync(file)) return null;
  const pattern = new RegExp(`^${name}(?:\\{[^}]*\\} |[ :])(\\S+)`);
  const values = fs.readFileSync(file, 'utf8').split(/\r?\n/)
    .map(line => line.match(pattern)).filter(Boolean).map(match => Number(match[1]));
  return values.length ? values.reduce((a, b) => a + b, 0) : null;
}

function delta(dir, workload, run, name, source = 'metrics') {
  const file = moment => path.join(dir, `${source}-${workload}-${run}-${moment}.${source === 'metrics' ? 'prom' : 'txt'}`);
  const after = sample(file('after'), name);
  // Contador do Micrometer só aparece depois do primeiro incremento, então ausente antes = 0.
  return after === null ? null : after - (sample(file('before'), name) || 0);
}

function collect(dirs) {
  const data = {};
  for (const dir of dirs) {
    const match = path.basename(path.resolve(dir)).match(/-(pull|push|hybrid)$/);
    if (!match) throw new Error(`Diretório sem sufixo de estratégia (-pull, -push ou -hybrid): ${dir}`);
    const strategy = match[1];
    if (data[strategy]) throw new Error(`Estratégia repetida: ${strategy}`);
    const curve = runs(dir, 'curve');
    const write = runs(dir, 'write');
    if (!curve.length && !write.length) throw new Error(`Nenhum summary de curve ou write em ${dir}`);

    const rows = COHORTS.map(cohort => {
      const measured = curve.filter(r => read(r.metrics, `lt_curve_${cohort}_completed`, 'count') > 0);
      const [p50, p95, p99] = PERCENTILES.map(p =>
        median(measured.map(r => read(r.metrics, `lt_curve_${cohort}_duration`, p))));
      return {
        cohort, runs: measured.length, p50, p95, p99,
        errors: median(measured.map(r => read(r.metrics, `lt_curve_${cohort}_errors`, 'value') * 100)),
      };
    });

    const [p50, p95, p99] = PERCENTILES.map(p =>
      median(write.map(r => read(r.metrics, 'lt_steady_write_duration', p))));
    const fanout = write.map(r => {
      const count = delta(dir, 'write', r.run, 'bafafa_timeline_fanout_seconds_count');
      return count ? {
        ms: delta(dir, 'write', r.run, 'bafafa_timeline_fanout_seconds_sum') * 1000 / count,
        recipients: delta(dir, 'write', r.run, 'bafafa_timeline_fanout_recipients_sum') / count,
      } : {};
    });

    data[strategy] = {
      rows,
      write: {
        runs: write.length, p50, p95, p99,
        fanoutMs: median(fanout.map(f => f.ms)), recipients: median(fanout.map(f => f.recipients)),
      },
      health: {
        fallbacks: median(curve.map(r => delta(dir, 'curve', r.run, 'bafafa_timeline_fallback_total'))),
        evicted: median(curve.map(r => delta(dir, 'curve', r.run, 'evicted_keys', 'redis'))),
        dropped: [...curve, ...write].reduce((n, r) => n + (read(r.metrics, 'dropped_iterations', 'count') || 0), 0),
      },
    };
  }
  return data;
}

const format = value => (value === null || value === undefined ? '—' : value.toFixed(2));

function markdown(data) {
  const present = STRATEGIES.filter(s => data[s]);
  const lines = ['# Comparativo de estratégias de timeline', '',
    'Mediana entre execuções de cada percentil. `—` significa sem dados.', '',
    '## Leitura: primeira página do feed por contas seguidas', '',
    '| Estratégia | Seguindo | Execuções | p50 (ms) | p95 (ms) | p99 (ms) | Erros (%) |',
    '|---|---:|---:|---:|---:|---:|---:|'];
  for (const s of present) {
    for (const r of data[s].rows) {
      lines.push(`| ${s} | ${r.cohort} | ${r.runs} | ${format(r.p50)} | ${format(r.p95)} | ${format(r.p99)} | ${format(r.errors)} |`);
    }
  }
  lines.push('', '## Escrita: POST /posts (fase estável)', '',
    '| Estratégia | Execuções | p50 (ms) | p95 (ms) | p99 (ms) | Fan-out médio (ms) | Destinatários médios |',
    '|---|---:|---:|---:|---:|---:|---:|');
  for (const s of present) {
    const w = data[s].write;
    lines.push(`| ${s} | ${w.runs} | ${format(w.p50)} | ${format(w.p95)} | ${format(w.p99)} | ${format(w.fanoutMs)} | ${format(w.recipients)} |`);
  }
  lines.push('', '## Validade das medições', '',
    '| Estratégia | Fallbacks na curva (mediana) | Chaves evictadas na curva (mediana) | Iterações descartadas (total) |',
    '|---|---:|---:|---:|');
  for (const s of present) {
    const h = data[s].health;
    lines.push(`| ${s} | ${format(h.fallbacks)} | ${format(h.evicted)} | ${h.dropped} |`);
  }
  lines.push('', 'Fallbacks ou evicções em push/hybrid indicam que parte das leituras veio do banco;',
    'descartes indicam que a taxa oferecida não foi atingida.', '');
  return lines.join('\n');
}

function csv(data) {
  const lines = ['strategy,following,runs,p50_ms,p95_ms,p99_ms,error_pct'];
  for (const s of STRATEGIES.filter(x => data[x])) {
    for (const r of data[s].rows) {
      lines.push([s, r.cohort, r.runs, r.p50, r.p95, r.p99, r.errors].map(v => v ?? '').join(','));
    }
  }
  return `${lines.join('\n')}\n`;
}

// Eixo X categórico (uma posição por coorte); eixo Y linear a partir de zero.
function svg(data) {
  const present = STRATEGIES.filter(s => data[s] && data[s].rows.some(r => r.p95 !== null));
  if (!present.length) return null;
  const max = Math.max(...present.flatMap(s => data[s].rows.map(r => r.p95 || 0))) || 1;
  const x = i => 70 + i * 110;
  const y = v => 340 - (v / max) * 290;
  const out = ['<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 700 400" font-family="sans-serif" font-size="12">',
    '<rect width="700" height="400" fill="#fff"/>',
    '<text x="350" y="20" text-anchor="middle" font-size="15">p95 da primeira página do feed (ms) × contas seguidas</text>',
    '<path d="M70 50V340H620" fill="none" stroke="#333"/>'];
  for (let i = 0; i <= 4; i++) {
    const v = (max * i) / 4;
    out.push(`<path d="M70 ${y(v)}H620" stroke="#ddd"/>`,
      `<text x="62" y="${y(v) + 4}" text-anchor="end">${v.toFixed(1)}</text>`);
  }
  COHORTS.forEach((c, i) => out.push(`<text x="${x(i)}" y="358" text-anchor="middle">${c}</text>`));
  present.forEach((s, n) => {
    const points = data[s].rows.map((r, i) => (r.p95 === null ? null : [x(i), y(r.p95)])).filter(Boolean);
    out.push(`<polyline points="${points.join(' ')}" fill="none" stroke="${COLORS[s]}" stroke-width="2"/>`);
    points.forEach(([px, py]) => out.push(`<circle cx="${px}" cy="${py}" r="3" fill="${COLORS[s]}"/>`));
    out.push(`<text x="${250 + n * 90}" y="385" fill="${COLORS[s]}">● ${s}</text>`);
  });
  out.push('</svg>');
  return out.join('\n');
}

if (require.main === module) {
  try {
    const [output, ...dirs] = process.argv.slice(2);
    if (!output || !dirs.length) {
      throw new Error('Uso: node loadtest/report/compare.js <saida> <dir-pull> [<dir-push>] [<dir-hybrid>]');
    }
    const data = collect(dirs);
    fs.mkdirSync(output, { recursive: true });
    fs.writeFileSync(path.join(output, 'comparativo.md'), markdown(data));
    fs.writeFileSync(path.join(output, 'comparativo.csv'), csv(data));
    const chart = svg(data);
    if (chart) fs.writeFileSync(path.join(output, 'p95-por-seguidos.svg'), chart);
    else console.warn('Sem summaries de curve: gráfico não gerado');
  } catch (error) {
    console.error(error.message);
    process.exitCode = 1;
  }
}

module.exports = { collect, markdown, csv, svg };
