package com.fieldnotes.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "repository_snapshots")
public class SnapshotEntity {

    @Id
    public UUID id;

    @Column(name = "repository_id", nullable = false)
    public UUID repositoryId;

    @Column(name = "commit_sha", length = 64)
    public String commitSha;

    @Column(name = "revision_ref", length = 160)
    public String revisionRef;

    @Column(name = "is_historical", nullable = false)
    public boolean isHistorical;

    @Column(nullable = false, length = 32)
    public String status;

    @Column(nullable = false, length = 32)
    public String stage;

    @Column(name = "progress_pct", nullable = false)
    public int progressPct;

    @Column(name = "commits_analyzed", nullable = false)
    public int commitsAnalyzed;

    @Column(name = "commits_total_truncated", nullable = false)
    public boolean commitsTotalTruncated;

    @Column(name = "issues_analyzed", nullable = false)
    public int issuesAnalyzed;

    @Column(name = "prs_analyzed", nullable = false)
    public int prsAnalyzed;

    @Column(name = "files_indexed", nullable = false)
    public int filesIndexed;

    @Column(name = "tarball_parsed", nullable = false)
    public boolean tarballParsed;

    @Column(name = "retry_count", nullable = false)
    public int retryCount;

    @Column(name = "commits_with_files_count", nullable = false)
    public int commitsWithFilesCount;

    @Column(name = "commits_missing_timestamp_count", nullable = false)
    public int commitsMissingTimestampCount;

    @Column(name = "cancelled_at")
    public Instant cancelledAt;

    @Column(name = "rate_limit_remaining")
    public Integer rateLimitRemaining;

    @Column(name = "rate_limit_limit")
    public Integer rateLimitLimit;

    @Column(name = "rate_limit_reset_at")
    public Instant rateLimitResetAt;

    @Column(name = "idempotency_key", length = 180)
    public String idempotencyKey;

    @Column(name = "error_code", length = 64)
    public String errorCode;

    @Column(name = "error_message", columnDefinition = "TEXT")
    public String errorMessage;

    @Column(name = "provenance_json", nullable = false, columnDefinition = "TEXT")
    public String provenanceJson = "{}";

    @Column(name = "started_at", nullable = false)
    public Instant startedAt;

    @Column(name = "completed_at")
    public Instant completedAt;
}
