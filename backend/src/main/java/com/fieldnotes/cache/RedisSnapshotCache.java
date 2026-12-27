package com.fieldnotes.cache;

import java.time.Duration;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "fieldnotes.cache.provider", havingValue = "redis")
public class RedisSnapshotCache implements SnapshotCache {

    private static final Logger log = LoggerFactory.getLogger(RedisSnapshotCache.class);
    private static final String KEY_PREFIX = "fieldnotes:";

    private final StringRedisTemplate redisTemplate;

    public RedisSnapshotCache(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    @Override
    public Optional<String> get(String namespace, String key) {
        try {
            return Optional.ofNullable(redisTemplate.opsForValue().get(compoundKey(namespace, key)));
        } catch (Exception ex) {
            log.warn("Redis cache read failed for {}:{} — continuing without cache ({})", namespace, key, ex.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public void put(String namespace, String key, String value, Duration ttl) {
        if (value == null || ttl == null || ttl.isZero() || ttl.isNegative()) {
            return;
        }
        try {
            redisTemplate.opsForValue().set(compoundKey(namespace, key), value, ttl);
        } catch (Exception ex) {
            log.warn("Redis cache write failed for {}:{} ({})", namespace, key, ex.getMessage());
        }
    }

    @Override
    public void evict(String namespace, String key) {
        try {
            redisTemplate.delete(compoundKey(namespace, key));
        } catch (Exception ex) {
            log.warn("Redis cache evict failed for {}:{} ({})", namespace, key, ex.getMessage());
        }
    }

    @Override
    public void evictNamespace(String namespace) {
        try {
            Set<String> keys = redisTemplate.keys(KEY_PREFIX + namespace + ":*");
            if (keys != null && !keys.isEmpty()) {
                redisTemplate.delete(keys);
            }
        } catch (Exception ex) {
            log.warn("Redis namespace evict failed for {} ({})", namespace, ex.getMessage());
        }
    }

    @Override
    public String backendName() {
        return "redis";
    }

    private String compoundKey(String namespace, String key) {
        return KEY_PREFIX + namespace + ":" + key;
    }
}
