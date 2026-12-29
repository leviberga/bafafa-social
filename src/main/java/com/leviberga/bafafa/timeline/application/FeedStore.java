package com.leviberga.bafafa.timeline.application;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.data.redis.connection.ReturnType;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/** Feeds pré-calculados: um ZSET por conta, com o id do item como membro e o instante de criação como score. */
@Component
@EnableConfigurationProperties(TimelineProperties.class)
class FeedStore {

    static final int MAX_SIZE = 800;
    private static final Duration TTL = Duration.ofDays(7);

    // Um ZSET recriado após evicção ou expiração está incompleto, então perde a marca :ready.
    private static final byte[] ADD_SCRIPT = bytes("""
            if redis.call('EXISTS', KEYS[1]) == 0 then redis.call('DEL', KEYS[2]) end
            for i = 4, #ARGV, 2 do redis.call('ZADD', KEYS[1], ARGV[i], ARGV[i + 1]) end
            redis.call('ZREMRANGEBYRANK', KEYS[1], 0, -(tonumber(ARGV[2]) + 1))
            local floor = redis.call('GET', KEYS[2])
            if floor and tonumber(ARGV[3]) > tonumber(floor) then redis.call('SET', KEYS[2], ARGV[3]) end
            redis.call('EXPIRE', KEYS[1], ARGV[1])
            redis.call('EXPIRE', KEYS[2], ARGV[1])
            return 0
            """);

    record FeedItem(String id, long score) {
    }

    private final StringRedisTemplate redis;

    FeedStore(StringRedisTemplate redis) {
        this.redis = redis;
    }

    static String key(String accountId) {
        return "timeline:v1:" + accountId;
    }

    static String readyKey(String accountId) {
        return key(accountId) + ":ready";
    }

    void add(Collection<String> accountIds, List<FeedItem> items) {
        add(accountIds, items, 0);
    }

    /** {@code floor}: abaixo desse score o ZSET pode ter buracos (0 = sem restrição). */
    void add(Collection<String> accountIds, List<FeedItem> items, long floor) {
        if (accountIds.isEmpty() || items.isEmpty()) {
            return;
        }
        List<byte[]> args = new ArrayList<>();
        args.add(bytes(String.valueOf(TTL.toSeconds())));
        args.add(bytes(String.valueOf(MAX_SIZE)));
        args.add(bytes(String.valueOf(floor)));
        for (FeedItem item : items) {
            args.add(bytes(String.valueOf(item.score())));
            args.add(bytes(item.id()));
        }
        redis.executePipelined((RedisCallback<Object>) connection -> {
            for (String accountId : accountIds) {
                List<byte[]> keysAndArgs = new ArrayList<>(args.size() + 2);
                keysAndArgs.add(bytes(key(accountId)));
                keysAndArgs.add(bytes(readyKey(accountId)));
                keysAndArgs.addAll(args);
                connection.scriptingCommands().eval(ADD_SCRIPT, ReturnType.INTEGER, 2,
                        keysAndArgs.toArray(byte[][]::new));
            }
            return null;
        });
    }

    void markReady(String accountId, long floor) {
        redis.opsForValue().set(readyKey(accountId), String.valueOf(floor), TTL);
    }

    /** Menor score coberto pelo feed, ou nulo se ele não existe ou está incompleto. */
    Long floor(String accountId) {
        String marker = redis.opsForValue().get(readyKey(accountId));
        Long size = marker == null ? null : redis.opsForZSet().zCard(key(accountId));
        if (size == null || size == 0) {
            return null;
        }
        long floor = Long.parseLong(marker);
        if (size >= MAX_SIZE) {
            var oldest = redis.opsForZSet().rangeWithScores(key(accountId), 0, 0);
            floor = Math.max(floor, oldest.iterator().next().getScore().longValue());
        }
        return floor;
    }

    /** Itens depois do cursor, do mais novo para o mais antigo; empates seguem o id decrescente. */
    List<FeedItem> range(String accountId, FeedCursor before, long floor, int count) {
        double max = before == null ? Double.POSITIVE_INFINITY : before.score();
        List<FeedItem> result = new ArrayList<>(count);
        long offset = 0;
        while (result.size() < count) {
            var tuples = redis.opsForZSet()
                    .reverseRangeByScoreWithScores(key(accountId), floor, max, offset, count);
            for (var tuple : tuples) {
                long score = tuple.getScore().longValue();
                if (result.size() < count && (before == null || before.isAfter(score, tuple.getValue()))) {
                    result.add(new FeedItem(tuple.getValue(), score));
                }
            }
            if (tuples.size() < count) {
                break;
            }
            offset += tuples.size();
        }
        return result;
    }

    void delete(String accountId) {
        redis.delete(List.of(key(accountId), readyKey(accountId)));
    }

    private static byte[] bytes(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }
}
