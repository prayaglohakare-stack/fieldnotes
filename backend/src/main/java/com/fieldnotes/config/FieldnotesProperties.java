package com.fieldnotes.config;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "fieldnotes")
public record FieldnotesProperties(
        GitHubProps github,
        CacheProps cache,
        SnapshotProps snapshot,
        DemoProps demo,
        CorsProps cors,
        AnalysisProps analysis
) {
    public record GitHubProps(
            String apiBaseUrl,
            String token,
            String userAgent,
            int maxCommitPages,
            int maxIssuePages,
            int maxCommitDetailFetches,
            long maxTarballBytes,
            long maxDecompressedTarballBytes,
            int maxArchiveEntries,
            int maxParsedSourceFiles,
            int maxSourceFileBytes,
            int maxRetries,
            int connectTimeoutSeconds,
            int readTimeoutSeconds
    ) {
        public boolean isAuthenticated() {
            return token != null && !token.isBlank();
        }
    }

    public record AnalysisProps(
            int coreThreads,
            int maxThreads,
            int queueCapacity
    ) {
    }

    public record CacheProps(
            String provider,
            int httpTtlMinutes
    ) {
    }

    public record SnapshotProps(
            int freshTtlMinutes,
            int staleTtlHours
    ) {
    }

    public record DemoProps(
            String repoUrl,
            boolean prewarmEnabled
    ) {
    }

    public record CorsProps(
            String allowedOrigins
    ) {
        public List<String> allowedOriginList() {
            if (allowedOrigins == null || allowedOrigins.isBlank()) {
                return List.of("http://localhost:3000");
            }
            return List.of(allowedOrigins.split(",")).stream()
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .toList();
        }
    }
}
