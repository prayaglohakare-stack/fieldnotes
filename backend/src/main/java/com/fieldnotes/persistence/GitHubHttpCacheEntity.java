package com.fieldnotes.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "github_http_cache")
public class GitHubHttpCacheEntity {

    @Id
    @Column(name = "cache_key", length = 512)
    public String cacheKey;

    @Column(length = 256)
    public String etag;

    @Column(name = "response_body", nullable = false, columnDefinition = "TEXT")
    public String responseBody;

    @Column(name = "expires_at", nullable = false)
    public Instant expiresAt;

    @Column(name = "updated_at", nullable = false)
    public Instant updatedAt;
}
