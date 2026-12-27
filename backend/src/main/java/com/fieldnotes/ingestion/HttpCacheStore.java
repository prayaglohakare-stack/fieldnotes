package com.fieldnotes.ingestion;

import java.time.Instant;
import java.util.Optional;

public interface HttpCacheStore {

    record CachedHttpEntry(String cacheKey, String etag, String responseBody, Instant expiresAt) {
    }

    Optional<CachedHttpEntry> find(String cacheKey);

    void save(CachedHttpEntry entry);
}
