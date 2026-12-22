'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const { report } = require('./report.js');

const fixture = JSON.parse(fs.readFileSync(path.join(__dirname, 'fixtures', 'summary.json'), 'utf8'));

test('reporta percentis, erros e throughput por faixa sem usar o rate global', () => {
  const markdown = report(fixture);
  assert.match(markdown, /\| Estável \| home \| small \| 18\.00 \| 23\.40 \| 23\.88 \| 0\.200 \| 3 \| 2 \| 50\.00 \|/);
  assert.doesNotMatch(markdown, /3863/);
  assert.match(markdown, /Aquecimento excluído/);
});

test('rejeita resumo incompleto em vez de fabricar números', () => {
  assert.throws(() => report({ metrics: {} }), /Nenhuma métrica/);
  const broken = structuredClone(fixture);
  delete broken.metrics.lt_steady_home_small_errors;
  assert.throws(() => report(broken), /Métrica ausente/);
});

test('ordena rampas e não soma amostras entre faixas', () => {
  const data = structuredClone(fixture);
  for (const suffix of ['duration', 'errors', 'completed', 'started']) {
    data.metrics[`lt_ramp2_home_medium_${suffix}`] = data.metrics[`lt_steady_home_small_${suffix}`];
  }
  data.metrics.lt_ramp2_window_seconds = { value: 20 };
  const text = report(data);
  assert.ok(text.indexOf('Estável') < text.indexOf('Rampa 2'));
  assert.match(text, /\| Rampa 2 \| home \| medium \| 18\.00 \| 23\.40 \| 23\.88 \| 0\.100 \| 3 \| 2 \| 50\.00 \|/);
});

test('exibe transações sem conclusão sem inventar percentis ou taxa de erro', () => {
  const data = structuredClone(fixture);
  delete data.metrics.lt_steady_home_small_completed;
  delete data.metrics.lt_steady_home_small_duration;
  delete data.metrics.lt_steady_home_small_errors;
  assert.match(report(data), /\| Estável \| home \| small \| — \| — \| — \| 0\.000 \| 3 \| 0 \| — \|/);
});
