import { request, page } from '../lib/requests.js';
import { randomUser } from '../lib/users.js';

export function profile(user) {
  const target = randomUser();
  return page(request('GET', `/timeline/users/${encodeURIComponent(target.handle)}`,
    user, 'GET /timeline/users/{handle}')) !== null;
}
