CREATE TABLE repositories (
    id                UUID PRIMARY KEY,
    owner             VARCHAR(100) NOT NULL,
    name              VARCHAR(140) NOT NULL,
    full_name         VARCHAR(250) NOT NULL UNIQUE,
    html_url          VARCHAR(512) NOT NULL,
    description       TEXT,
    default_branch    VARCHAR(140) NOT NULL DEFAULT 'main',
    primary_language  VARCHAR(100),
    license_spdx      VARCHAR(64),
    topics_json       TEXT NOT NULL DEFAULT '[]',
    languages_json    TEXT NOT NULL DEFAULT '{}',
    stars_count       INTEGER NOT NULL DEFAULT 0,
    forks_count       INTEGER NOT NULL DEFAULT 0,
    open_issues_count INTEGER NOT NULL DEFAULT 0,
    repo_size_kb      INTEGER NOT NULL DEFAULT 0,
    created_at_gh     TIMESTAMP WITH TIME ZONE,
    updated_at_gh     TIMESTAMP WITH TIME ZONE,
    pushed_at_gh      TIMESTAMP WITH TIME ZONE,
    last_analyzed_at  TIMESTAMP WITH TIME ZONE,
    created_at        TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE repository_snapshots (
    id                      UUID PRIMARY KEY,
    repository_id           UUID NOT NULL REFERENCES repositories(id) ON DELETE CASCADE,
    commit_sha              VARCHAR(64),
    status                  VARCHAR(32) NOT NULL,
    stage                   VARCHAR(32) NOT NULL,
    progress_pct            INTEGER NOT NULL DEFAULT 0,
    commits_analyzed        INTEGER NOT NULL DEFAULT 0,
    commits_total_truncated BOOLEAN NOT NULL DEFAULT FALSE,
    issues_analyzed         INTEGER NOT NULL DEFAULT 0,
    prs_analyzed            INTEGER NOT NULL DEFAULT 0,
    files_indexed           INTEGER NOT NULL DEFAULT 0,
    tarball_parsed          BOOLEAN NOT NULL DEFAULT FALSE,
    rate_limit_remaining    INTEGER,
    rate_limit_limit        INTEGER,
    rate_limit_reset_at     TIMESTAMP WITH TIME ZONE,
    idempotency_key         VARCHAR(180),
    error_code              VARCHAR(64),
    error_message           TEXT,
    provenance_json         TEXT NOT NULL DEFAULT '{}',
    started_at              TIMESTAMP WITH TIME ZONE NOT NULL,
    completed_at            TIMESTAMP WITH TIME ZONE
);

CREATE INDEX idx_snapshots_repo_started ON repository_snapshots(repository_id, started_at DESC);
CREATE INDEX idx_snapshots_status ON repository_snapshots(status);
CREATE UNIQUE INDEX idx_snapshots_idempotency_key ON repository_snapshots(idempotency_key);

CREATE TABLE districts (
    id                   UUID PRIMARY KEY,
    snapshot_id          UUID NOT NULL REFERENCES repository_snapshots(id) ON DELETE CASCADE,
    district_key         VARCHAR(200) NOT NULL,
    display_name         VARCHAR(200) NOT NULL,
    path_prefix          VARCHAR(300) NOT NULL,
    district_kind        VARCHAR(32) NOT NULL,
    file_count           INTEGER NOT NULL DEFAULT 0,
    total_bytes          BIGINT NOT NULL DEFAULT 0,
    commit_count         INTEGER NOT NULL DEFAULT 0,
    primary_language     VARCHAR(100),
    dominant_author      VARCHAR(140),
    ownership_share      DOUBLE PRECISION NOT NULL DEFAULT 0.0,
    contributor_count    INTEGER NOT NULL DEFAULT 0,
    attention_signal_cnt INTEGER NOT NULL DEFAULT 0,
    last_modified_at     TIMESTAMP WITH TIME ZONE,
    pos_x                DOUBLE PRECISION NOT NULL DEFAULT 0.0,
    pos_z                DOUBLE PRECISION NOT NULL DEFAULT 0.0,
    elevation            DOUBLE PRECISION NOT NULL DEFAULT 1.0,
    radius               DOUBLE PRECISION NOT NULL DEFAULT 1.0,
    color_token          VARCHAR(32) NOT NULL,
    top_files_json       TEXT NOT NULL DEFAULT '[]',
    languages_json       TEXT NOT NULL DEFAULT '{}',
    CONSTRAINT uq_district_snapshot_key UNIQUE (snapshot_id, district_key)
);

CREATE INDEX idx_districts_snapshot ON districts(snapshot_id);

CREATE TABLE district_edges (
    id                  UUID PRIMARY KEY,
    snapshot_id         UUID NOT NULL REFERENCES repository_snapshots(id) ON DELETE CASCADE,
    source_district_key VARCHAR(200) NOT NULL,
    target_district_key VARCHAR(200) NOT NULL,
    edge_kind           VARCHAR(32) NOT NULL,
    weight              INTEGER NOT NULL DEFAULT 1,
    evidence_json       TEXT NOT NULL DEFAULT '[]'
);

CREATE INDEX idx_district_edges_snapshot ON district_edges(snapshot_id);

CREATE TABLE commits (
    id                  UUID PRIMARY KEY,
    snapshot_id         UUID NOT NULL REFERENCES repository_snapshots(id) ON DELETE CASCADE,
    sha                 VARCHAR(64) NOT NULL,
    author_login        VARCHAR(140),
    author_name         VARCHAR(200) NOT NULL,
    author_avatar_url   VARCHAR(512),
    committed_at        TIMESTAMP WITH TIME ZONE NOT NULL,
    message_summary     TEXT NOT NULL,
    html_url            VARCHAR(512),
    district_keys_json  TEXT NOT NULL DEFAULT '[]',
    CONSTRAINT uq_commit_snapshot_sha UNIQUE (snapshot_id, sha)
);

CREATE INDEX idx_commits_snapshot_time ON commits(snapshot_id, committed_at DESC);

CREATE TABLE contributors (
    id                      UUID PRIMARY KEY,
    snapshot_id             UUID NOT NULL REFERENCES repository_snapshots(id) ON DELETE CASCADE,
    login                   VARCHAR(140) NOT NULL,
    display_name            VARCHAR(200),
    avatar_url              VARCHAR(512),
    html_url                VARCHAR(512),
    commit_count            INTEGER NOT NULL DEFAULT 0,
    github_contributions    INTEGER NOT NULL DEFAULT 0,
    first_commit_at         TIMESTAMP WITH TIME ZONE,
    last_commit_at          TIMESTAMP WITH TIME ZONE,
    primary_district_key    VARCHAR(200),
    district_breakdown_json TEXT NOT NULL DEFAULT '{}',
    monthly_activity_json   TEXT NOT NULL DEFAULT '{}',
    CONSTRAINT uq_contributor_snapshot_login UNIQUE (snapshot_id, login)
);

CREATE INDEX idx_contributors_snapshot ON contributors(snapshot_id);

CREATE TABLE contributor_edges (
    id                    UUID PRIMARY KEY,
    snapshot_id           UUID NOT NULL REFERENCES repository_snapshots(id) ON DELETE CASCADE,
    source_login          VARCHAR(140) NOT NULL,
    target_login          VARCHAR(140) NOT NULL,
    weight                INTEGER NOT NULL DEFAULT 1,
    shared_districts_json TEXT NOT NULL DEFAULT '[]'
);

CREATE INDEX idx_contributor_edges_snapshot ON contributor_edges(snapshot_id);

CREATE TABLE work_items (
    id             UUID PRIMARY KEY,
    snapshot_id    UUID NOT NULL REFERENCES repository_snapshots(id) ON DELETE CASCADE,
    gh_number      INTEGER NOT NULL,
    item_type      VARCHAR(16) NOT NULL,
    state          VARCHAR(16) NOT NULL,
    title          TEXT NOT NULL,
    html_url       VARCHAR(512) NOT NULL,
    author_login   VARCHAR(140),
    labels_json    TEXT NOT NULL DEFAULT '[]',
    comments_count INTEGER NOT NULL DEFAULT 0,
    is_draft       BOOLEAN NOT NULL DEFAULT FALSE,
    created_at_gh  TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at_gh  TIMESTAMP WITH TIME ZONE NOT NULL,
    closed_at_gh   TIMESTAMP WITH TIME ZONE,
    age_days       INTEGER NOT NULL DEFAULT 0,
    idle_days      INTEGER NOT NULL DEFAULT 0,
    CONSTRAINT uq_work_item_snapshot_num UNIQUE (snapshot_id, gh_number)
);

CREATE INDEX idx_work_items_snapshot_state ON work_items(snapshot_id, state);

CREATE TABLE signals (
    id             UUID PRIMARY KEY,
    snapshot_id    UUID NOT NULL REFERENCES repository_snapshots(id) ON DELETE CASCADE,
    category       VARCHAR(48) NOT NULL,
    severity       VARCHAR(16) NOT NULL,
    title          VARCHAR(300) NOT NULL,
    explanation    TEXT NOT NULL,
    heuristic_rule TEXT NOT NULL,
    evidence_json  TEXT NOT NULL DEFAULT '{}',
    target_url     VARCHAR(512)
);

CREATE INDEX idx_signals_snapshot ON signals(snapshot_id);

CREATE TABLE milestones (
    id          UUID PRIMARY KEY,
    snapshot_id UUID NOT NULL REFERENCES repository_snapshots(id) ON DELETE CASCADE,
    tag_name    VARCHAR(140) NOT NULL,
    title       VARCHAR(300) NOT NULL,
    kind        VARCHAR(32) NOT NULL,
    occurred_at TIMESTAMP WITH TIME ZONE NOT NULL,
    html_url    VARCHAR(512),
    commit_sha  VARCHAR(64)
);

CREATE INDEX idx_milestones_snapshot ON milestones(snapshot_id);

CREATE TABLE github_http_cache (
    cache_key     VARCHAR(512) PRIMARY KEY,
    etag          VARCHAR(256),
    response_body TEXT NOT NULL,
    expires_at    TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at    TIMESTAMP WITH TIME ZONE NOT NULL
);
