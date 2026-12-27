package com.fieldnotes.cache;

import java.time.Duration;
import java.util.Optional;

/**
 * Storage-agnostic cache contract so local (in-memory) and docker (Redis)
 * profiles share identical caching semantics.
 */
public interface SnapshotCache {

    Optional<String> get(String namespace, String key);

    void put(String namespace, String key, String value, Duration ttl);

    void evict(String namespace, String key);

    void evictNamespace(String namespace);

    String backendName();
}
