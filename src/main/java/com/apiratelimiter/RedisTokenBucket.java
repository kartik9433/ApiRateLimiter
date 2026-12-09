package com.apiratelimiter;

import java.time.Duration;
import java.util.List;
import org.springframework.dao.DataRetrievalFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;

@Service
public class RedisTokenBucket {
    private static final String KEY_PREFIX = "api-rate-limiter:v1:";
    private static final String REFILL_MILLIS = Long.toString(Duration.ofMinutes(1).toMillis());

    private final StringRedisTemplate redis;
    private final RedisScript<List> consumeTokenScript;

    public RedisTokenBucket(StringRedisTemplate redis, RedisScript<List> consumeTokenScript) {
        this.redis = redis;
        this.consumeTokenScript = consumeTokenScript;
    }

    public RateLimitDecision consume(String userId, int capacity) {
        List<?> result = redis.execute(consumeTokenScript, List.of(KEY_PREFIX + userId),
                Integer.toString(capacity), REFILL_MILLIS);
        if (result == null || result.size() != 3) {
            throw new DataRetrievalFailureException("Redis returned an invalid token bucket decision");
        }
        return new RateLimitDecision(((Number) result.get(0)).longValue() == 1,
                ((Number) result.get(1)).longValue(), ((Number) result.get(2)).longValue());
    }
}
