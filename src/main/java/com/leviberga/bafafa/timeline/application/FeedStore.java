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

/** Feeds pr?-calculados: um ZSET por conta, com o id do item como membro e o instante de cria??o como score. */
@Component
@EnableConfigurationProperties(TimelineProperties.class)
class FeedStore {

    static final int MAX_SIZE = 800;
    private static final Duration TTL = Duration.ofDays(7);

    // Um ZSET recriado ap?s evic??o ou expira??o est? incompleto, ent?o perde a marca :ready.
    private static final byte[] ADD_SCRIPT = bytes("""
            if redis.call('EXISTS', KEYS[1]) == 0 then redis.call('DEL', KEYS[2]) end
            for i = 3, #ARGV, 2 do redis.call('ZADD', KEYS[1], ARGV[i], ARGV[i + 1]) end
            redis.call('ZREMRANGEBYRANK', KEYS[1], 0, -(tonumber(ARGV[2]) + 1))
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
        if (accountIds.isEmpty() || items.isEmpty()) {
            return;
        }
        List<byte[]> args = new ArrayList<>();
        args.add(bytes(String.valueOf(TTL.toSeconds())));
        args.add(bytes(String.valueOf(MAX_SIZE)));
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

    void delete(String accountId) {
        redis.delete(List.of(key(accountId), readyKey(accountId)));
    }

    private static byte[] bytes(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }
}
