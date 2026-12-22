import { SharedArray } from 'k6/data';

const usersFile = __ENV.USERS_FILE || '../../data/users.json';
export const users = new SharedArray('seed users', () => {
  const parsed = JSON.parse(open(usersFile));
  if (!Array.isArray(parsed) || parsed.length === 0) {
    throw new Error('users.json deve conter uma lista não vazia');
  }
  for (const user of parsed) {
    if (!user || typeof user.handle !== 'string' || !/^seed_[a-z0-9_]+$/.test(user.handle)
        || typeof user.accountId !== 'string' || !/^[0-9a-f-]{36}$/i.test(user.accountId)
        || typeof user.accessToken !== 'string' || user.accessToken.length === 0
        || !Number.isInteger(user.followingCount) || user.followingCount < 0 || user.followingCount > 2000) {
      throw new Error('users.json contém uma conta inválida');
    }
  }
  return parsed;
});

export const buckets = new SharedArray('seed bucket indexes', () => {
  const groups = { small: [], medium: [], large: [] };
  users.forEach((user, index) => {
    if (user.followingCount <= 50) groups.small.push(index);
    else if (user.followingCount >= 450 && user.followingCount <= 550) groups.medium.push(index);
    else if (user.followingCount >= 1500) groups.large.push(index);
  });
  return [groups];
})[0];

export function randomUser() {
  return users[Math.floor(Math.random() * users.length)];
}

export function randomBucketUser() {
  const names = ['small', 'medium', 'large'];
  const bucket = names[Math.floor(Math.random() * names.length)];
  const indexes = buckets[bucket];
  if (!indexes.length) {
    throw new Error(`Faixa ${bucket} ausente; regenere o seed atualizado`);
  }
  return { user: users[indexes[Math.floor(Math.random() * indexes.length)]], bucket };
}

export function requireBuckets() {
  for (const name of ['small', 'medium', 'large']) {
    if (!buckets[name].length) throw new Error(`Faixa ${name} ausente; regenere o seed atualizado`);
  }
}
