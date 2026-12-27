# Spec: FIELDNOTES — The Living Atlas of Open Source — V2

## Objective

FIELDNOTES is a full-stack software archaeology and technical cartography platform that turns any public GitHub repository into an interactive, explorable world backed by real GitHub data.

Initial demonstration repository: `https://github.com/jenkinsci/harbor-plugin` (real GitHub data: Java Maven Jenkins plugin, ~249 files, 109 `.java` sources, 6 contributors, 100+ commits, 94 issues/PRs).

Core user-facing modules:
1. **The Atlas** — Interactive Three.js 3D cartographic visualization of repository directories/modules as elevated districts, real parsed import/dependency pathways as curved arcs, zoom/pan/orbit/select/inspect, plus an accessible DOM district index.
2. **The Timeline** — D3.js historical visualization of actual commit cadence, contributor additions, and district activity over time with interactive time scrubbing synced to the Atlas elevation/highlighting.
3. **The Human Map** — D3.js force/chord/bipartite collaboration network showing contributor relationships, module ownership concentration (bus-factor risk), and activity windows derived from real commit histories.
4. **Unfinished Business** — Transparent, rule-based analyzer surfacing open issues, stale PRs, high-churn/low-bus-factor districts, documentation gaps, and entry-point contribution opportunities with explicit heuristic formulas and source citations (no invented facts).
5. **Field Report** — Shareable, permalinked repository monograph summarizing project identity, architectural districts, timeline dynamics, contributor constellations, unfinished signals, and opportunity heuristics, with printable CSS layout and JSON/Markdown export.

## Assumptions

1. **Docker/PostgreSQL/Redis locally**: This host currently does not have `docker`, `postgres`, or `redis` installed. The project will ship a complete production `docker-compose.yml` (`postgres:16-alpine`, `redis:7-alpine`, `backend`, `frontend`) with `.env.example` and Spring Boot `docker` profile, plus a `local` Spring profile using H2 (PostgreSQL compatibility mode) and Spring in-memory `SimpleCacheManager` so the full stack compiles, tests, and runs live on this machine.
2. **GitHub Authentication**: Works out of the box unauthenticated (60 req/hr budget, ~8–10 reqs per repository via tarball-based dependency extraction + conditional `ETag` caching) and automatically elevates to 5,000 req/hr when `GITHUB_TOKEN` is supplied via environment variable.
3. **Java Runtime**: Targets Java 21 (`JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64`), Maven 3.9, Spring Boot 3.4.x.
4. **Frontend Stack**: Next.js 15 (App Router), TypeScript (strict), Tailwind CSS v4, Three.js, D3.js v7.
5. **No fake statistics**: Every number, edge, district metric, contributor link, issue, and heuristic signal comes from real GitHub API data stored in PostgreSQL/H2. When data is truncated or capped by rate limits, the UI explicitly displays the provenance and coverage notice.

## Tech Stack

| Layer | Technology |
| --- | --- |
| Frontend | Next.js 15 (App Router), React 19, TypeScript 5, Tailwind CSS v4 |
| 3D Cartography | Three.js (vanilla WebGL canvas wrapped in dedicated React module + OrbitControls) |
| 2D Data Viz | D3.js v7 (scales, time brush, force graph, chord/matrix, area charts) |
| Backend | Java 21, Spring Boot 3.4.x (Web, Data JPA, Validation, Cache, Actuator, WebClient/RestClient) |
| Persistence | PostgreSQL 16 + Flyway migrations (`docker`/`prod` profile); H2 in PG mode (`local`/`test` profile) |
| Caching | Redis 7 (`docker`/`prod` profile); Spring `ConcurrentMapCache` (`local`/`test` profile) |
| Infrastructure | Dockerfiles (multi-stage), `docker-compose.yml`, `.env.example`, GitHub Actions-ready scripts |
| Verification | JUnit 5 + Mockito + SpringBootTest + MockWebServer; Vitest + TypeScript `tsc --noEmit` + Next build; Playwright MCP (Firefox) |

## Architecture

```
┌─────────────────────────────────────────────────────────────────────────┐
│                    Next.js 15 Frontend (port 3000)                      │
│  ┌──────────────┐ ┌──────────────┐ ┌──────────────┐ ┌────────────────┐  │
│  │  The Atlas   │ │ The Timeline │ │  Human Map   │ │  Field Report  │  │
│  │  (Three.js)  │ │   (D3.js)    │ │   (D3.js)    │ │  + Unfinished  │  │
│  └──────┬───────┘ └──────┬───────┘ └──────┬───────┘ └───────┬────────┘  │
│         └────────────────┴────────────────┴─────────────────┘           │
│                     Typed REST Client & Polling                         │
└───────────────────────────────────┬─────────────────────────────────────┘
                                    │ HTTP/JSON (/api/v1/...)
┌───────────────────────────────────▼─────────────────────────────────────┐
│                   Spring Boot 3.4 Backend (port 8080)                   │
│  ┌────────────────┐  ┌─────────────────────┐  ┌──────────────────────┐  │
│  │ REST API Layer │  │ Analysis Orchestr.  │  │  Ingestion Layer     │  │
│  │ Repos, Jobs,   │  │ Async Executor,     │  │  GitHubRestClient,   │  │
│  │ Atlas, Report  │  │ District/Edge/BusF/ │  │  RateLimitGuard,     │  │
│  └───────┬────────┘  │ Heuristic Analyzers │  │  TarballParser       │  │
│          │           └──────────┬──────────┘  └──────────┬───────────┘  │
│          │                      │                        │              │
│  ┌───────▼──────────────────────▼────────┐  ┌────────────▼───────────┐  │
│  │  PostgreSQL 16 (Flyway) / H2 (local)  │  │  Redis 7 / Local Cache │  │
│  └───────────────────────────────────────┘  └────────────────────────┘  │
└───────────────────────────────────┬─────────────────────────────────────┘
                                    │ HTTPS (REST + Tarball + ETag)
                                    ▼
                           GitHub Public API
```

Logical package separation (backend):
- `com.fieldnotes.api` — REST controllers, DTOs, validation, global `@RestControllerAdvice` error envelope.
- `com.fieldnotes.ingestion` — GitHub REST client, URL parser, rate-limit tracker, ETag store, safe tarball extractor (path-traversal & size-bounded).
- `com.fieldnotes.analysis` — Pure, unit-testable analyzers: `DistrictGrouper`, `DependencyExtractor` (Java/TS/JS/Python imports), `TimelineAggregator`, `ContributorNetworkBuilder`, `OwnershipAnalyzer`, `UnfinishedBusinessEvaluator`.
- `com.fieldnotes.persistence` — JPA entities, repositories, Flyway SQL migrations.
- `com.fieldnotes.service` — `AnalysisJobService`, `RepositoryQueryService`, `SnapshotCacheService`, startup demo pre-warmer.
- `com.fieldnotes.config` — Profile-aware Redis/local cache config, async executor, CORS, HTTP client, security headers.

## Data Model (PostgreSQL / Flyway `V1__init.sql`)

1. `repositories`: `id` (UUID PK), `owner`, `name`, `full_name` (UNIQUE), `html_url`, `description`, `default_branch`, `primary_language`, `license_spdx`, `topics_json`, `stars_count`, `forks_count`, `open_issues_count`, `repo_size_kb`, `created_at_gh`, `updated_at_gh`, `pushed_at_gh`, `last_analyzed_at`, `created_at`.
2. `repository_snapshots`: `id` (UUID PK), `repository_id` (FK), `commit_sha`, `status` (`QUEUED|RUNNING|COMPLETED|FAILED|PARTIAL`), `stage` (e.g., `METADATA|TREE|DEPENDENCIES|COMMITS|ISSUES|ANALYZING|DONE`), `progress_pct`, `commits_analyzed`, `commits_total_truncated` (bool), `issues_analyzed`, `prs_analyzed`, `files_indexed`, `tarball_parsed` (bool), `rate_limit_remaining`, `rate_limit_limit`, `rate_limit_reset_at`, `error_message`, `started_at`, `completed_at`, `provenance_json` (exact API endpoints/caps/warnings).
3. `districts`: `id` (UUID PK), `snapshot_id` (FK), `district_key` (e.g. `harbor/client`), `display_name`, `path_prefix`, `district_kind` (`SOURCE|TEST|RESOURCES|DOCS|INFRA|ROOT`), `file_count`, `total_bytes`, `commit_count`, `primary_language`, `dominant_author`, `ownership_share` (0–1), `contributor_count`, `last_modified_at`, `pos_x`, `pos_z`, `elevation`, `radius`, `color_token`, `top_files_json`.
4. `district_edges`: `id` (UUID PK), `snapshot_id` (FK), `source_district_key`, `target_district_key`, `edge_kind` (`IMPORT|CO_CHANGE`), `weight`, `evidence_json` (actual sample file-to-file import lines or shared commit SHAs).
5. `commits`: `id` (UUID PK), `snapshot_id` (FK), `sha`, `author_login`, `author_name`, `committed_at`, `message_summary`, `files_changed_count`, `additions`, `deletions`, `district_keys_json` (nullable when list-only commit endpoint used without detail fetch; enriched via tarball/sampled stats carefully respecting rate budget).
6. `contributors`: `id` (UUID PK), `snapshot_id` (FK), `login`, `avatar_url`, `html_url`, `commit_count`, `first_commit_at`, `last_commit_at`, `primary_district_key`, `district_breakdown_json`.
7. `contributor_edges`: `id` (UUID PK), `snapshot_id` (FK), `source_login`, `target_login`, `weight`, `shared_districts_json`.
8. `work_items`: `id` (UUID PK), `snapshot_id` (FK), `gh_number`, `item_type` (`ISSUE|PR`), `state` (`OPEN|CLOSED|MERGED`), `title`, `html_url`, `author_login`, `labels_json`, `comments_count`, `is_draft`, `created_at_gh`, `updated_at_gh`, `closed_at_gh`, `age_days`, `idle_days`.
9. `signals`: `id` (UUID PK), `snapshot_id` (FK), `category` (`STALE_ISSUE|STALE_PR|BUS_FACTOR|GOOD_FIRST_OPPORTUNITY|DOCS_GAP|CHURN_HOTSPOT|REVIEW_BOTTLENECK`), `severity` (`INFO|WATCH|ATTENTION`), `title`, `explanation`, `heuristic_rule` (exact threshold formula used), `evidence_json` (item numbers, district keys, SHAs, exact computed numbers), `target_url`.
10. `github_http_cache`: `cache_key` (PK), `etag`, `response_body`, `expires_at`, `updated_at` (persistent conditional GET backup alongside Redis so rate limits stay protected across restarts).

## Backend API Contracts (`/api/v1`)

Consistent error envelope on every non-2xx response:
```json
{
  "error": {
    "code": "INVALID_REPOSITORY_URL",
    "message": "Provide a valid public GitHub repository URL such as https://github.com/owner/repo",
    "details": {}
  }
}
```

Endpoints:
- `GET  /api/v1/health` — Backend status, active profile, cache backend, GitHub auth mode (`authenticated|unauthenticated`), live rate-limit summary.
- `GET  /api/v1/repositories` — List analyzed repositories (`?page=1&pageSize=20`), including default demo repository status.
- `POST /api/v1/repositories/analyze` — Body `{ "url": "https://github.com/owner/repo", "forceRefresh": false }`. Accepts optional `Idempotency-Key` header. Validates URL strictly (`github.com/{owner}/{repo}` only; no arbitrary host/SSRF). Returns `202 Accepted` (or `200 OK` if fresh cached snapshot exists and `!forceRefresh`) with `{ "repositoryId", "snapshotId", "status", "stage", "progressPct", "pollUrl" }`.
- `GET  /api/v1/analyses/{snapshotId}` — Job status, stage, progressPct, rate-limit status, provenance warnings, error message if failed.
- `GET  /api/v1/repositories/{owner}/{repo}/atlas` — Repository metadata + snapshot provenance + districts (with deterministic cartographic coordinates & real metrics) + dependency/co-change edges + file sample inspector metadata.
- `GET  /api/v1/repositories/{owner}/{repo}/atlas/districts/{districtKey}` — Deep district inspection (top files, languages, recent commits touching it when available, inbound/outbound import evidence, owning contributors).
- `GET  /api/v1/repositories/{owner}/{repo}/timeline` — Query `?granularity=week|month`. Returns time-bucketed commit counts, unique authors, cumulative commits, milestone events (releases/tags + notable issues/PR closures), and per-period commit list.
- `GET  /api/v1/repositories/{owner}/{repo}/humans` — Contributors list, district ownership concentration (Herfindahl / top-author share / bus-factor metric), collaboration edges between contributors sharing districts/PR threads, and activity sparklines.
- `GET  /api/v1/repositories/{owner}/{repo}/unfinished` — Open issues, open PRs, recently closed/merged counts, transparent heuristic signals (`heuristicRule`, `evidence`), and filterable contribution opportunities.
- `GET  /api/v1/repositories/{owner}/{repo}/report` — Complete, self-contained Field Report document (supports `?format=json|markdown` plus JSON for the rendered shareable web monograph).
- `GET  /api/v1/repositories/{owner}/{repo}/intelligence` — Documented, formula-backed dependency centrality, per-district ownership/bus-factor/HHI, change hotspots, cross-module coupling, and architectural boundary roles (`FOUNDATION|HUB|ADAPTER|LEAF|ISOLATED|TEST_HARNESS|NON_CODE`).
- `POST /api/v1/analyses/{snapshotId}/cancel` — Cooperative cancellation of an active `QUEUED`/`RUNNING` analysis (`CANCELLED`).

### V1.1 Data Correctness & Reliability Guarantees
- Flyway `V2__v1_1_data_correctness.sql` makes `commits.committed_at` nullable (never fabricated with `Instant.now()`), tracks `commits_with_files_count`, `commits_missing_timestamp_count`, `retry_count`, `cancelled_at`, `work_items.review_comments_count`, `work_items.merged_at_gh`, and per-district intelligence columns.
- Dedicated `SnapshotPersistenceService` ensures every `@Transactional` boundary runs through a real Spring AOP proxy.
- `ContributorNetworkBuilder` computes ownership metrics strictly from windowed `commitCount` (never mixing lifetime GitHub contributions).
- `TarballDependencyParser` enforces decompressed byte ceilings (`maxDecompressedTarballBytes`) and archive-entry limits (`maxArchiveEntries`), supports Java/Kotlin/TS/JS/Python/Go/Rust, and explicitly reports `unresolvedInternalImports` and `unsupportedLanguageFiles`.
- Bounded `ThreadPoolExecutor` + `ArrayBlockingQueue` rejects overflow cleanly with HTTP `429 QUEUE_FULL`.
- `StartupReconciler` marks orphaned `QUEUED`/`RUNNING` jobs from prior crashes as `FAILED` (`INTERRUPTED_BY_RESTART`).
### V2 Evidence & Confidence + Time Machine
- `EvidenceModel` attaches `dataSource`, `sampleSize`, `populationSize`, `coveragePct`, `analysisWindow`, `confidence` (`HIGH|MEDIUM|LOW|NONE`), `relationshipType` (`OBSERVED|PARTIALLY_OBSERVED|INFERRED`), and explicit caveat `note` to Atlas, Human Map, Intelligence, Field Report, and Time Machine payloads.
- Flyway `V3__time_machine.sql` adds `revision_ref`, `is_historical`, `snapshot_files` (with exact Git `blob_sha`), and `snapshot_comparisons`.
- New endpoints: `GET /revisions`, `POST /revisions/snapshot`, `POST /compare`, `GET /comparisons/{comparisonId}`, and `GET /atlas?sha={commitSha}`.
- `SnapshotDiffEngine` detects added/removed/modified/renamed files (strictly via matching Git blob SHA), added/removed/modified modules (with boundary role transitions), dependency edge deltas (only when both revisions parsed tarballs), language byte-mass deltas, and contributor deltas between immutable SHAs.

## Design & Visualization System (Two-Pass Plan)

### Palette Tokens
- `--canvas-obsidian`: `#101316` — deep drafting-table slate charcoal (canvas & app background)
- `--surface-basalt`: `#171B20` — quiet instrument panels & inspector drawer
- `--surface-graphite`: `#1F252C` — elevated interactive rows & active tabs
- `--rule-iron`: `#2B333C` — single-pixel architectural hairlines
- `--ink-parchment`: `#E8E3D5` — warm archival primary text
- `--ink-pewter`: `#9BA3AB` — secondary metadata ink (contrast >= 5.8:1 on basalt)
- `--accent-brass`: `#C89B54` — surveyor's brass for active focus, selected district, compass markings
- `--accent-verdigris`: `#5CA49A` — copper-teal for real import pathways & steady activity
- `--accent-cinnabar`: `#C8604B` — rust-red reserved for unresolved issues, stale PRs & bus-factor alerts

### Typography
- Editorial/Plate Headings: `Newsreader` (serif, optical size, restrained weights 400/500)
- UI & Body: `IBM Plex Sans` (crisp technical humanist, weights 400/500/600)
- Coordinates/SHAs/Tabular Numerals: `IBM Plex Mono` (`font-variant-numeric: tabular-nums`, strictly for technical identifiers, timestamps, metrics — never decorative labels)

### Visualization Plan
1. **The Atlas (Three.js)**:
   - Isometric-leaning perspective camera with damped `OrbitControls` (zoom, pan, rotate, reset view, keyboard shortcuts).
   - Polar survey grid & engraved compass rings drawn with subtle low-opacity lines (`#2B333C` / `#C89B54`).
   - Districts rendered as layered terraced topographic prisms (radial/force-positioned deterministically by kind & dependency gravity): footprint area encodes `file_count`, height encodes normalized `total_bytes + commit_count`, brass rim marks selection, subtle cinnabar beacon marks districts with `ATTENTION` signals.
   - Real `IMPORT` edges rendered as graceful elevated quadratic Bezier arcs in verdigris (`#5CA49A`) with animated directional signal pulse only when selected or hovered (respects `prefers-reduced-motion`).
   - Interactive raycasting hover tooltip + click-to-inspect archival drawer showing real files, inbound/outbound import evidence, owner concentration, and related signals.
   - Accessible DOM twin ("Directory Index" toggle) so every district & edge is keyboard-navigable and screen-reader accessible.
2. **The Timeline (D3.js)**:
   - Interactive area + stem histogram of actual commits bucketed by week/month, layered with milestone markers (tags/releases/major merges).
   - Interactive D3 brush scrubber that filters the active time window and updates the commit ledger & contributor pulse live.
3. **The Human Map (D3.js)**:
   - Force-directed constellation graph of contributors linked by shared district work, plus an interactive bipartite/matrix view mapping contributors × districts to make ownership concentration and bus-factor gaps immediately legible.
4. **Unfinished Business**:
   - Editorial dossier grouping open issues, open PRs, and heuristic signals with expandable "Why this signal?" transparency panels showing exact rule thresholds and linked GitHub URLs.
5. **Field Report**:
   - Shareable permalink route `/atlas/[owner]/[repo]/report` formatted like an archival observatory monograph, with clean print stylesheet (`@media print`) and JSON/Markdown download buttons.

### Pass-2 Critique (Anti-Template Check)
- Rejected: marketing landing page hero, purple gradients, glassmorphic cards, ALL-CAPS tracked eyebrow spam, fake metrics, decorative ungrounded particle fields, `→` suffixes on buttons.
- Adjusted: First-run opens immediately onto `jenkinsci/harbor-plugin` as a live observatory plate with an unobtrusive locator bar to switch repositories. Boldness is spent solely on the Three.js topographic Atlas and its warm brass/verdigris/cinnabar cartography; surrounding panels remain flat, quiet, hairline-ruled archival surfaces.

## Project Structure

```
fieldnotes/
├── SPEC.md
├── tasks/
│   ├── plan.md
│   └── todo.md
├── docker-compose.yml
├── .env.example
├── README.md
├── backend/
│   ├── Dockerfile
│   ├── pom.xml
│   └── src/
│       ├── main/java/com/fieldnotes/
│       │   ├── FieldnotesApplication.java
│       │   ├── config/
│       │   ├── api/
│       │   ├── ingestion/
│       │   ├── analysis/
│       │   ├── persistence/
│       │   └── service/
│       ├── main/resources/
│       │   ├── application.yml
│       │   ├── application-docker.yml
│       │   ├── application-local.yml
│       │   └── db/migration/V1__init.sql
│       └── test/java/com/fieldnotes/
└── frontend/
    ├── Dockerfile
    ├── package.json
    ├── next.config.ts
    ├── tsconfig.json
    ├── src/
    │   ├── app/
    │   │   ├── layout.tsx
    │   │   ├── globals.css
    │   │   ├── page.tsx
    │   │   └── atlas/[owner]/[repo]/
    │   │       ├── page.tsx
    │   │       ├── timeline/page.tsx
    │   │       ├── humans/page.tsx
    │   │       ├── unfinished/page.tsx
    │   │       └── report/page.tsx
    │   ├── components/
    │   │   ├── shell/
    │   │   ├── atlas/
    │   │   ├── timeline/
    │   │   ├── humans/
    │   │   ├── unfinished/
    │   │   └── report/
    │   ├── lib/
    │   │   ├── api.ts
    │   │   ├── types.ts
    │   │   └── format.ts
    │   └── test/
    └── vitest.config.ts
```

## Commands

```bash
# Backend (Java 21)
cd backend && JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 mvn test
cd backend && JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 mvn spring-boot:run -Dspring-boot.run.profiles=local

# Frontend
cd frontend && npm run typecheck && npm test && npm run build
cd frontend && npm run dev

# Full Docker stack (requires Docker Engine + Compose)
cp .env.example .env && docker compose up --build
```

## Testing Strategy

- **Backend Unit Tests (JUnit 5 + Mockito)**: `GitHubUrlParser`, `DistrictGrouper`, `DependencyExtractor` (real Java/TS/Python import samples), `TarballExtractor` (zip-slip/path-traversal protection), `TimelineAggregator`, `ContributorNetworkBuilder`, `UnfinishedBusinessEvaluator`.
- **Backend Integration Tests (`@SpringBootTest` + local H2 + MockWebServer)**: GitHub REST pagination, ETag conditional caching, rate-limit `403`/`429` handling, full analysis job pipeline, REST API response contracts and error envelopes.
- **Frontend Tests (Vitest + Testing Library)**: URL parser/validator, formatting helpers, inspector/signal/report components, error & rate-limit state rendering.
- **Browser Verification (Playwright MCP, Firefox)**: Verify `/` auto-loads `jenkinsci/harbor-plugin`, test Atlas interaction/selection/index toggle, Timeline brush, Human Map interaction, Unfinished Business filters, Field Report rendering/export, mobile (`390x844`) & desktop (`1440x900`) viewports, zero console errors, clean network status.

## Boundaries

- **Always**: Validate GitHub URLs strictly against `github.com/{owner}/{repo}`; sanitize tarball paths against zip-slip; enforce tarball byte & file-count limits; store provenance alongside every snapshot; display transparent rules for heuristics; keep tests green; honor `prefers-reduced-motion`.
- **Ask first**: Deleting user data, pushing to remote git, changing Docker/Postgres schema after V1 ships.
- **Never**: Invent fake repo metrics, hardcode fake demo data as live data, expose `GITHUB_TOKEN`, bypass rate limits, weaken/skip failing tests, install or launch Chrome/Chromium (use Firefox via Playwright MCP).

## Success Criteria

1. `POST /api/v1/repositories/analyze` accepts `https://github.com/jenkinsci/harbor-plugin` (and other public GitHub repos), runs asynchronously, tracks live progress, caches snapshots, and persists real data.
2. All 5 views (`Atlas`, `Timeline`, `Human Map`, `Unfinished Business`, `Field Report`) render real `jenkinsci/harbor-plugin` data with zero fabricated statistics and explicit provenance notices.
3. Three.js Atlas displays actual module districts (e.g., `harbor/client`, `harbor/service`, `harbor/action`, `harbor/domain`, `src/test`) with real parsed Java import edges, smooth orbit/zoom/pan, hover/click inspection, and an accessible keyboard/DOM index.
4. Backend unit + integration tests pass under Java 21 Maven; frontend typecheck, Vitest, and Next.js production build pass.
5. Verified live in Firefox via Playwright MCP at desktop & mobile viewports with zero console errors.
6. Dockerfiles, `docker-compose.yml` (Postgres 16 + Redis 7 + Backend + Frontend), `.env.example`, and `README.md` are complete and documented (noting Docker runtime is `UNTESTED` on this host if Docker isn't installed).

## Out of Scope (Deferred to V2)

- Private repository OAuth flow / GitHub App installation tokens.
- Server-side `git clone` for full git blame history beyond REST API budget.
- Multi-repository side-by-side comparison mode.
- Collaborative annotations / saved user accounts.
- Automated vector/LLM code summarization (all V1 signals are deterministic, inspectable heuristics).

## Open Questions

1. Local runtime without Docker: Proceed with the `docker` (PostgreSQL 16 + Redis 7) + `local` (H2 PG-mode + in-memory cache) dual-profile architecture so we can run and verify the real app live right now?
2. **No automatic startup ingestion**: V1 keeps startup repository-agnostic (`FIELDNOTES_PREWARM_ENABLED=false` by default). Ingestion runs only when a user submits a GitHub repository URL or explicitly selects **Explore a demonstration** (`jenkinsci/harbor-plugin`). Cached snapshots are listed on `/` and reused via stale-while-revalidate.
3. Do you plan to supply a `GITHUB_TOKEN` in `.env`, or should we optimize tightly for unauthenticated 60 req/hr first (already ~8–10 reqs per repo via tarball + ETag caching)?
