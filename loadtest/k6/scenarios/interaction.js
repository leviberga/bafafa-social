import { page, request } from '../lib/requests.js';

export function interaction(user) {
  const result = page(request('GET', '/timeline/explore?limit=50', user, 'GET /timeline/explore'));
  if (!result || !result.items.length) return false;
  const ids = result.items.map(item => item && item.post && item.post.id)
    .filter(id => typeof id === 'string' && /^[a-f0-9]{24}$/.test(id));
  if (!ids.length) return false;
  const id = ids[Math.floor(Math.random() * ids.length)];
  const action = Math.random() < 0.5 ? 'like' : 'repost';
  const response = request('PUT', `/posts/${id}/${action}`, user, `PUT /posts/{id}/${action}`);
  return action === 'like' ? response.status === 204 : response.status === 200;
}
