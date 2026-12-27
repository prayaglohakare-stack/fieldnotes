package com.fieldnotes.ingestion;

import com.fieldnotes.persistence.GitHubHttpCacheEntity;
import com.fieldnotes.persistence.GitHubHttpCacheJpaRepository;
import java.time.Instant;
import java.util.Optional;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class PersistentHttpCacheStore implements HttpCacheStore {

    private final GitHubHttpCacheJpaRepository repository;

    public PersistentHttpCacheStore(GitHubHttpCacheJpaRepository repository) {
        this.repository = repository;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<CachedHttpEntry> find(String cacheKey) {
        return repository.findById(cacheKey)
                .map(e -> new CachedHttpEntry(e.cacheKey, e.etag, e.responseBody, e.expiresAt));
    }

    @Override
    @Transactional
    public void save(CachedHttpEntry entry) {
        GitHubHttpCacheEntity entity = new GitHubHttpCacheEntity();
        entity.cacheKey = entry.cacheKey();
        entity.etag = entry.etag();
        entity.responseBody = entry.responseBody();
        entity.expiresAt = entry.expiresAt();
        entity.updatedAt = Instant.now();
        repository.save(entity);
    }
}
