# FIELDNOTES Architecture

## Overview

FIELDNOTES separates data ingestion, deterministic analysis, persistence, and visualization so that every metric shown in the UI traces directly to a recorded GitHub API response and an explicit evidence-confidence record.

```mermaid
flowchart LR
    User["Browser User"] --> Next["Next.js 15 Frontend (Three.js + D3.js)"]
    Next -->|REST /api/v1| API["Spring Boot 3.5 API (Java 21)"]
    API --> Jobs["AnalysisJobService (Bounded ThreadPoolExecutor)"]
    Jobs --> GH["GitHubRestClient (ETag + Retry + RateLimit)"]
    Jobs --> Tar["TarballDependencyParser (Zip-Slip & Bomb Guards)"]
    Jobs --> Engine["Analyzers (District, Layout, Timeline, Human, Intel, Evidence, Diff)"]
    Jobs --> Persist["SnapshotPersistenceService (@Transactional)"]
    TM["TimeMachineService"] --> GH
    TM --> Tar
    TM --> Engine
    TM --> Persist
    Persist --> DB[("PostgreSQL 16 (docker) / H2 PG-mode (local)")]
    API --> Cache[("Redis 7 (docker) / In-Memory (local)")]
    GH --> HttpCache[("github_http_cache (ETag & immutable SHAs)")]
    GH --> GitHub["GitHub Public REST API"]
```

## Module Boundaries

### Backend (`backend/src/main/java/com/fieldnotes/`)
- `api/` — REST controllers (`FieldnotesController`), uniform JSON error envelope (`ApiErrorResponse`, `GlobalExceptionHandler`), validated request DTOs.
- `ingestion/` — `GitHubUrlParser` (SSRF-safe allowlist), `GitHubRateLimitTracker`, `GitHubRestClient` (conditional GET, immutable SHA caching, bounded transient retries), `TarballDependencyParser` (Java/Kotlin, TS/JS, Python, Go, Rust with bomb/entry/symlink guards).
- `analysis/` — Pure, deterministic, unit-tested engines:
  - `DistrictPathClassifier` & `DistrictGrouper`
  - `CartographicLayoutEngine` (concentric strata + edge-gravity layout)
  - `TimelineAggregator` (honest quiet-period gap filling, nullable dates excluded)
  - `ContributorNetworkBuilder` (strictly windowed ownership, never mixes lifetime totals)
  - `ArchitecturalIntelligenceEngine` (centrality, boundary roles, HHI/bus factor, hotspots)
  - `UnfinishedBusinessEvaluator` (rule-based signals with formulas and evidence)
  - `EvidenceModel` (sample size, coverage %, confidence, observed vs inferred)
  - `SnapshotDiffEngine` (unique 1-to-1 Git blob SHA rename detection, ambiguity warnings, role/edge/language deltas)
- `service/` — `AnalysisJobService` (bounded queue, cancellation, coalescing), `SnapshotPersistenceService` (real Spring AOP `@Transactional` boundaries), `StartupReconciler` (`INTERRUPTED_BY_RESTART`), `TimeMachineService`, `RepositoryQueryService`.
- `cache/` — Storage-agnostic `SnapshotCache` interface with `InMemorySnapshotCache` (`local`) and `RedisSnapshotCache` (`docker`).
- `persistence/` — JPA entities, repositories, and Flyway migrations (`V1__init.sql`, `V2__v1_1_data_correctness.sql`, `V3__time_machine.sql`).

### Frontend (`frontend/src/`)
- `app/` — Next.js 15 App Router pages (`/`, `/atlas/[owner]/[repo]`, `/timeline`, `/time-machine`, `/humans`, `/unfinished`, `/report`).
- `components/atlas/` — Three.js `AtlasCanvas` (LOD labels, GPU resource disposal, diff overlay, WebGL-free 2D SVG fallback), `DistrictInspector`, `DirectoryIndex`.
- `components/timemachine/` — `TimeMachineWorkspace` (era timeline strip, revision scrubbing, Compare Eras overlay, diff ledger tabs).
- `components/timeline/` & `components/humans/` — D3.js v7 interactive brush timeline, force-directed constellation graph, and 12-month cadence matrix.
- `components/shell/` — `ObservatoryHeader`, `PlateNav`, `RepositorySurveyGuard`, `StatusNotice`, and `EvidenceStrip`.
