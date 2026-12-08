package com.sailatchi.jobengine.queue;

import com.sailatchi.jobengine.core.JobQueue;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * Ready jobs live in a Redis list (LPUSH in, BRPOP out, so first in, first out).
 * Retries wait in a sorted set scored by the time they become due.
 */
public class RedisJobQueue implements JobQueue {

    private static final int PROMOTE_BATCH = 500;

    private final StringRedisTemplate redis;
    private final String readyKey;
    private final String delayedKey;

    public RedisJobQueue(StringRedisTemplate redis, String keyPrefix) {
        this.redis = redis;
        this.readyKey = keyPrefix + ":ready";
        this.delayedKey = keyPrefix + ":delayed";
    }

    @Override
    public void enqueue(UUID id) {
        redis.opsForList().leftPush(readyKey, id.toString());
    }

    @Override
    public Optional<UUID> poll(Duration timeout) {
        String value = redis.opsForList().rightPop(readyKey, timeout);
        return Optional.ofNullable(value).map(UUID::fromString);
    }

    @Override
    public void scheduleRetry(UUID id, Instant runAt) {
        redis.opsForZSet().add(delayedKey, id.toString(), runAt.toEpochMilli());
    }

    @Override
    public int promoteDue(Instant now) {
        Set<String> due = redis.opsForZSet().rangeByScore(delayedKey, 0, now.toEpochMilli(), 0, PROMOTE_BATCH);
        if (due == null || due.isEmpty()) {
            return 0;
        }
        int moved = 0;
        for (String id : due) {
            // ZREM returns 1 for exactly one caller, so when several nodes promote
            // at the same moment each id still moves to the ready list only once.
            Long removed = redis.opsForZSet().remove(delayedKey, id);
            if (removed != null && removed == 1L) {
                redis.opsForList().leftPush(readyKey, id);
                moved++;
            }
        }
        return moved;
    }

    @Override
    public long readySize() {
        Long n = redis.opsForList().size(readyKey);
        return n == null ? 0 : n;
    }

    @Override
    public long delayedSize() {
        Long n = redis.opsForZSet().zCard(delayedKey);
        return n == null ? 0 : n;
    }
}
