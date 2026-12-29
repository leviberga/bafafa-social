import { config } from '../k6/lib/config.js';
import { requireBuckets, randomUser } from '../k6/lib/users.js';
import { mixed } from '../k6/scenarios/mixed.js';
import { write } from '../k6/scenarios/write.js';
import { interaction } from '../k6/scenarios/interaction.js';

// Carga leve e constante. MODE=writes concentra em operações que geram eventos no outbox.
const writesOnly = __ENV.MODE === 'writes';
if (!writesOnly) requireBuckets();

export const options = {
  systemTags: ['status', 'method', 'name', 'scenario', 'expected_response', 'error_code'],
  hosts: { localhost: '127.0.0.1' },
  scenarios: {
    load: {
      executor: 'constant-arrival-rate', rate: config.rate, timeUnit: '1s',
      duration: `${config.steadySeconds}s`,
      preAllocatedVUs: config.preAllocatedVUs, maxVUs: config.maxVUs,
    },
  },
};

export default function () {
  if (!writesOnly) {
    mixed(() => {});
  } else if (Math.random() < 0.5) {
    write(randomUser());
  } else {
    interaction(randomUser());
  }
}
