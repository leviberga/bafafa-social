import { Counter, Gauge, Rate, Trend } from 'k6/metrics';
import execution from 'k6/execution';
import { config } from './config.js';

const metrics = {};
const phases = ['steady', 'ramp1', 'ramp2', 'ramp3'];
const categories = ['home', 'profile', 'write', 'interaction', 'mixed',
  'home_small', 'home_medium', 'home_large', 'mixed_small', 'mixed_medium', 'mixed_large'];

for (const phase of phases) {
  for (const category of categories) {
    const prefix = `lt_${phase}_${category}`;
    metrics[`${phase}_${category}`] = {
      duration: new Trend(`${prefix}_duration`, true),
      errors: new Rate(`${prefix}_errors`),
      started: new Counter(`${prefix}_started`),
      completed: new Counter(`${prefix}_completed`),
    };
  }
}
const windows = Object.fromEntries(phases.map(phase => [phase, new Gauge(`lt_${phase}_window_seconds`)]));

function phaseAt(start) {
  const scenario = execution.scenario.name;
  return scenario === 'ramp'
    ? `ramp${Math.min(3, Math.floor((start - execution.scenario.startTime) / (config.stepSeconds * 1000)) + 1)}`
    : scenario;
}

export function begin(category, start, bucket) {
  const phase = phaseAt(start);
  if (!phases.includes(phase)) return;
  const tags = { workload: category, phase };
  if (bucket) tags.follow_bucket = bucket;
  const key = `${phase}_${category}${bucket ? `_${bucket}` : ''}`;
  metrics[key].started.add(1, tags);
  windows[phase].add(phase === 'steady' ? config.steadySeconds : config.stepSeconds);
}

export function record(category, start, failed, bucket) {
  const phase = phaseAt(start);
  if (!phases.includes(phase)) return;
  const tags = { workload: category, phase };
  if (bucket) tags.follow_bucket = bucket;
  const duration = Date.now() - start;
  const entry = metrics[`${phase}_${category}`];
  entry.duration.add(duration, tags);
  entry.errors.add(failed, tags);
  entry.completed.add(1, tags);
  if (bucket) {
    const grouped = metrics[`${phase}_${category}_${bucket}`];
    grouped.duration.add(duration, tags);
    grouped.errors.add(failed, tags);
    grouped.completed.add(1, tags);
  }
}
