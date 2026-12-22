import { randomBucketUser, requireBuckets } from '../../k6/lib/users.js';
import { begin, record } from '../../k6/lib/metrics.js';

requireBuckets();

export const options = {
  summaryTrendStats: ['p(50)', 'p(95)', 'p(99)'],
  scenarios: {
    warmup: { executor: 'per-vu-iterations', vus: 1, iterations: 1, startTime: '0s' },
    steady: { executor: 'per-vu-iterations', vus: 1, iterations: 3, startTime: '1s' },
    ramp: { executor: 'per-vu-iterations', vus: 1, iterations: 3, startTime: '2s' },
  },
};

export default function () {
  const { bucket } = randomBucketUser();
  const start = Date.now();
  begin('home', start);
  begin('home', start, bucket);
  record('home', start, false, bucket);
}
