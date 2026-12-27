# FIELDNOTES — The Living Atlas of Open Source

[![CI](https://github.com/prayaglohakare-stack/fieldnotes/actions/workflows/ci.yml/badge.svg)](https://github.com/prayaglohakare-stack/fieldnotes/actions/workflows/ci.yml)

FIELDNOTES transforms any public GitHub repository into an interactive, archival observatory grounded strictly in real GitHub API data.

![FIELDNOTES Observatory Home](docs/screenshots/home.png)

> *"Every repository has a story. Its commits are footprints, its contributors are constellations, its dependencies are pathways, and its unresolved issues are unfinished conversations."*

## Observatory Plates

1. **The Atlas (Three.js)** — Directories and modules projected onto concentric survey strata (`SOURCE` basin, `TEST`/`RESOURCES` terrace, `DOCS`/`INFRA` outer ring). Curved verdigris arcs represent **real static import pathways** parsed from the repository tarball. Includes LOD label rendering, layer/search filtering, hover/click inspection, GPU disposal on transitions, a WebGL-free 2D SVG fallback, and a keyboard-accessible Directory Index.
2. **The Timeline (D3.js)** — Commit cadence histogram, cumulative growth curve, quiet-period visibility, GitHub release milestones, and an interactive horizontal brush window filtering the commit ledger.
3. **The Time Machine (Three.js + Diff Engine)** — Compare any two immutable commit SHAs directly inside the Atlas: added modules glow in verdigris, modified in brass, removed ghost in cinnabar, with changed dependency arcs, exact 1-to-1 Git blob SHA rename detection (duplicate SHAs flagged honestly as ambiguous!), language byte-mass deltas, and contributor activity between SHAs.
4. **The Human Map (D3.js)** — Force-directed contributor constellation, strictly windowed ownership metrics (never mixing lifetime GitHub totals), bus factor (50%), HHI concentration, and a 12-month activity matrix.
5. **Unfinished Business** — Deterministic rule engine auditing open issues, pull requests (issue-level conversation comments explicitly separated from inline code review comments), bus-factor concentration, documentation gaps, and architectural hubs.
6. **Field Report** — Shareable permalink monograph with `@media print` styling, JSON download, and live Markdown export.

Every analytical view carries an expandable **Evidence & Confidence** ledger stating exact data sources, sample/population coverage (e.g., `12/190 · 6.3% · LOW`), analysis window, and observed-vs-inferred classification.

![Time Machine 3-Year Evolution](docs/screenshots/time-machine.png)

## Architecture

See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) for the full system diagram and module boundaries, [docs/API.md](docs/API.md) for the `/api/v1` REST contract, [docs/SECURITY.md](docs/SECURITY.md) for the security audit summary, and [docs/TIME_MACHINE_DESIGN.md](docs/TIME_MACHINE_DESIGN.md) for revision-diff design details.

```mermaid
flowchart LR
    User["Browser"] --> Next["Next.js 15 + Three.js + D3.js"]
    Next -->|REST /api/v1| API["Spring Boot 3.5 (Java 21)"]
    API --> GH["GitHubRestClient (ETag + Retry + SHA Cache)"]
    API --> Tar["TarballDependencyParser (Java/TS/Py/Go/Rust)"]
    API --> Persist[("PostgreSQL 16 (docker) / H2 PG-mode (local)")]
    API --> Cache[("Redis 7 (docker) / In-Memory (local)")]
```

## Quick Start (`local` Profile — No Docker Required)

**Prerequisites:** Java 21, Maven 3.9+, Node.js 22+.

```bash
# 1. Backend (H2 PostgreSQL-compatibility mode + in-memory cache)
cd backend
mvn spring-boot:run -Dspring-boot.run.profiles=local

# 2. Frontend
cd frontend
npm install
npm run dev
```

Open `http://localhost:3000`. Enter any public GitHub URL (`https://github.com/owner/repo` or `owner/repo`), or select **Explore a demonstration** to load `jenkinsci/harbor-plugin`. No repository is ingested automatically on startup; cached snapshots are reused across visits.

### Optional GitHub Token
Unauthenticated mode works out of the box (60 req/hr). Copy `.env.example` to `.env` and add a read-only `GITHUB_TOKEN` to lift the limit to 5,000 req/hr. Never commit `.env`.

## Docker Compose (`docker` Profile — PostgreSQL 16 + Redis 7)

```bash
cp .env.example .env
docker compose up --build
```

| Environment / Check | Status | Notes |
| --- | --- | --- |
| GitHub Actions CI (`.github/workflows/ci.yml`) | **PASSING** | Verified on `main` ([run #52078704335](https://github.com/prayaglohakare-stack/fieldnotes/actions/runs/52078704335)) |
| Backend tests (`mvn -B test`) | **PASSING** | `41/41` passing locally and in CI |
| Frontend tests (`npm test`) | **PASSING** | `9/9` passing locally and in CI |
| TypeScript typecheck (`npm run typecheck`) | **PASSING** | Clean (`0` errors) locally and in CI |
| Next.js production build (`npm run build`) | **PASSING** | All routes built locally and in CI |
| `local` profile (H2 PG-mode + in-memory cache) | **Verified live** | Live Java, TS, Python, Go & Rust validation |
| `docker` config (`docker compose config`) | **Validated statically** | YAML, service graph, healthchecks & env mapping verified |
| `docker` runtime HTTP API & frontend (PG 16 + Redis 7) | **Verified live (HTTP)** | Authenticated `/health`, all 9 `/api/v1` endpoints, and all 7 frontend routes returned HTTP `200` for cached `jenkinsci/harbor-plugin` |
| `docker` container restart persistence & CLI checks | **`UNTESTED`** | `docker ps`, logs, and container restart persistence were not directly verified (`docker.sock` permission denied in the verification session) |
| Public cloud deployment | **`UNTESTED`** | Intentionally deferred beyond `v0.1.0` |

## Ingestion Limits & Rate-Limit Behavior

| Guardrail | Default | Env Variable |
| --- | ---: | --- |
| Commit pagination cap | `3` pages (`300` commits) | `FIELDNOTES_MAX_COMMIT_PAGES` |
| Issue/PR pagination cap | `2` pages (`200` items) | `FIELDNOTES_MAX_ISSUE_PAGES` |
| Commit-detail file attribution cap (SHA-cached) | `12` commits | `FIELDNOTES_MAX_COMMIT_DETAIL_FETCHES` |
| Compressed tarball download cap | `50 MB` | `FIELDNOTES_MAX_TARBALL_BYTES` |
| Decompressed tarball byte cap (tar-bomb guard) | `100 MB` | `FIELDNOTES_MAX_DECOMPRESSED_TARBALL_BYTES` |
| Archive entry cap | `15,000` entries | `FIELDNOTES_MAX_ARCHIVE_ENTRIES` |
| Parsed source files cap | `2,000` files | `FIELDNOTES_MAX_PARSED_SOURCE_FILES` |
| Bounded analysis queue | `core=2, max=4, queue=16` | `FIELDNOTES_ANALYSIS_*` |

Unauthenticated mode (`60 req/hr`) defers commit-detail enrichment when remaining quota drops below `15` and returns HTTP `429 GITHUB_RATE_LIMITED` with reset timestamp when exhausted. See [docs/VALIDATION_REPORT.md](docs/VALIDATION_REPORT.md) for exact live results and benchmark scope (`4,000` synthetic files / `80` districts / `79` edges processed in `224 ms` in memory, excluding network and DB I/O).

## Verification & Benchmarking

```bash
# Backend unit, integration, edge-case & 4,000-file benchmark tests
cd backend && mvn -B test

# Frontend typecheck, Vitest unit tests & production build
cd frontend && npm run typecheck && npm test && npm run build

# Cross-repository live validation harness (requires running backend)
python3 scripts/validate_repos.py
```

## Contributing & License

Contributions are welcome — see [CONTRIBUTING.md](CONTRIBUTING.md). Released under the [MIT License](LICENSE).
