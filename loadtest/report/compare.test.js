'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const { collect, markdown, csv, svg } = require('./compare.js');

// Summaries sintéticos: os valores só servem para conferir os cálculos.
function fixture(t) {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), 'compare-'));
  t.after(() => fs.rmSync(root, { recursive: true, force: true }));
  const dir = path.join(root, '2026-01-01-push');
  fs.mkdirSync(dir);
  const save = (file, content) => fs.writeFileSync(path.join(dir, file), content);
  [10, 30, 20].forEach((p95, i) => save(`curve-${i + 1}.json`, JSON.stringify({ metrics: {
    lt_curve_10_completed: { count: 5 },
    lt_curve_10_duration: { 'p(50)': 1, 'p(95)': p95, 'p(99)': 40 },
    lt_curve_10_errors: { value: 0 },
  } })));
  save('write-1.json', JSON.stringify({ metrics: {
    lt_steady_write_duration: { 'p(50)': 2, 'p(95)': 3, 'p(99)': 4 },
    dropped_iterations: { count: 7 },
  } }));
  save('metrics-write-1-before.prom', 'bafafa_timeline_fanout_seconds_count{kind="post"} 1.0\n'
    + 'bafafa_timeline_fanout_seconds_sum{kind="post"} 1.0\n'
    + 'bafafa_timeline_fanout_recipients_sum{kind="post"} 10.0\n');
  save('metrics-write-1-after.prom', 'bafafa_timeline_fanout_seconds_count{kind="post"} 3.0\n'
    + 'bafafa_timeline_fanout_seconds_sum{kind="post"} 1.5\n'
    + 'bafafa_timeline_fanout_recipients_sum{kind="post"} 30.0\n');
  save('redis-curve-1-before.txt', '# Stats\nevicted_keys:2\n');
  save('redis-curve-1-after.txt', '# Stats\nevicted_keys:9\n');
  return dir;
}

test('usa a mediana das execuções e calcula o custo do fan-out', t => {
  const data = collect([fixture(t)]);
  assert.equal(data.push.rows[0].p95, 20);
  assert.equal(data.push.write.fanoutMs, 250);
  assert.equal(data.push.write.recipients, 10);
  assert.equal(data.push.health.evicted, 7);
  const text = markdown(data);
  assert.match(text, /\| push \| 10 \| 3 \| 1\.00 \| 20\.00 \| 40\.00 \| 0\.00 \|/);
  assert.match(text, /\| push \| 2000 \| 0 \| — \| — \| — \| — \|/);
  assert.match(csv(data), /push,10,3,1,20,40,0/);
  assert.match(svg(data), /<polyline/);
});

test('recusa diretórios sem estratégia em vez de adivinhar', () => {
  assert.throws(() => collect([os.tmpdir()]), /sufixo de estratégia/);
});
