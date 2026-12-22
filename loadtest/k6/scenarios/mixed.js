import { home } from './home.js';
import { profile } from './profile.js';
import { write } from './write.js';
import { interaction } from './interaction.js';
import { randomBucketUser, randomUser } from '../lib/users.js';

export function mixed(onHome) {
  const choice = Math.random();
  if (choice < 0.50) {
    const { user, bucket } = randomBucketUser();
    onHome(bucket);
    return { ok: home(user, bucket), bucket };
  }
  const user = randomUser();
  if (choice < 0.85) return { ok: profile(user) };
  if (choice < 0.95) return { ok: interaction(user) };
  return { ok: write(user) };
}
