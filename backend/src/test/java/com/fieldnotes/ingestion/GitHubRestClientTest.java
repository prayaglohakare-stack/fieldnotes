package com.fieldnotes.ingestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fieldnotes.api.FieldnotesException;
import com.fieldnotes.cache.InMemorySnapshotCache;
import com.fieldnotes.config.FieldnotesProperties;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class GitHubRestClientTest {

    private HttpServer server;
    private String baseUrl;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
    }

    private FieldnotesProperties props(String token) {
        return new FieldnotesProperties(
                new FieldnotesProperties.GitHubProps(baseUrl, token, "FIELDNOTES-Test/1.0", 2, 2, 0, 10_000_000L, 20_000_000L, 5000, 500, 262_144, 2, 5, 5),
                new FieldnotesProperties.CacheProps("memory", 60),
                new FieldnotesProperties.SnapshotProps(30, 24),
                new FieldnotesProperties.DemoProps("https://github.com/jenkinsci/harbor-plugin", false),
                new FieldnotesProperties.CorsProps("http://localhost:3000"),
                new FieldnotesProperties.AnalysisProps(1, 2, 4)
        );
    }

    @Test
    void sendsIfNoneMatchAndReusesBodyOn304NotModified() {
        AtomicInteger calls = new AtomicInteger();
        AtomicReference<String> seenIfNoneMatch = new AtomicReference<>();
        AtomicReference<String> seenAuth = new AtomicReference<>();

        server.createContext("/repos/jenkinsci/harbor-plugin", exchange -> {
            int n = calls.incrementAndGet();
            seenIfNoneMatch.set(exchange.getRequestHeaders().getFirst("If-None-Match"));
            seenAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            exchange.getResponseHeaders().add("X-RateLimit-Limit", "5000");
            exchange.getResponseHeaders().add("X-RateLimit-Remaining", String.valueOf(5000 - n));
            exchange.getResponseHeaders().add("X-RateLimit-Reset", String.valueOf(Instant.now().getEpochSecond() + 3600));
            if (n == 1) {
                exchange.getResponseHeaders().add("ETag", "\"abc-123\"");
                byte[] body = "{\"full_name\":\"jenkinsci/harbor-plugin\"}".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            } else {
                exchange.sendResponseHeaders(304, -1);
            }
            exchange.close();
        });
        server.start();

        InMemoryHttpCacheStore store = new InMemoryHttpCacheStore();
        GitHubRateLimitTracker tracker = new GitHubRateLimitTracker();
        GitHubRestClient client = new GitHubRestClient(
                props("test-token-value"),
                new ObjectMapper(),
                tracker,
                store,
                new InMemorySnapshotCache()
        );

        String first = client.getJson("/repos/jenkinsci/harbor-plugin", true);
        String second = client.getJson("/repos/jenkinsci/harbor-plugin", true);

        assertThat(first).contains("jenkinsci/harbor-plugin");
        assertThat(second).contains("jenkinsci/harbor-plugin");
        assertThat(calls.get()).isEqualTo(2);
        assertThat(seenIfNoneMatch.get()).isEqualTo("\"abc-123\"");
        assertThat(seenAuth.get()).isEqualTo("Bearer test-token-value");
        assertThat(tracker.snapshot().remaining()).isEqualTo(4998);
        assertThat(tracker.snapshot().limit()).isEqualTo(5000);
    }

    @Test
    void mapsRateLimitExhaustedTo429FieldnotesException() {
        long reset = Instant.now().getEpochSecond() + 900;
        server.createContext("/repos/org/busy", exchange -> {
            exchange.getResponseHeaders().add("X-RateLimit-Limit", "60");
            exchange.getResponseHeaders().add("X-RateLimit-Remaining", "0");
            exchange.getResponseHeaders().add("X-RateLimit-Reset", String.valueOf(reset));
            byte[] body = "{\"message\":\"API rate limit exceeded\"}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(403, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();

        GitHubRestClient client = new GitHubRestClient(
                props(""),
                new ObjectMapper(),
                new GitHubRateLimitTracker(),
                new InMemoryHttpCacheStore(),
                new InMemorySnapshotCache()
        );

        assertThatThrownBy(() -> client.getJson("/repos/org/busy", false))
                .isInstanceOf(FieldnotesException.class)
                .satisfies(ex -> {
                    FieldnotesException fe = (FieldnotesException) ex;
                    assertThat(fe.code()).isEqualTo("GITHUB_RATE_LIMITED");
                    assertThat(fe.status()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
                    assertThat(fe.details()).containsKey("resetAt");
                });
    }

    @Test
    void maps404ToRepositoryNotFoundException() {
        server.createContext("/repos/org/missing", exchange -> {
            byte[] body = "{\"message\":\"Not Found\"}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(404, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();

        GitHubRestClient client = new GitHubRestClient(
                props(""),
                new ObjectMapper(),
                new GitHubRateLimitTracker(),
                new InMemoryHttpCacheStore(),
                new InMemorySnapshotCache()
        );

        assertThatThrownBy(() -> client.getJson("/repos/org/missing", false))
                .isInstanceOf(FieldnotesException.class)
                .satisfies(ex -> {
                    FieldnotesException fe = (FieldnotesException) ex;
                    assertThat(fe.code()).isEqualTo("GITHUB_NOT_FOUND");
                    assertThat(fe.status()).isEqualTo(HttpStatus.NOT_FOUND);
                });
    }
}
