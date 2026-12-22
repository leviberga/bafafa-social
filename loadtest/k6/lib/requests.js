import http from 'k6/http';
import execution from 'k6/execution';
import { config } from './config.js';

export function request(method, path, user, name, body, extraTags = {}) {
  const headers = { Authorization: `Bearer ${user.accessToken}` };
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  return http.request(method, `${config.baseUrl}/api/v1${path}`,
    body === undefined ? null : JSON.stringify(body),
    { headers, redirects: 0, tags: {
      name, phase: execution.scenario.name === 'warmup' ? 'warmup' : 'measured', ...extraTags,
    } });
}

export function page(response) {
  if (response.status !== 200) return null;
  try {
    const value = response.json();
    return value && Array.isArray(value.items) ? value : null;
  } catch (_) {
    return null;
  }
}
