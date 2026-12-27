package com.fieldnotes.ingestion;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.stereotype.Component;

@Component
public class GitHubRateLimitTracker {

    public record RateLimitSnapshot(
            Integer limit,
            Integer remaining,
            Instant resetAt,
            Instant updatedAt
    ) {
        public boolean isExhausted() {
            return remaining != null && remaining <= 0 && resetAt != null && resetAt.isAfter(Instant.now());
        }
    }

    private final AtomicReference<RateLimitSnapshot> latest = new AtomicReference<>(
            new RateLimitSnapshot(null, null, null, null)
    );

    public void record(String limitHeader, String remainingHeader, String resetHeader) {
        Integer limit = parseInt(limitHeader);
        Integer remaining = parseInt(remainingHeader);
        Long resetEpoch = parseLong(resetHeader);
        if (limit == null && remaining == null && resetEpoch == null) {
            return;
        }
        RateLimitSnapshot current = latest.get();
        latest.set(new RateLimitSnapshot(
                limit != null ? limit : current.limit(),
                remaining != null ? remaining : current.remaining(),
                resetEpoch != null ? Instant.ofEpochSecond(resetEpoch) : current.resetAt(),
                Instant.now()
        ));
    }

    public RateLimitSnapshot snapshot() {
        return latest.get();
    }

    private Integer parseInt(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private Long parseLong(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}
