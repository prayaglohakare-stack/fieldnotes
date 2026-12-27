# FIELDNOTES 0.1.0 — Cross-Repository Validation & Performance Report

Generated on `2026-12-27` using the `local` Spring profile (H2 in PostgreSQL compatibility mode + in-memory cache), Java 21, and real GitHub REST API data.

## Live Cross-Repository Matrix (All 5 Ecosystems Verified)

| Language | Repository | Status | Cold/Cached Time | Files | Commits (Enriched) | Districts | Import Edges | Diagnostics & Findings |
| --- | --- | --- | ---: | ---: | ---: | ---: | ---: | --- |
| Java | `jenkinsci/harbor-plugin` | `PARTIAL` | 0.28s (cached) | 187 | 190 (`12`) | 18 | 37 | `java: 109`, `4` unresolved internal imports, `1` unsupported file. `HUB`: `client`, `service`, `domain`. |
| TypeScript | `sindresorhus/is` | `PARTIAL` | 0.11s (cached) | 19 | 268 (`0`) | 4 | 1 | Symlink guard triggered (`Skipped 1 symlink/unsafe archive entries`). |
| Python | `pallets/click` | `PARTIAL` | 20.66s (first) / 0.01s (cached) | 234 | 300 (`12`) | 7 | 2 | `py: 145`, `0` unresolved, `1` unsupported file. Verifies V2.1 `src/<pkg>` layout fix (`0 → 2` edges). |
| Go | `go-chi/chi` | `PARTIAL` | 56.14s (live, auth) | 113 | 300 (`12`) | 5 | 2 | `go: 91`, `0` unresolved, `0` unsupported. Local `go.mod` imports resolved cleanly. |
| Rust | `dtolnay/anyhow` | `PARTIAL` | 38.21s (live, auth) | 54 | 300 (`12`) | 4 | 0 | `rs: 37`, `7` unresolved `crate::` references flagged honestly (single-crate `src/` layout). |

Authenticated quota after Go + Rust + Python validation: **`4,946 / 5,000` remaining**.

## Live Time Machine Verification

- Repository: `jenkinsci/harbor-plugin`
- Comparison: `26.v796cec4912cc` (`796cec4`, `74` files) → `160.v8855b_68f3869` (`8855b68`, `184` files)
- Commits between: `134` | `importDiffValid: true`
- Modules: `+5` added (`harbor/domain`, `harbor/service`, `harbor/security`, `harbor/webhook`, `src/spotbugs`), `−0` removed, `Δ12` modified
- Files: `+116` added, `−6` removed, `1` unique Git blob-SHA rename, `38` modified
- Dependency edges: `+26` added, `−0` removed, `4` modified

## Benchmark Workload (Exact Scope)

Test: `V2_1HardeningAndBenchmarksTest.benchmarksLargeMonorepoGraphGenerationAndSnapshotDiff`
- **Workload:** Synthetic in-memory input of `4,000` TypeScript files across `80` monorepo packages (`packages/mod-0`..`packages/mod-79`), `79` dependency edges, and a file-level diff containing `160` removed files.
- **Measured stages:** `DistrictGrouper.group()` + `CartographicLayoutEngine.layout()` (80 iterations) + `ArchitecturalIntelligenceEngine.analyze()` + `SnapshotDiffEngine.diff()`.
- **Does NOT include:** GitHub HTTP download time, tarball decompression, or database I/O.
- **Measured total (latest full suite):** **`224 ms`** (range `171–224 ms` across runs).

## Tested vs. Untested Release Matrix (`0.1.0`)

| Area | Status | Notes |
| --- | --- | --- |
| Backend unit + SpringBootTest suite (`mvn -B test`) | **Tested (41/41 passing)** | Java 21, Flyway `V1`–`V3` on H2 PG-mode |
| Frontend (`typecheck`, Vitest, `next build`) | **Tested (9/9 + 7 routes)** | Next.js 15.5.31, TypeScript strict |
| Live GitHub ingestion (Java, TS, Python, Go, Rust) | **Tested live** | Real APIs, zero fabricated metrics |
| Live unauthenticated `429` rate-limit handling | **Tested live** | Returned clean `429 GITHUB_RATE_LIMITED` |
| Firefox UI verification (desktop `1440×900` & mobile `390×844`) | **Tested live** | Zero console errors; screenshots in `docs/screenshots/` |
| `docker compose config` static validation | **Tested (valid)** | YAML, service graph & env vars validated |
| `docker compose up --build` (PostgreSQL 16 + Redis 7 runtime) | **`UNTESTED`** | Docker daemon socket returned `permission denied` in this environment |
| Live external large monorepo (e.g., `vercel/next.js`) | **`UNTESTED`** | Synthetic `4,000`-file / `80`-package benchmark ran in `224 ms` |
| GitHub Actions CI (`.github/workflows/ci.yml`) | **`UNTESTED`** | No git remote configured yet; executes on push to GitHub |
| Public cloud deployment | **`UNTESTED`** | Requires target hosting environment & optional read-only `GITHUB_TOKEN` |
