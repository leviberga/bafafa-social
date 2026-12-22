import { request } from '../lib/requests.js';

export function write(user) {
  const response = request('POST', '/posts', user, 'POST /posts', { text: 'Publicação de teste de carga.' });
  return response.status === 201;
}
