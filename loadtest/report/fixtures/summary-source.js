import { Counter, Gauge, Rate, Trend } from 'k6/metrics';

const duration = new Trend('lt_steady_home_small_duration', true);
const errors = new Rate('lt_steady_home_small_errors');
const completed = new Counter('lt_steady_home_small_completed');
const started = new Counter('lt_steady_home_small_started');
const window = new Gauge('lt_steady_window_seconds');

export const options = {
  vus: 1,
  iterations: 1,
  summaryTrendStats: ['p(50)', 'p(95)', 'p(99)'],
};

export default function () {
  duration.add(12);
  duration.add(24);
  errors.add(false);
  errors.add(true);
  completed.add(2);
  started.add(3);
  window.add(10);
}
