-- V2 Time Machine schema: revision-pinned historical snapshots, file-level blob tracking
-- (enabling exact SHA-based rename detection), and persisted snapshot comparisons.
-- Compatible with both PostgreSQL 16 and H2 (MODE=PostgreSQL).

ALTER TABLE repository_snapshots ADD COLUMN revision_ref VARCHAR(160);
ALTER TABLE repository_snapshots ADD COLUMN is_historical BOOLEAN NOT NULL DEFAULT FALSE;

CREATE INDEX idx_snapshots_repo_sha ON repository_snapshots(repository_id, commit_sha);

CREATE TABLE snapshot_files (
    id           UUID PRIMARY KEY,
    snapshot_id  UUID NOT NULL REFERENCES repository_snapshots(id) ON DELETE CASCADE,
    path         VARCHAR(600) NOT NULL,
    district_key VARCHAR(200) NOT NULL,
    size_bytes   BIGINT NOT NULL DEFAULT 0,
    blob_sha     VARCHAR(64)
);

CREATE INDEX idx_snapshot_files_snapshot ON snapshot_files(snapshot_id);

CREATE TABLE snapshot_comparisons (
    id                 UUID PRIMARY KEY,
    repository_id      UUID NOT NULL REFERENCES repositories(id) ON DELETE CASCADE,
    base_snapshot_id   UUID NOT NULL REFERENCES repository_snapshots(id) ON DELETE CASCADE,
    target_snapshot_id UUID NOT NULL REFERENCES repository_snapshots(id) ON DELETE CASCADE,
    base_commit_sha    VARCHAR(64) NOT NULL,
    target_commit_sha  VARCHAR(64) NOT NULL,
    commits_between    INTEGER,
    diff_truncated     BOOLEAN NOT NULL DEFAULT FALSE,
    import_diff_valid  BOOLEAN NOT NULL DEFAULT FALSE,
    diff_json          TEXT NOT NULL,
    created_at         TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_comparison_pair UNIQUE (base_snapshot_id, target_snapshot_id)
);

CREATE INDEX idx_comparisons_repo ON snapshot_comparisons(repository_id, created_at DESC);
