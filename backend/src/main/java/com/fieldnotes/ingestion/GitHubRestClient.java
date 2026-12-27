package com.fieldnotes.ingestion;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fieldnotes.api.FieldnotesException;
import com.fieldnotes.cache.SnapshotCache;
import com.fieldnotes.config.FieldnotesProperties;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
public class GitHubRestClient {

    private static final Logger log = LoggerFactory.getLogger(GitHubRestClient.class);
    private static final String CACHE_NAMESPACE = "github_http";
    private static final Duration IMMUTABLE_CACHE_TTL = Duration.ofDays(365);

    private final FieldnotesProperties properties;
    private final ObjectMapper objectMapper;
    private final GitHubRateLimitTracker rateLimitTracker;
    private final HttpCacheStore httpCacheStore;
    private final SnapshotCache snapshotCache;
    private final HttpClient httpClient;

    public GitHubRestClient(
            FieldnotesProperties properties,
            ObjectMapper objectMapper,
            GitHubRateLimitTracker rateLimitTracker,
            HttpCacheStore httpCacheStore,
            SnapshotCache snapshotCache
    ) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.rateLimitTracker = rateLimitTracker;
        this.httpCacheStore = httpCacheStore;
        this.snapshotCache = snapshotCache;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(Math.max(2, properties.github().connectTimeoutSeconds())))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    public String getJson(String relativePath, boolean allowConditionalCache) {
        return fetchJson(relativePath, allowConditionalCache, false);
    }

    /**
     * Fetches immutable SHA-pinned GitHub resources (such as /commits/{sha})
     * and serves them permanently from cache on subsequent analyses with 0 API calls.
     */
    public JsonNode getImmutableJsonNode(String relativePath) {
        String raw = fetchJson(relativePath, true, true);
        try {
            return objectMapper.readTree(raw);
        } catch (IOException ex) {
            throw new FieldnotesException("GITHUB_INVALID_RESPONSE", "GitHub returned malformed JSON for " + relativePath, HttpStatus.BAD_GATEWAY);
        }
    }

    private String fetchJson(String relativePath, boolean allowConditionalCache, boolean immutable) {
        String normalizedPath = relativePath.startsWith("/") ? relativePath : "/" + relativePath;
        String url = stripTrailingSlash(properties.github().apiBaseUrl()) + normalizedPath;

        Optional<HttpCacheStore.CachedHttpEntry> persistentEntry = allowConditionalCache
                ? httpCacheStore.find(normalizedPath)
                : Optional.empty();

        if (immutable && persistentEntry.isPresent()) {
            return persistentEntry.get().responseBody();
        }

        int maxRetries = Math.max(0, properties.github().maxRetries());
        HttpResponse<String> response = null;
        IOException lastIo = null;

        for (int attempt = 0; attempt <= maxRetries; attempt++) {
            HttpRequest.Builder reqBuilder = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(Math.max(5, properties.github().readTimeoutSeconds())))
                    .header("Accept", "application/vnd.github+json")
                    .header("X-GitHub-Api-Version", "2022-11-28")
                    .header("User-Agent", properties.github().userAgent())
                    .GET();

            if (properties.github().isAuthenticated()) {
                reqBuilder.header("Authorization", "Bearer " + properties.github().token().trim());
            }
            if (allowConditionalCache && persistentEntry.isPresent() && persistentEntry.get().etag() != null) {
                reqBuilder.header("If-None-Match", persistentEntry.get().etag());
            }

            try {
                response = httpClient.send(reqBuilder.build(), HttpResponse.BodyHandlers.ofString());
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new FieldnotesException("GITHUB_INTERRUPTED", "GitHub request was interrupted.", HttpStatus.SERVICE_UNAVAILABLE);
            } catch (IOException ex) {
                lastIo = ex;
                if (attempt < maxRetries) {
                    backoff(attempt);
                    continue;
                }
                if (allowConditionalCache && persistentEntry.isPresent()) {
                    log.warn("GitHub unreachable for {}; serving stale cached response", normalizedPath);
                    return persistentEntry.get().responseBody();
                }
                throw new FieldnotesException(
                        "GITHUB_UNREACHABLE",
                        "Could not reach GitHub API after " + (attempt + 1) + " attempt(s). Check network connectivity or retry later.",
                        HttpStatus.BAD_GATEWAY
                );
            }

            recordRateLimit(response);
            int status = response.statusCode();

            if ((status == 502 || status == 503 || status == 504) && attempt < maxRetries) {
                backoff(attempt);
                continue;
            }
            break;
        }

        if (response == null) {
            throw new FieldnotesException(
                    "GITHUB_UNREACHABLE",
                    "Could not reach GitHub API: " + (lastIo != null ? lastIo.getMessage() : "unknown error"),
                    HttpStatus.BAD_GATEWAY
            );
        }

        int status = response.statusCode();
        if (status == 304 && persistentEntry.isPresent()) {
            Duration ttl = immutable ? IMMUTABLE_CACHE_TTL : Duration.ofMinutes(Math.max(1, properties.cache().httpTtlMinutes()));
            snapshotCache.put(CACHE_NAMESPACE, normalizedPath, persistentEntry.get().responseBody(), ttl);
            return persistentEntry.get().responseBody();
        }
        if (status == 200) {
            String body = response.body();
            if (allowConditionalCache) {
                Duration ttl = immutable ? IMMUTABLE_CACHE_TTL : Duration.ofMinutes(Math.max(1, properties.cache().httpTtlMinutes()));
                String etag = response.headers().firstValue("ETag").orElse(null);
                httpCacheStore.save(new HttpCacheStore.CachedHttpEntry(normalizedPath, etag, body, Instant.now().plus(ttl)));
                snapshotCache.put(CACHE_NAMESPACE, normalizedPath, body, ttl);
            }
            return body;
        }

        throw mapErrorStatus(status, response, normalizedPath);
    }

    public JsonNode getJsonNode(String relativePath, boolean allowConditionalCache) {
        String raw = getJson(relativePath, allowConditionalCache);
        try {
            return objectMapper.readTree(raw);
        } catch (IOException ex) {
            throw new FieldnotesException("GITHUB_INVALID_RESPONSE", "GitHub returned malformed JSON for " + relativePath, HttpStatus.BAD_GATEWAY);
        }
    }

    public Optional<byte[]> downloadTarball(String owner, String repo, String ref) {
        String safeRef = (ref == null || ref.isBlank()) ? "HEAD" : ref;
        String path = "/repos/" + owner + "/" + repo + "/tarball/" + safeRef;
        String url = stripTrailingSlash(properties.github().apiBaseUrl()) + path;
        long maxBytes = properties.github().maxTarballBytes();

        HttpRequest.Builder reqBuilder = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(Math.max(10, properties.github().readTimeoutSeconds())))
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", properties.github().userAgent())
                .GET();

        if (properties.github().isAuthenticated()) {
            reqBuilder.header("Authorization", "Bearer " + properties.github().token().trim());
        }

        try {
            HttpResponse<InputStream> response = httpClient.send(reqBuilder.build(), HttpResponse.BodyHandlers.ofInputStream());
            recordRateLimit(response);
            if (response.statusCode() != 200) {
                log.info("Tarball download skipped for {}/{} (HTTP {})", owner, repo, response.statusCode());
                response.body().close();
                return Optional.empty();
            }
            try (InputStream in = response.body(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[16_384];
                long total = 0;
                int read;
                while ((read = in.read(buffer)) != -1) {
                    if (Thread.currentThread().isInterrupted()) {
                        return Optional.empty();
                    }
                    total += read;
                    if (total > maxBytes) {
                        log.info("Tarball exceeded {} byte limit for {}/{} — falling back to tree metadata", maxBytes, owner, repo);
                        return Optional.empty();
                    }
                    out.write(buffer, 0, read);
                }
                return Optional.of(out.toByteArray());
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        } catch (IOException ex) {
            log.warn("Tarball download failed for {}/{}: {}", owner, repo, ex.getMessage());
            return Optional.empty();
        }
    }

    private void backoff(int attempt) {
        try {
            Thread.sleep(Math.min(1000L, 120L * (1L << attempt)));
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new FieldnotesException("GITHUB_INTERRUPTED", "GitHub request interrupted during retry backoff.", HttpStatus.SERVICE_UNAVAILABLE);
        }
    }

    private void recordRateLimit(HttpResponse<?> response) {
        rateLimitTracker.record(
                response.headers().firstValue("X-RateLimit-Limit").orElse(null),
                response.headers().firstValue("X-RateLimit-Remaining").orElse(null),
                response.headers().firstValue("X-RateLimit-Reset").orElse(null)
        );
    }

    private FieldnotesException mapErrorStatus(int status, HttpResponse<String> response, String path) {
        String remaining = response.headers().firstValue("X-RateLimit-Remaining").orElse("");
        String reset = response.headers().firstValue("X-RateLimit-Reset").orElse("");
        boolean isRateLimited = status == 429
                || (status == 403 && ("0".equals(remaining.trim()) || (response.body() != null && response.body().toLowerCase().contains("rate limit"))));

        if (isRateLimited) {
            String resetIso = null;
            try {
                if (!reset.isBlank()) {
                    resetIso = Instant.ofEpochSecond(Long.parseLong(reset.trim())).toString();
                }
            } catch (NumberFormatException ignored) {
            }
            Map<String, Object> details = resetIso == null
                    ? Map.of("authenticated", properties.github().isAuthenticated())
                    : Map.of("resetAt", resetIso, "authenticated", properties.github().isAuthenticated());
            String message = properties.github().isAuthenticated()
                    ? "GitHub API rate limit reached. Wait until the reset window before refreshing."
                    : "GitHub unauthenticated API rate limit reached (60 req/hr). Wait for reset or set GITHUB_TOKEN in .env.";
            return new FieldnotesException("GITHUB_RATE_LIMITED", message, HttpStatus.TOO_MANY_REQUESTS, details);
        }

        if (status == 404) {
            return new FieldnotesException(
                    "GITHUB_NOT_FOUND",
                    "Repository or resource not found on GitHub (" + path + "). Confirm the repository is public.",
                    HttpStatus.NOT_FOUND
            );
        }
        if (status == 401) {
            return new FieldnotesException(
                    "GITHUB_AUTH_FAILED",
                    "Configured GITHUB_TOKEN was rejected by GitHub. Verify or clear the token in .env.",
                    HttpStatus.UNAUTHORIZED
            );
        }
        if (status == 451) {
            return new FieldnotesException(
                    "GITHUB_UNAVAILABLE",
                    "Repository is unavailable due to legal restrictions on GitHub.",
                    HttpStatus.UNAVAILABLE_FOR_LEGAL_REASONS
            );
        }
        return new FieldnotesException(
                "GITHUB_API_ERROR",
                "GitHub API returned HTTP " + status + " for " + path,
                HttpStatus.BAD_GATEWAY
        );
    }

    private String stripTrailingSlash(String base) {
        return base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
    }
}
