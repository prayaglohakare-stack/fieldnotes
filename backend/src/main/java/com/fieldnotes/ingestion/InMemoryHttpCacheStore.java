package com.fieldnotes.ingestion;

import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

public class InMemoryHttpCacheStore implements HttpCacheStore {

    private final ConcurrentHashMap<String, CachedHttpEntry> map = new ConcurrentHashMap<>();

    @Override
    public Optional<CachedHttpEntry> find(String cacheKey) {
        return Optional.ofNullable(map.get(cacheKey));
    }

    @Override
    public void save(CachedHttpEntry entry) {
        map.put(entry.cacheKey(), entry);
    }
}
