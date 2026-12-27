# Implementation Plan: FIELDNOTES V1.1 — Credibility, Reliability & Intelligence

Source spec: [SPEC.md](../SPEC.md)
Time Machine design: [docs/TIME_MACHINE_DESIGN.md](../docs/TIME_MACHINE_DESIGN.md)

## Overview

V1.1 hardens FIELDNOTES from a strong V1 atlas into a technically credible, analytically trustworthy, and operationally resilient repository analysis platform — without changing the established observatory visual identity.

## Audit Findings Being Resolved

1. **Contributor-to-district attribution (`AnalysisJobService`)**: Previously passed `List.of()` for every commit's `districtKeys`. V1.1 performs rate-limit-conscious commit-detail enrichment (immutable SHA-keyed permanent cache in `github_http_cache`, configurable budget `maxCommitDetailFetches`) so real commit-to-district maps, dominant authors, and district bus factors are populated with explicit coverage reporting (`commitsWithFilesCount / commitsAnalyzed`).
2. **Windowed vs lifetime ownership mixing (`ContributorNetworkBuilder`)**: Previously fell back from `commitCount` to `githubContributions` when calculating `topAuthorShare`, `hhiConcentration`, and `busFactor50`. V1.1 strictly separates windowed ownership metrics (from analyzed commits only) from lifetime GitHub contribution counts.
3. **Fabricated commit timestamps (`AnalysisJobService`, `V2__v1_1_data_correctness.sql`)**: Previously substituted `Instant.now()` when a commit timestamp was missing/unparseable. V1.1 stores `committed_at` as nullable, excludes undated commits from timeline buckets, and reports `commitsMissingTimestampCount` explicitly in snapshot provenance.
4. **Bypassed `@Transactional` boundaries (`AnalysisJobService`)**: Previously called `persistSnapshotArtifacts`, `updateProgress`, and `markFailed` via `this.` self-invocation. V1.1 extracts a dedicated Spring bean `SnapshotPersistenceService` so every transaction boundary executes through a real Spring AOP proxy.
5. **Issue vs PR review metrics (`AnalysisJobService`, `UnfinishedBusinessEvaluator`)**: Previously relied only on `/issues?state=all` (`comments` field, which is conversation comments, not code review comments, and lacks reliable PR draft/review metadata). V1.1 fetches `/pulls?state=all` directly for authoritative `merged_at`, `draft`, and `closed_at` fields, stores `review_comments_count` separately, keeps `comments_count` labeled explicitly as conversation comments, and avoids claiming "zero code reviews" when inline reviews were not fetched.
6. **Static import extraction transparency (`TarballDependencyParser`)**: Extends coverage to Go local imports and Rust `crate::`/`mod` + Python absolute intra-repo imports, while explicitly tracking `unresolvedInternalImports`, `unsupportedLanguageFiles`, `languageCoverage`, and exact skip counters (`skippedUnsafeEntries`, `skippedOversizedFiles`).

## Phase Execution Order

- **Phase 1 (Data Correctness)**: Flyway `V2`, `SnapshotPersistenceService`, nullable commit timestamps, strict windowed ownership math, commit-detail district attribution (SHA-cached), authoritative `/pulls` ingestion, expanded `TarballDependencyParser` with unresolved/unsupported counters, regression tests.
- **Phase 2 (Ingestion Reliability)**: Total decompressed tarball byte limit & archive-entry limit (anti tar-bomb), bounded `ThreadPoolExecutor` + `ArrayBlockingQueue` + `QUEUE_FULL` (`429`), cooperative cancellation endpoint `POST /api/v1/analyses/{snapshotId}/cancel`, startup orphan reconciliation (`INTERRUPTED_BY_RESTART`), transient HTTP retry (`502/503/504`/IO) with backoff.
- **Phase 3 (Architectural Intelligence)**: `ArchitecturalIntelligenceEngine` computing documented, formula-backed dependency centrality (PageRank-free normalized degree + fan-in/fan-out ratio), per-district ownership/bus-factor/HHI, change hotspots, cross-module coupling matrix, and architectural boundary roles (`FOUNDATION|HUB|ADAPTER|LEAF|ISOLATED|TEST_HARNESS|NON_CODE`). Exposed at `GET /api/v1/repositories/{owner}/{repo}/intelligence` and surfaced quietly inside existing Inspector & Unfinished views.
- **Phase 4 (Time Machine Design)**: Architecture specification documented in [docs/TIME_MACHINE_DESIGN.md](../docs/TIME_MACHINE_DESIGN.md) plus a pure, unit-tested `SnapshotDiffEngine` prototype defining structural diff contracts (strictly never fabricating historical trees from current data).
- **Phase 5 (Verification & Testing)**: Regression tests covering concurrency, queue rejection, cancellation, restart reconciliation, adversarial/zip-bomb tarballs, missing timestamps, contributor attribution, ownership consistency, import limitations, and snapshot diffing. Full Maven + Vitest + typecheck + Next build + live smoke check.
