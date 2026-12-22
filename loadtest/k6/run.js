import { randomSeed } from 'k6';
import execution from 'k6/execution';
import { config } from './lib/config.js';
import { begin, record } from './lib/metrics.js';
import { randomBucketUser, randomUser, requireBuckets } from './lib/users.js';
import { home } from './scenarios/home.js';
import { profile } from './scenarios/profile.js';
import { write } from './scenarios/write.js';
import { interaction } from './scenarios/interaction.js';
import { mixed } from './scenarios/mixed.js';

if (config.workload === 'home' || config.workload === 'mixed') requireBuckets();

const vuConfig = { preAllocatedVUs: config.preAllocatedVUs, maxVUs: config.maxVUs };
export const options = {
  summaryTrendStats: ['avg', 'min', 'med', 'max', 'p(50)', 'p(95)', 'p(99)'],
  systemTags: ['status', 'method', 'name', 'scenario', 'expected_response', 'error_code'],
  thresholds: { 'http_req_failed{phase:measured}': ['rate<0.01'] },
  hosts: { localhost: '127.0.0.1' },
  scenarios: {
    warmup: {
      executor: 'ramping-arrival-rate', startRate: config.rate, timeUnit: '1s',
      stages: [{ target: config.rate, duration: '1m' }], ...vuConfig,
      gracefulStop: '30s',
    },
    steady: {
      executor: 'constant-arrival-rate', rate: config.rate, timeUnit: '1s',
      duration: `${config.steadySeconds}s`, startTime: '90s', ...vuConfig, gracefulStop: '30s',
    },
    ramp: {
      executor: 'ramping-arrival-rate', startRate: config.rate, timeUnit: '1s',
      stages: [
        { target: config.rate * 2, duration: `${config.stepSeconds}s` },
        { target: config.rate * 3, duration: `${config.stepSeconds}s` },
        { target: config.rate * 4, duration: `${config.stepSeconds}s` },
      ], startTime: `${120 + config.steadySeconds}s`, ...vuConfig,
      gracefulStop: '30s',
    },
  },
};

let seeded = false;
export default function () {
  if (!seeded) {
    randomSeed(config.randomSeed + execution.vu.idInTest);
    seeded = true;
  }
  const start = Date.now();
  begin(config.workload, start);
  let result;
  if (config.workload === 'home') {
    const { user, bucket } = randomBucketUser();
    begin(config.workload, start, bucket);
    result = { ok: home(user, bucket), bucket };
  } else if (config.workload === 'mixed') {
    result = mixed(bucket => begin(config.workload, start, bucket));
  } else {
    const fn = { profile, write, interaction }[config.workload];
    result = { ok: fn(randomUser()) };
  }
  record(config.workload, start, !result.ok, result.bucket);
}
