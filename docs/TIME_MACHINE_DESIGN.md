# FIELDNOTES Time Machine — Architecture & Design Specification (V2 Target)

> **Guiding Rule:** Never pretend current repository files reconstruct historical architecture. Every historical revision shown in the Time Machine must come from that exact revision's GitHub tree SHA / tarball SHA (or a previously captured snapshot tied to that exact commit SHA).

## 1. Product Goal

Allow engineers to select two distinct repository revisions (`baseRef` and `targetRef` — either previously stored snapshots, GitHub release tags, or explicit commit SHAs) and compare:

- **Added, removed, and resized districts** (file count, byte mass, language shift).
- **Changed dependency pathways** (added/removed/re-weighted static import edges between modules).
- **Historical contributor activity delta** (commits authored within the interval between `baseRef` and `targetRef`).
- **Structural shifts** (changes in district boundary roles such as `LEAF -> HUB`, centrality delta, and ownership concentration shift).

## 2. GitHub APIs & Data Sources

| Need | GitHub REST Endpoint | Cost (per comparison) | Caching Strategy |
| --- | --- | --- | --- |
| Resolve tag/branch/SHA | `GET /repos/{o}/{r}/commits/{ref}` | 1 req / ref | Permanent once resolved to full 40-char SHA |
| Historical file tree | `GET /repos/{o}/{r}/git/trees/{sha}?recursive=1` | 1 req / ref | **Immutable — cache permanently by SHA** |
| Historical static imports | `GET /repos/{o}/{r}/tarball/{sha}` | 1 req / ref | Cache parsed edge map by SHA (do NOT store raw archive) |
| Commit & file diff between refs | `GET /repos/{o}/{r}/compare/{base}...{head}` | 1 req (max 250 commits, 300 files) | **Immutable — cache permanently by `base...head` SHA pair** |
| Release tag picker | `GET /repos/{o}/{r}/tags?per_page=50` | 1 req | ETag conditional GET (1 hr TTL) |

## 3. Rate-Limit-Conscious Budget

- **Snapshot-to-snapshot comparison (best case — already captured):** **0–1 GitHub API calls** (reads persisted `repository_snapshots` directly from PostgreSQL/H2; optional 1 `compare` call for interval commit summary).
- **Tag-to-tag cold comparison (unauthenticated 60 req/hr limit):**
  - Resolve 2 tags -> 2 reqs (or 0 if already resolved via `/tags`)
  - Fetch 2 immutable trees -> 2 reqs
  - Fetch 1 `compare` endpoint -> 1 req
  - Optional: fetch 2 tarballs for exact static import diff -> **2 reqs** (opt-in toggle when remaining budget >= 12)
  - **Total: 5 reqs (structural diff) or 7 reqs (with exact import diff)** — easily affordable even unauthenticated!
- **Large repository safeguard:** If a revision's tarball exceeds `maxTarballBytes` or `maxDecompressedTarballBytes`, mark that side `tarballParsed = false` and emit an explicit warning (`"Import diff unavailable for {sha}; comparing district structure only."`) — never infer historical imports from the current `HEAD` branch!

## 4. Data Model Additions (Planned `V3__time_machine.sql`)

```sql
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
```

## 5. Planned REST API Contract

- `GET  /api/v1/repositories/{owner}/{repo}/revisions` — List stored snapshots + GitHub tags eligible for comparison.
- `POST /api/v1/repositories/{owner}/{repo}/compare` — Body `{ "baseRef": "...", "targetRef": "...", "includeImports": true }`. Reuses existing snapshots if present; otherwise enqueues bounded revision-snapshot jobs.
- `GET  /api/v1/repositories/{owner}/{repo}/comparisons/{comparisonId}` — Returns structured `SnapshotDiffResult`.

## 6. Diff Semantics & Implemented Prototype

A pure, unit-tested diff engine (`com.fieldnotes.analysis.SnapshotDiffEngine`) is included in V1.1 so the comparison contract is verified before UI work begins:

- **District status:** `ADDED` (only in target), `REMOVED` (only in base), `MODIFIED` (fileCount, bytes, or primaryLanguage changed), `UNCHANGED`.
- **Edge status:** Only computed when `base.tarballParsed && target.tarballParsed` (`importDiffValid = true`). Otherwise `edgeChanges` is explicitly empty and provenance explains why.
- **Ownership delta:** Computed strictly from each snapshot's windowed commit analysis (`topAuthorShareDelta`, `busFactor50Delta`).

## 7. Non-Fabrication Guardrails

1. If a snapshot lacks `commitSha`, it cannot participate in revision-pinned comparisons.
2. When GitHub's `/compare` endpoint reports `total_commits > 250` or `files.length == 300`, set `diffTruncated = true` and surface the cap in the UI.
3. Never synthesize an earlier architecture by "replaying" current files backwards by `lastModifiedAt` — deleted/renamed files would vanish and produce a misleading illusion of history.
