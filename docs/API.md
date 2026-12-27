# FIELDNOTES REST API Reference (`/api/v1`)

All non-2xx responses use a single structured error envelope:

```json
{
  "error": {
    "code": "INVALID_REPOSITORY_URL",
    "message": "Only public github.com repository URLs are supported.",
    "details": {}
  }
}
```

## Endpoints

| Method | Path | Purpose | Status Codes |
| --- | --- | --- | --- |
| `GET` | `/api/v1/health` | Service status, active Spring profiles, cache backend, live GitHub rate limit | `200` |
| `GET` | `/api/v1/repositories?page=1&pageSize=20` | Paginated list of analyzed repositories and latest snapshots | `200` |
| `POST` | `/api/v1/repositories/analyze` | Queue or reuse a snapshot (`{ "url", "forceRefresh" }`). Honors `Idempotency-Key`. | `200` (cached), `202` (queued), `422`, `429` (`QUEUE_FULL` / rate limited) |
| `GET` | `/api/v1/analyses/{snapshotId}` | Live status, stage, progress %, coverage counts, error details | `200`, `404` |
| `POST` | `/api/v1/analyses/{snapshotId}/cancel` | Cooperatively cancel an active `QUEUED`/`RUNNING` survey | `200`, `404` |
| `GET` | `/api/v1/repositories/{owner}/{repo}/atlas?sha={commitSha}` | Repository metadata, snapshot, `evidence[]`, districts, static import edges (optional pinned historical `sha`) | `200`, `404`, `409` |
| `GET` | `/api/v1/repositories/{owner}/{repo}/atlas/districts?key={districtKey}` | Deep district inspection with inbound/outbound import evidence & signals | `200`, `404` |
| `GET` | `/api/v1/repositories/{owner}/{repo}/timeline?granularity=month\|week` | Bucketed commits (zero quiet periods filled), release milestones, commit ledger | `200`, `404` |
| `GET` | `/api/v1/repositories/{owner}/{repo}/humans` | Contributors, windowed ownership summary, edge basis, `evidence[]`, collaboration edges | `200`, `404` |
| `GET` | `/api/v1/repositories/{owner}/{repo}/intelligence` | Dependency centrality, boundary roles, per-district ownership/bus-factor, hotspots, documented formulas, `evidence[]` | `200`, `404` |
| `GET` | `/api/v1/repositories/{owner}/{repo}/unfinished` | Open issues/PRs (with separate `commentsCount` vs `reviewCommentsCount`), explainable signals | `200`, `404` |
| `GET` | `/api/v1/repositories/{owner}/{repo}/report?format=json\|markdown` | Complete shareable Field Report monograph | `200`, `404` |
| `GET` | `/api/v1/repositories/{owner}/{repo}/revisions` | Cached pinned snapshots, GitHub tags, and recent comparisons | `200`, `404` |
| `POST` | `/api/v1/repositories/{owner}/{repo}/revisions/snapshot` | Snapshot an exact tag/branch/SHA (`{ "ref", "includeImports" }`) | `200`, `404` (`REVISION_NOT_FOUND`), `422`, `429` |
| `POST` | `/api/v1/repositories/{owner}/{repo}/compare` | Compare two immutable revisions (`{ "baseRef", "targetRef", "includeImports" }`) | `200`, `404`, `422` (`SAME_REVISION`), `429` |
| `GET` | `/api/v1/repositories/{owner}/{repo}/comparisons/{comparisonId}` | Retrieve persisted structural comparison | `200`, `404` |
