function positiveInt(name, fallback) {
  const raw = __ENV[name] || String(fallback);
  if (!/^[1-9]\d*$/.test(raw) || !Number.isSafeInteger(Number(raw))) {
    throw new Error(`${name} precisa ser um inteiro positivo`);
  }
  return Number(raw);
}

const base = __ENV.BASE_URL || 'http://127.0.0.1:8080';
if (!/^https?:\/\/(?:localhost|127\.0\.0\.1|\[::1\])(?::\d{1,5})?$/.test(base)) {
  throw new Error('BASE_URL deve ser uma origem HTTP(S) estritamente local, sem caminho ou credenciais');
}
const portMatch = base.match(/:(\d+)$/);
if (portMatch && (Number(portMatch[1]) < 1 || Number(portMatch[1]) > 65535)) {
  throw new Error('BASE_URL contém porta inválida');
}

export const config = {
  baseUrl: base,
  workload: __ENV.WORKLOAD || 'mixed',
  rate: positiveInt('RATE', 5),
  steadySeconds: positiveInt('STEADY_SECONDS', 180),
  stepSeconds: positiveInt('STEP_SECONDS', 60),
  preAllocatedVUs: positiveInt('PREALLOCATED_VUS', 50),
  maxVUs: positiveInt('MAX_VUS', 500),
  randomSeed: positiveInt('RANDOM_SEED', 42),
};
if (!['home', 'profile', 'write', 'interaction', 'mixed'].includes(config.workload)) {
  throw new Error('WORKLOAD deve ser home, profile, write, interaction ou mixed');
}
if (config.maxVUs < config.preAllocatedVUs || config.rate > 100000) {
  throw new Error('MAX_VUS deve ser >= PREALLOCATED_VUS e RATE não pode exceder 100000');
}
