package com.fieldnotes.cache;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "fieldnotes.cache.provider", havingValue = "memory", matchIfMissing = true)
public class InMemorySnapshotCache implements SnapshotCache {

    private record Entry(String value, Instant expiresAt) {
        boolean isExpired(Instant now) {
            return !expiresAt.isAfter(now);
        }
    }

    private final ConcurrentHashMap<String, Entry> store = new ConcurrentHashMap<>();
    private final Clock clock;

    public InMemorySnapshotCache() {
        this(Clock.systemUTC());
    }

    InMemorySnapshotCache(Clock clock) {
        this.clock = clock;
    }

    @Override
    public Optional<String> get(String namespace, String key) {
        String compound = compoundKey(namespace, key);
        Entry entry = store.get(compound);
        if (entry == null) {
            return Optional.empty();
        }
        if (entry.isExpired(clock.instant())) {
            store.remove(compound, entry);
            return Optional.empty();
        }
        return Optional.of(entry.value());
    }

    @Override
    public void put(String namespace, String key, String value, Duration ttl) {
        if (value == null || ttl == null || ttl.isZero() || ttl.isNegative()) {
            return;
        }
        store.put(compoundKey(namespace, key), new Entry(value, clock.instant().plus(ttl)));
    }

    @Override
    public void evict(String namespace, String key) {
        store.remove(compoundKey(namespace, key));
    }

    @Override
    public void evictNamespace(String namespace) {
        String prefix = namespace + ":";
        store.keySet().removeIf(k -> k.startsWith(prefix));
    }

    @Override
    public String backendName() {
        return "in-memory";
    }

    private String compoundKey(String namespace, String key) {
        return namespace + ":" + key;
    }
}
