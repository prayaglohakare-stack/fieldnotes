package com.fieldnotes.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "snapshot_comparisons")
public class SnapshotComparisonEntity {

    @Id
    public UUID id;

    @Column(name = "repository_id", nullable = false)
    public UUID repositoryId;

    @Column(name = "base_snapshot_id", nullable = false)
    public UUID baseSnapshotId;

    @Column(name = "target_snapshot_id", nullable = false)
    public UUID targetSnapshotId;

    @Column(name = "base_commit_sha", nullable = false, length = 64)
    public String baseCommitSha;

    @Column(name = "target_commit_sha", nullable = false, length = 64)
    public String targetCommitSha;

    @Column(name = "commits_between")
    public Integer commitsBetween;

    @Column(name = "diff_truncated", nullable = false)
    public boolean diffTruncated;

    @Column(name = "import_diff_valid", nullable = false)
    public boolean importDiffValid;

    @Column(name = "diff_json", nullable = false, columnDefinition = "TEXT")
    public String diffJson;

    @Column(name = "created_at", nullable = false)
    public Instant createdAt;
}
