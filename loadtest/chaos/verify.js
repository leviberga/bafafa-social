// Conta, sem alterar nada, contadores de post_stats que divergem de likes e reposts, e o estado do outbox.
// Uso: Get-Content -Raw loadtest/chaos/verify.js | docker compose exec -T mongo mongosh bafafa --quiet
const totals = (collection, match, field) => new Map(db.getCollection(collection)
  .aggregate([{ $match: match }, { $group: { _id: `$${field}`, n: { $sum: 1 } } }], { allowDiskUse: true })
  .toArray().map(row => [String(row._id.toHexString ? row._id.toHexString() : row._id), row.n]));

const likes = totals('likes', {}, 'postId');
const reposts = totals('posts', { repostOfId: { $exists: true }, deletedAt: null }, 'repostOfId');
const seen = new Set();
let diverged = 0;
db.post_stats.find().forEach(stats => {
  const id = String(stats._id.toHexString ? stats._id.toHexString() : stats._id);
  seen.add(id);
  if (Number(stats.likeCount || 0) !== (likes.get(id) || 0)
      || Number(stats.repostCount || 0) !== (reposts.get(id) || 0)) diverged++;
});
// Posts com curtidas ou reposts e nenhum documento de contadores também divergem.
for (const id of new Set([...likes.keys(), ...reposts.keys()])) {
  if (!seen.has(id)) diverged++;
}
const outbox = status => db.outbox_messages.countDocuments({ status });
print(`divergentes=${diverged} pending=${outbox('PENDING')} dead=${outbox('DEAD')}`);
