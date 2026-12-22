import { request, page } from '../lib/requests.js';

export function home(user, bucket) {
  const count = 1 + Math.floor(Math.random() * 3);
  let cursor = null;
  for (let i = 0; i < count; i++) {
    const query = cursor ? `?cursor=${encodeURIComponent(cursor)}` : '';
    const response = request('GET', `/timeline/home${query}`, user, 'GET /timeline/home',
      undefined, { follow_bucket: bucket });
    const result = page(response);
    if (!result) return false;
    cursor = result.nextCursor;
    if (!cursor) break;
  }
  return true;
}
