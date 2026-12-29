import { Counter, Rate, Trend } from 'k6/metrics';
import execution from 'k6/execution';
import { config } from '../lib/config.js';
import { users } from '../lib/users.js';
import { request, page } from '../lib/requests.js';

const COHORTS = [10, 50, 200, 500, 1000, 2000];
const seconds = Number(__ENV.CURVE_SECONDS || 60);
if (!Number.isInteger(seconds) || seconds < 1) throw new Error('CURVE_SECONDS precisa ser um inteiro positivo');

const members = {};
const metrics = {};
for (const cohort of COHORTS) {
  members[cohort] = [];
  metrics[cohort] = {
    duration: new Trend(`lt_curve_${cohort}_duration`, true),
    errors: new Rate(`lt_curve_${cohort}_errors`),
    completed: new Counter(`lt_curve_${cohort}_completed`),
  };
}
users.forEach((user, index) => {
  if (members[user.followingCount]) members[user.followingCount].push(index);
});
for (const cohort of COHORTS) {
  if (!members[cohort].length) throw new Error(`Coorte ${cohort} ausente; regenere o seed atualizado`);
}

const vus = { preAllocatedVUs: config.preAllocatedVUs, maxVUs: config.maxVUs };
const scenarios = {
  warmup: {
    executor: 'constant-arrival-rate', rate: config.rate, timeUnit: '1s', duration: '60s',
    gracefulStop: '10s', ...vus,
  },
};
COHORTS.forEach((cohort, i) => {
  scenarios[`c${cohort}`] = {
    executor: 'constant-arrival-rate', rate: config.rate, timeUnit: '1s', duration: `${seconds}s`,
    startTime: `${70 + i * (seconds + 10)}s`, gracefulStop: '10s', ...vus,
  };
});

export const options = {
  summaryTrendStats: ['p(50)', 'p(95)', 'p(99)'],
  systemTags: ['status', 'method', 'name', 'scenario', 'expected_response', 'error_code'],
  thresholds: { 'http_req_failed{phase:measured}': ['rate<0.01'] },
  hosts: { localhost: '127.0.0.1' },
  scenarios,
};

export default function () {
  const scenario = execution.scenario.name;
  const cohort = scenario === 'warmup'
    ? COHORTS[execution.scenario.iterationInTest % COHORTS.length]
    : Number(scenario.slice(1));
  const list = members[cohort];
  const user = users[list[Math.floor(Math.random() * list.length)]];
  const start = Date.now();
  const response = request('GET', '/timeline/home', user, 'GET /timeline/home', undefined,
    { following: String(cohort) });
  if (scenario === 'warmup') return;
  metrics[cohort].duration.add(Date.now() - start);
  metrics[cohort].errors.add(!page(response));
  metrics[cohort].completed.add(1);
}
