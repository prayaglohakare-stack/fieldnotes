package com.fieldnotes.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fieldnotes.analysis.*;
import com.fieldnotes.api.FieldnotesException;
import com.fieldnotes.cache.SnapshotCache;
import com.fieldnotes.config.FieldnotesProperties;
import com.fieldnotes.ingestion.*;
import com.fieldnotes.persistence.*;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * Orchestrates bounded, cancellable asynchronous repository ingestion with
 * real transactional boundaries (via SnapshotPersistenceService), immutable
 * SHA-cached commit-detail attribution, authoritative PR/issue ingestion,
 * and transparent architectural intelligence analysis.
 */
@Service
public class AnalysisJobService {

    private static final Logger log = LoggerFactory.getLogger(AnalysisJobService.class);
    private static final List<String> READY_STATUSES = List.of("COMPLETED", "PARTIAL");
    private static final int MIN_REMAINING_FOR_COMMIT_DETAILS = 15;

    public record EnqueueResult(
            UUID repositoryId,
            UUID snapshotId,
            String fullName,
            String status,
            String stage,
            int progressPct,
            boolean cached,
            boolean revalidating,
            String pollUrl
    ) {
    }

    public record CancelResult(UUID snapshotId, String status, boolean cancelled) {
    }

    private final FieldnotesProperties properties;
    private final GitHubRestClient gitHubClient;
    private final GitHubRateLimitTracker rateLimitTracker;
    private final TarballDependencyParser tarballParser;
    private final SnapshotCache snapshotCache;
    private final SnapshotPersistenceService persistenceService;
    private final JsonSupport json;
    private final ExecutorService executor;

    private final RepositoryJpaRepository repoRepo;
    private final SnapshotJpaRepository snapshotRepo;

    private final ConcurrentHashMap<String, UUID> inFlightByRepo = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, Future<?>> futuresBySnapshot = new ConcurrentHashMap<>();
    private final Set<UUID> cancelledSnapshots = ConcurrentHashMap.newKeySet();

    public AnalysisJobService(
            FieldnotesProperties properties,
            GitHubRestClient gitHubClient,
            GitHubRateLimitTracker rateLimitTracker,
            TarballDependencyParser tarballParser,
            SnapshotCache snapshotCache,
            SnapshotPersistenceService persistenceService,
            JsonSupport json,
            ExecutorService analysisExecutor,
            RepositoryJpaRepository repoRepo,
            SnapshotJpaRepository snapshotRepo
    ) {
        this.properties = properties;
        this.gitHubClient = gitHubClient;
        this.rateLimitTracker = rateLimitTracker;
        this.tarballParser = tarballParser;
        this.snapshotCache = snapshotCache;
        this.persistenceService = persistenceService;
        this.json = json;
        this.executor = analysisExecutor;
        this.repoRepo = repoRepo;
        this.snapshotRepo = snapshotRepo;
    }

    public EnqueueResult enqueue(String rawUrl, boolean forceRefresh, String idempotencyKey) {
        GitHubRepoRef ref = GitHubUrlParser.parse(rawUrl);

        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            Optional<SnapshotEntity> existingByKey = snapshotRepo.findByIdempotencyKey(idempotencyKey.trim());
            if (existingByKey.isPresent()) {
                SnapshotEntity snap = existingByKey.get();
                RepositoryEntity repo = repoRepo.findById(snap.repositoryId).orElseThrow();
                if (!repo.fullName.equalsIgnoreCase(ref.fullName())) {
                    throw new FieldnotesException(
                            "IDEMPOTENCY_KEY_REUSED",
                            "Idempotency-Key was already used for a different repository (" + repo.fullName + ").",
                            HttpStatus.UNPROCESSABLE_ENTITY
                    );
                }
                return toEnqueueResult(repo, snap, false, false);
            }
        }

        RepositoryEntity repo = repoRepo.findByFullNameIgnoreCase(ref.fullName())
                .orElseGet(() -> createRepositoryRow(ref));

        Optional<SnapshotEntity> readyOpt = snapshotRepo
                .findTopByRepositoryIdAndIsHistoricalFalseAndStatusInOrderByCompletedAtDescStartedAtDesc(repo.id, READY_STATUSES);

        Duration freshTtl = Duration.ofMinutes(Math.max(1, properties.snapshot().freshTtlMinutes()));
        Duration staleTtl = Duration.ofHours(Math.max(1, properties.snapshot().staleTtlHours()));
        Instant now = Instant.now();

        if (!forceRefresh && readyOpt.isPresent()) {
            SnapshotEntity ready = readyOpt.get();
            Instant completedAt = ready.completedAt != null ? ready.completedAt : ready.startedAt;
            Duration age = Duration.between(completedAt, now);

            if (age.compareTo(freshTtl) <= 0) {
                return toEnqueueResult(repo, ready, true, false);
            }
            if (age.compareTo(staleTtl) <= 0) {
                try {
                    scheduleIfIdle(repo, null);
                } catch (FieldnotesException ex) {
                    log.info("Skipping stale-while-revalidate refresh for {}: {}", repo.fullName, ex.getMessage());
                    return toEnqueueResult(repo, ready, true, false);
                }
                return toEnqueueResult(repo, ready, true, true);
            }
        }

        UUID existingJob = inFlightByRepo.get(repo.fullName.toLowerCase(Locale.ROOT));
        if (existingJob != null) {
            Optional<SnapshotEntity> running = snapshotRepo.findById(existingJob);
            if (running.isPresent()) {
                return toEnqueueResult(repo, running.get(), false, false);
            }
        }

        SnapshotEntity snap = scheduleIfIdle(repo, idempotencyKey);
        return toEnqueueResult(repo, snap, false, false);
    }

    public CancelResult cancel(UUID snapshotId) {
        SnapshotEntity snap = snapshotRepo.findById(snapshotId)
                .orElseThrow(() -> new FieldnotesException("SNAPSHOT_NOT_FOUND", "Analysis snapshot not found.", HttpStatus.NOT_FOUND));

        if ("COMPLETED".equals(snap.status) || "PARTIAL".equals(snap.status) || "FAILED".equals(snap.status) || "CANCELLED".equals(snap.status)) {
            return new CancelResult(snapshotId, snap.status, "CANCELLED".equals(snap.status));
        }

        cancelledSnapshots.add(snapshotId);
        Future<?> future = futuresBySnapshot.remove(snapshotId);
        if (future != null) {
            future.cancel(true);
        }
        persistenceService.markCancelled(snapshotId);
        return new CancelResult(snapshotId, "CANCELLED", true);
    }

    public void prewarmAsyncIfNeeded(String demoUrl) {
        try {
            enqueue(demoUrl, false, null);
        } catch (Exception ex) {
            log.warn("Async demo pre-warm could not enqueue {} ({})", demoUrl, ex.getMessage());
        }
    }

    private SnapshotEntity scheduleIfIdle(RepositoryEntity repo, String idempotencyKey) {
        String key = repo.fullName.toLowerCase(Locale.ROOT);
        SnapshotEntity snap = new SnapshotEntity();
        snap.id = UUID.randomUUID();
        snap.repositoryId = repo.id;
        snap.status = "QUEUED";
        snap.stage = "QUEUED";
        snap.progressPct = 5;
        snap.idempotencyKey = (idempotencyKey != null && !idempotencyKey.isBlank()) ? idempotencyKey.trim() : null;
        snap.startedAt = Instant.now();
        snap.provenanceJson = "{}";

        UUID prev = inFlightByRepo.putIfAbsent(key, snap.id);
        if (prev != null) {
            return snapshotRepo.findById(prev).orElse(snap);
        }

        snapshotRepo.save(snap);
        try {
            Future<?> future = executor.submit(() -> runAnalysisSafe(repo.id, snap.id, refOf(repo)));
            futuresBySnapshot.put(snap.id, future);
        } catch (RejectedExecutionException ex) {
            inFlightByRepo.remove(key, snap.id);
            persistenceService.markFailed(
                    snap.id,
                    "QUEUE_FULL",
                    "Analysis queue is currently at capacity. Retry once an active survey completes.",
                    rateLimitTracker.snapshot()
            );
            throw new FieldnotesException(
                    "QUEUE_FULL",
                    "Analysis queue is currently at capacity. Retry in a moment.",
                    HttpStatus.TOO_MANY_REQUESTS
            );
        }
        return snap;
    }

    private void runAnalysisSafe(UUID repoId, UUID snapshotId, GitHubRepoRef ref) {
        String key = ref.fullName().toLowerCase(Locale.ROOT);
        try {
            executeAnalysis(repoId, snapshotId, ref);
        } catch (AnalysisCancelledException ex) {
            log.info("Analysis cancelled for {} ({})", ref.fullName(), snapshotId);
            persistenceService.markCancelled(snapshotId);
        } catch (FieldnotesException ex) {
            if (isCancelled(snapshotId)) {
                persistenceService.markCancelled(snapshotId);
            } else {
                log.warn("Analysis failed for {} ({}): {}", ref.fullName(), ex.code(), ex.getMessage());
                persistenceService.markFailed(snapshotId, ex.code(), ex.getMessage(), rateLimitTracker.snapshot());
            }
        } catch (Exception ex) {
            if (isCancelled(snapshotId)) {
                persistenceService.markCancelled(snapshotId);
            } else {
                log.error("Unexpected analysis failure for {}", ref.fullName(), ex);
                persistenceService.markFailed(snapshotId, "ANALYSIS_FAILED", "Repository analysis failed: " + ex.getMessage(), rateLimitTracker.snapshot());
            }
        } finally {
            inFlightByRepo.remove(key, snapshotId);
            futuresBySnapshot.remove(snapshotId);
            cancelledSnapshots.remove(snapshotId);
        }
    }

    private void checkCancelled(UUID snapshotId) {
        if (isCancelled(snapshotId) || Thread.currentThread().isInterrupted()) {
            throw new AnalysisCancelledException();
        }
    }

    private boolean isCancelled(UUID snapshotId) {
        return cancelledSnapshots.contains(snapshotId);
    }

    void executeAnalysis(UUID repoId, UUID snapshotId, GitHubRepoRef ref) {
        List<String> warnings = new ArrayList<>();
        List<String> endpointsUsed = new ArrayList<>();

        checkCancelled(snapshotId);
        persistenceService.updateProgress(snapshotId, "RUNNING", "METADATA", 12);
        String metaPath = "/repos/" + ref.owner() + "/" + ref.repo();
        endpointsUsed.add(metaPath);
        JsonNode meta = gitHubClient.getJsonNode(metaPath, true);

        RepositoryEntity repo = repoRepo.findById(repoId).orElseThrow();
        repo.owner = text(meta, "owner", "login", ref.owner());
        repo.name = text(meta, "name", null, ref.repo());
        repo.fullName = text(meta, "full_name", null, ref.fullName());
        repo.htmlUrl = text(meta, "html_url", null, ref.htmlUrl());
        repo.description = meta.path("description").isNull() ? null : meta.path("description").asText(null);
        repo.defaultBranch = text(meta, "default_branch", null, "main");
        repo.primaryLanguage = meta.path("language").isNull() ? null : meta.path("language").asText(null);
        repo.licenseSpdx = meta.path("license").path("spdx_id").isMissingNode() || meta.path("license").path("spdx_id").isNull()
                ? null : meta.path("license").path("spdx_id").asText(null);
        repo.starsCount = meta.path("stargazers_count").asInt(0);
        repo.forksCount = meta.path("forks_count").asInt(0);
        repo.openIssuesCount = meta.path("open_issues_count").asInt(0);
        repo.repoSizeKb = meta.path("size").asInt(0);
        repo.createdAtGh = parseInstant(meta.path("created_at").asText(null));
        repo.updatedAtGh = parseInstant(meta.path("updated_at").asText(null));
        repo.pushedAtGh = parseInstant(meta.path("pushed_at").asText(null));

        List<String> topics = new ArrayList<>();
        if (meta.has("topics") && meta.get("topics").isArray()) {
            meta.get("topics").forEach(n -> topics.add(n.asText()));
        }
        repo.topicsJson = json.write(topics);

        try {
            String langPath = metaPath + "/languages";
            endpointsUsed.add(langPath);
            repo.languagesJson = gitHubClient.getJsonNode(langPath, true).toString();
        } catch (FieldnotesException ex) {
            warnings.add("Languages endpoint skipped: " + ex.getMessage());
        }
        repoRepo.save(repo);

        // Tree
        checkCancelled(snapshotId);
        persistenceService.updateProgress(snapshotId, "RUNNING", "TREE", 25);
        String encodedBranch = URLEncoder.encode(repo.defaultBranch, StandardCharsets.UTF_8);
        String treePath = metaPath + "/git/trees/" + encodedBranch + "?recursive=1";
        endpointsUsed.add(treePath);
        JsonNode treeRoot = gitHubClient.getJsonNode(treePath, true);
        String commitSha = treeRoot.path("sha").asText(null);
        if (treeRoot.path("truncated").asBoolean(false)) {
            warnings.add("GitHub tree API returned a truncated file list for this large repository.");
        }

        List<DistrictGrouper.TreeBlob> blobs = new ArrayList<>();
        List<SnapshotFileEntity> fileEntities = new ArrayList<>();
        if (treeRoot.has("tree") && treeRoot.get("tree").isArray()) {
            for (JsonNode entry : treeRoot.get("tree")) {
                if ("blob".equals(entry.path("type").asText())) {
                    String path = entry.path("path").asText();
                    long size = entry.path("size").asLong(0);
                    blobs.add(new DistrictGrouper.TreeBlob(path, size));

                    SnapshotFileEntity fe = new SnapshotFileEntity();
                    fe.id = UUID.randomUUID();
                    fe.snapshotId = snapshotId;
                    fe.path = path;
                    fe.districtKey = DistrictPathClassifier.classify(path).key();
                    fe.sizeBytes = size;
                    fe.blobSha = entry.path("sha").asText(null);
                    fileEntities.add(fe);
                }
            }
        }
        List<DistrictGrouper.GroupedDistrict> groupedDistricts = new DistrictGrouper().group(blobs);

        // Tarball for static import edges
        checkCancelled(snapshotId);
        persistenceService.updateProgress(snapshotId, "RUNNING", "DEPENDENCIES", 40);
        List<TarballParseResult.ExtractedEdge> extractedEdges = List.of();
        Map<String, Object> tarballDiagnostics = new LinkedHashMap<>();
        boolean tarballParsed = false;
        Optional<byte[]> tarballBytes = gitHubClient.downloadTarball(repo.owner, repo.name, repo.defaultBranch);
        if (tarballBytes.isPresent()) {
            endpointsUsed.add(metaPath + "/tarball/" + repo.defaultBranch);
            try {
                TarballDependencyParser.DetailedParseResult detailed = tarballParser.parseDetailed(tarballBytes.get());
                TarballParseResult pr = detailed.result();
                tarballParsed = true;
                extractedEdges = pr.edges();
                tarballDiagnostics.put("parsedSourceFiles", pr.parsedSourceFiles());
                tarballDiagnostics.put("entriesScanned", pr.entriesScanned());
                tarballDiagnostics.put("totalDecompressedBytes", pr.totalDecompressedBytes());
                tarballDiagnostics.put("skippedUnsafeEntries", pr.skippedUnsafeEntries());
                tarballDiagnostics.put("skippedOversizedFiles", pr.skippedOversizedFiles());
                tarballDiagnostics.put("unsupportedLanguageFiles", pr.unsupportedLanguageFiles());
                tarballDiagnostics.put("unresolvedInternalImports", pr.unresolvedInternalImports());
                tarballDiagnostics.put("truncatedByFileCap", pr.truncatedByFileCap());
                tarballDiagnostics.put("truncatedByDecompressedLimit", pr.truncatedByDecompressedLimit());
                tarballDiagnostics.put("truncatedByEntryLimit", pr.truncatedByEntryLimit());
                tarballDiagnostics.put("languageCoverage", pr.languageCoverage());
                if (pr.truncatedByFileCap()) {
                    warnings.add("Import parser capped at " + properties.github().maxParsedSourceFiles() + " source files.");
                }
                if (pr.truncatedByDecompressedLimit()) {
                    warnings.add("Tarball parsing stopped at the decompressed byte ceiling.");
                }
                if (pr.truncatedByEntryLimit()) {
                    warnings.add("Tarball parsing stopped at the archive-entry ceiling.");
                }
                if (pr.skippedUnsafeEntries() > 0) {
                    warnings.add("Skipped " + pr.skippedUnsafeEntries() + " symlink/unsafe archive entries.");
                }
                if (pr.unresolvedInternalImports() > 0) {
                    warnings.add(pr.unresolvedInternalImports() + " internal import reference(s) could not be resolved statically.");
                }
                for (String limitation : detailed.tsAliasStats().configLimitations()) {
                    if (limitation != null && !limitation.isBlank() && !warnings.contains(limitation)) {
                        warnings.add(limitation);
                    }
                }
            } catch (IOException ex) {
                warnings.add("Tarball dependency extraction failed (" + ex.getMessage() + ").");
            }
        } else {
            warnings.add("Tarball unavailable or exceeded size cap; Atlas displays districts without parsed import arcs.");
        }

        // Contributors
        checkCancelled(snapshotId);
        persistenceService.updateProgress(snapshotId, "RUNNING", "COMMITS", 55);
        List<ContributorNetworkBuilder.GhContributorInput> ghContributors = new ArrayList<>();
        try {
            String contribPath = metaPath + "/contributors?per_page=100";
            endpointsUsed.add(contribPath);
            JsonNode contribNode = gitHubClient.getJsonNode(contribPath, true);
            if (contribNode.isArray()) {
                for (JsonNode c : contribNode) {
                    ghContributors.add(new ContributorNetworkBuilder.GhContributorInput(
                            c.path("login").asText(null),
                            c.path("avatar_url").asText(null),
                            c.path("html_url").asText(null),
                            c.path("contributions").asInt(0)
                    ));
                }
            }
        } catch (FieldnotesException ex) {
            warnings.add("Contributors endpoint limited: " + ex.getMessage());
        }

        // Commits (nullable timestamps — NEVER fabricate Instant.now())
        List<CommitRow> commitRows = new ArrayList<>();
        int missingTimestampCount = 0;
        boolean commitsTruncated = false;
        int maxCommitPages = Math.max(1, properties.github().maxCommitPages());
        for (int page = 1; page <= maxCommitPages; page++) {
            checkCancelled(snapshotId);
            String commitsPath = metaPath + "/commits?per_page=100&page=" + page;
            endpointsUsed.add(commitsPath);
            try {
                JsonNode pageNode = gitHubClient.getJsonNode(commitsPath, true);
                if (!pageNode.isArray() || pageNode.isEmpty()) {
                    break;
                }
                for (JsonNode c : pageNode) {
                    String sha = c.path("sha").asText();
                    String login = c.path("author").isMissingNode() || c.path("author").isNull()
                            ? null : c.path("author").path("login").asText(null);
                    String name = c.path("commit").path("author").path("name").asText(login != null ? login : "Unknown");
                    String avatar = c.path("author").isMissingNode() || c.path("author").isNull()
                            ? null : c.path("author").path("avatar_url").asText(null);
                    Instant committedAt = parseInstant(c.path("commit").path("author").path("date").asText(null));
                    if (committedAt == null) {
                        missingTimestampCount++;
                    }
                    String rawMsg = c.path("commit").path("message").asText("");
                    String summary = rawMsg.lines().findFirst().orElse("").trim();
                    String htmlUrl = c.path("html_url").asText(null);
                    commitRows.add(new CommitRow(sha, login, name, avatar, committedAt, summary, htmlUrl, new ArrayList<>()));
                }
                if (pageNode.size() < 100) {
                    break;
                }
                if (page == maxCommitPages) {
                    commitsTruncated = true;
                    warnings.add("Commit history capped at " + commitRows.size() + " recent commits to protect GitHub API rate limits.");
                }
            } catch (FieldnotesException ex) {
                warnings.add("Commit pagination stopped at page " + page + ": " + ex.getMessage());
                break;
            }
        }
        if (missingTimestampCount > 0) {
            warnings.add(missingTimestampCount + " commit(s) lacked parseable timestamps and were excluded from timeline buckets.");
        }

        // Rate-limit-conscious commit-detail enrichment (immutable SHA cached permanently!)
        int commitsWithFilesCount = 0;
        int detailBudget = Math.max(0, properties.github().maxCommitDetailFetches());
        if (detailBudget > 0 && !commitRows.isEmpty()) {
            boolean allowEnrichment = properties.github().isAuthenticated()
                    || Optional.ofNullable(rateLimitTracker.snapshot().remaining())
                    .map(r -> r >= MIN_REMAINING_FOR_COMMIT_DETAILS)
                    .orElse(true);

            if (allowEnrichment) {
                int limit = Math.min(detailBudget, commitRows.size());
                for (int i = 0; i < limit; i++) {
                    checkCancelled(snapshotId);
                    CommitRow row = commitRows.get(i);
                    if (!properties.github().isAuthenticated()) {
                        Integer rem = rateLimitTracker.snapshot().remaining();
                        if (rem != null && rem < MIN_REMAINING_FOR_COMMIT_DETAILS) {
                            warnings.add("Commit-to-district enrichment stopped at " + commitsWithFilesCount + " commit(s) to preserve GitHub API budget.");
                            break;
                        }
                    }
                    try {
                        String detailPath = metaPath + "/commits/" + row.sha();
                        JsonNode detail = gitHubClient.getImmutableJsonNode(detailPath);
                        if (detail.has("files") && detail.get("files").isArray()) {
                            Set<String> touched = new LinkedHashSet<>();
                            for (JsonNode f : detail.get("files")) {
                                String fn = f.path("filename").asText(null);
                                if (fn != null && !fn.isBlank()) {
                                    touched.add(DistrictPathClassifier.classify(fn).key());
                                }
                            }
                            if (!touched.isEmpty()) {
                                row.districtKeys().addAll(touched);
                                commitsWithFilesCount++;
                            }
                        }
                    } catch (FieldnotesException ex) {
                        log.debug("Skipping commit detail {} ({})", row.sha(), ex.getMessage());
                        break;
                    }
                }
            } else {
                warnings.add("Commit-to-district enrichment deferred to conserve unauthenticated GitHub rate limit.");
            }
        }

        // Authoritative PR ingestion (/pulls?state=all) + Issues (/issues?state=all)
        checkCancelled(snapshotId);
        persistenceService.updateProgress(snapshotId, "RUNNING", "ISSUES", 76);
        Instant now = Instant.now();
        Map<Integer, PullMeta> pullMetaByNumber = new HashMap<>();
        try {
            String pullsPath = metaPath + "/pulls?state=all&sort=updated&direction=desc&per_page=100";
            endpointsUsed.add(pullsPath);
            JsonNode pullsNode = gitHubClient.getJsonNode(pullsPath, true);
            if (pullsNode.isArray()) {
                for (JsonNode pr : pullsNode) {
                    int num = pr.path("number").asInt();
                    Instant mergedAt = parseInstant(pr.path("merged_at").asText(null));
                    boolean draft = pr.path("draft").asBoolean(false);
                    Instant closedAt = parseInstant(pr.path("closed_at").asText(null));
                    pullMetaByNumber.put(num, new PullMeta(draft, mergedAt, closedAt));
                }
            }
        } catch (FieldnotesException ex) {
            warnings.add("Pull requests endpoint skipped; falling back to issues metadata: " + ex.getMessage());
        }

        List<WorkItemRow> workItemRows = new ArrayList<>();
        int maxIssuePages = Math.max(1, properties.github().maxIssuePages());
        for (int page = 1; page <= maxIssuePages; page++) {
            checkCancelled(snapshotId);
            String issuesPath = metaPath + "/issues?state=all&sort=updated&direction=desc&per_page=100&page=" + page;
            endpointsUsed.add(issuesPath);
            try {
                JsonNode pageNode = gitHubClient.getJsonNode(issuesPath, true);
                if (!pageNode.isArray() || pageNode.isEmpty()) {
                    break;
                }
                for (JsonNode item : pageNode) {
                    int number = item.path("number").asInt();
                    boolean isPr = item.has("pull_request");
                    PullMeta pm = isPr ? pullMetaByNumber.get(number) : null;
                    String rawState = item.path("state").asText("open");
                    Instant mergedAt = pm != null ? pm.mergedAt()
                            : (isPr ? parseInstant(item.path("pull_request").path("merged_at").asText(null)) : null);
                    String state = "open".equalsIgnoreCase(rawState) ? "OPEN"
                            : (isPr && mergedAt != null ? "MERGED" : "CLOSED");
                    boolean draft = pm != null ? pm.draft() : item.path("draft").asBoolean(false);
                    Instant created = parseInstant(item.path("created_at").asText(null));
                    Instant updated = parseInstant(item.path("updated_at").asText(null));
                    Instant closedAt = pm != null && pm.closedAt() != null
                            ? pm.closedAt()
                            : parseInstant(item.path("closed_at").asText(null));
                    if (created == null) created = now;
                    if (updated == null) updated = created;
                    int ageDays = (int) Math.max(0, ChronoUnit.DAYS.between(created, now));
                    int idleDays = (int) Math.max(0, ChronoUnit.DAYS.between(updated, now));
                    List<String> labels = new ArrayList<>();
                    if (item.has("labels") && item.get("labels").isArray()) {
                        item.get("labels").forEach(l -> labels.add(l.path("name").asText()));
                    }
                    workItemRows.add(new WorkItemRow(
                            number,
                            isPr ? "PR" : "ISSUE",
                            state,
                            item.path("title").asText(""),
                            item.path("html_url").asText(repo.htmlUrl),
                            item.path("user").path("login").asText(null),
                            labels,
                            item.path("comments").asInt(0),
                            null, // Inline PR review comments not queried unless detail fetch enabled
                            draft,
                            created,
                            updated,
                            closedAt,
                            mergedAt,
                            ageDays,
                            idleDays
                    ));
                }
                if (pageNode.size() < 100) {
                    break;
                }
            } catch (FieldnotesException ex) {
                warnings.add("Issues/PRs pagination stopped at page " + page + ": " + ex.getMessage());
                break;
            }
        }

        // Releases
        List<MilestoneEntity> milestones = new ArrayList<>();
        try {
            String relPath = metaPath + "/releases?per_page=30";
            endpointsUsed.add(relPath);
            JsonNode relNode = gitHubClient.getJsonNode(relPath, true);
            if (relNode.isArray()) {
                for (JsonNode r : relNode) {
                    Instant pub = parseInstant(r.path("published_at").asText(r.path("created_at").asText(null)));
                    if (pub == null) continue;
                    MilestoneEntity m = new MilestoneEntity();
                    m.id = UUID.randomUUID();
                    m.snapshotId = snapshotId;
                    m.tagName = r.path("tag_name").asText("release");
                    String rName = r.path("name").asText("");
                    m.title = rName.isBlank() ? m.tagName : rName;
                    m.kind = r.path("prerelease").asBoolean(false) ? "PRERELEASE" : "RELEASE";
                    m.occurredAt = pub;
                    m.htmlUrl = r.path("html_url").asText(null);
                    milestones.add(m);
                }
            }
        } catch (FieldnotesException ex) {
            warnings.add("Releases endpoint skipped: " + ex.getMessage());
        }

        // Analysis
        checkCancelled(snapshotId);
        persistenceService.updateProgress(snapshotId, "RUNNING", "ANALYZING", 90);

        List<ContributorNetworkBuilder.CommitAuthorRecord> authorRecords = commitRows.stream()
                .map(c -> new ContributorNetworkBuilder.CommitAuthorRecord(
                        c.login() != null ? c.login() : c.name(),
                        c.name(),
                        c.avatarUrl(),
                        c.committedAt(),
                        c.districtKeys()
                ))
                .toList();

        ContributorNetworkBuilder.NetworkResult network = new ContributorNetworkBuilder().build(ghContributors, authorRecords);

        Set<String> validDistrictKeys = new HashSet<>();
        groupedDistricts.forEach(d -> validDistrictKeys.add(d.key()));
        List<TarballParseResult.ExtractedEdge> validEdges = extractedEdges.stream()
                .filter(e -> validDistrictKeys.contains(e.sourceDistrict()) && validDistrictKeys.contains(e.targetDistrict()))
                .toList();
        List<CartographicLayoutEngine.EdgeWeight> edgeWeights = validEdges.stream()
                .map(e -> new CartographicLayoutEngine.EdgeWeight(e.sourceDistrict(), e.targetDistrict(), e.weight()))
                .toList();

        List<ArchitecturalIntelligenceEngine.CommitDistrictTouch> touches = commitRows.stream()
                .filter(c -> !c.districtKeys().isEmpty())
                .map(c -> new ArchitecturalIntelligenceEngine.CommitDistrictTouch(
                        c.login() != null ? c.login() : c.name(),
                        c.committedAt(),
                        new LinkedHashSet<>(c.districtKeys())
                ))
                .toList();
        ArchitecturalIntelligenceEngine.IntelligenceReport intel =
                new ArchitecturalIntelligenceEngine().analyze(groupedDistricts, edgeWeights, touches);

        Map<String, Integer> commitCountByDistrict = new HashMap<>();
        intel.byDistrict().forEach((k, v) -> commitCountByDistrict.put(k, v.commitCount()));

        Map<String, CartographicLayoutEngine.PositionedDistrict> positioned = new HashMap<>();
        new CartographicLayoutEngine().layout(groupedDistricts, edgeWeights, commitCountByDistrict)
                .forEach(p -> positioned.put(p.districtKey(), p));

        List<UnfinishedBusinessEvaluator.WorkItemInput> evalInputs = workItemRows.stream()
                .map(w -> new UnfinishedBusinessEvaluator.WorkItemInput(
                        w.number(), w.type(), w.state(), w.title(), w.htmlUrl(), w.authorLogin(),
                        w.labels(), w.commentsCount(), w.draft(), w.createdAt(), w.updatedAt(), w.ageDays(), w.idleDays()
                ))
                .toList();

        List<UnfinishedBusinessEvaluator.SignalOutput> signals = new UnfinishedBusinessEvaluator().evaluate(
                repo.htmlUrl, evalInputs, groupedDistricts, edgeWeights, network, commitRows.size()
        );

        Map<String, Integer> districtAttention = new HashMap<>();
        for (UnfinishedBusinessEvaluator.SignalOutput sig : signals) {
            Object dk = sig.evidence().get("districtKey");
            if (dk instanceof String s) {
                districtAttention.merge(s, 1, Integer::sum);
            }
        }

        // Build JPA entities
        List<DistrictEntity> distEntities = new ArrayList<>();
        for (DistrictGrouper.GroupedDistrict d : groupedDistricts) {
            CartographicLayoutEngine.PositionedDistrict p = positioned.get(d.key());
            ArchitecturalIntelligenceEngine.DistrictIntelligence di = intel.byDistrict().get(d.key());
            DistrictEntity e = new DistrictEntity();
            e.id = UUID.randomUUID();
            e.snapshotId = snapshotId;
            e.districtKey = d.key();
            e.displayName = d.displayName();
            e.pathPrefix = d.pathPrefix();
            e.districtKind = d.kind().name();
            e.fileCount = d.fileCount();
            e.totalBytes = d.totalBytes();
            e.primaryLanguage = d.primaryLanguage();
            e.attentionSignalCnt = districtAttention.getOrDefault(d.key(), 0);
            if (di != null) {
                e.commitCount = di.commitCount();
                e.contributorCount = di.contributorCount();
                e.dominantAuthor = di.dominantAuthor();
                e.ownershipShare = di.ownershipShare();
                e.inboundWeight = di.inboundWeight();
                e.outboundWeight = di.outboundWeight();
                e.centralityScore = di.centralityScore();
                e.busFactor50 = di.busFactor50();
                e.hhiConcentration = di.hhiConcentration();
                e.changeHotspotScore = di.changeHotspotScore();
                e.boundaryRole = di.boundaryRole();
                e.lastModifiedAt = di.lastModifiedAt();
            }
            e.posX = p != null ? p.x() : 0.0;
            e.posZ = p != null ? p.z() : 0.0;
            e.elevation = p != null ? p.elevation() : 1.0;
            e.radius = p != null ? p.radius() : 1.0;
            e.colorToken = d.colorToken();
            e.topFilesJson = json.write(d.topFiles());
            e.languagesJson = json.write(d.languages());
            distEntities.add(e);
        }

        List<DistrictEdgeEntity> edgeEntities = validEdges.stream().map(ed -> {
            DistrictEdgeEntity e = new DistrictEdgeEntity();
            e.id = UUID.randomUUID();
            e.snapshotId = snapshotId;
            e.sourceDistrictKey = ed.sourceDistrict();
            e.targetDistrictKey = ed.targetDistrict();
            e.edgeKind = "IMPORT";
            e.weight = ed.weight();
            e.evidenceJson = json.write(ed.evidence());
            return e;
        }).toList();

        List<CommitEntity> commitEntities = commitRows.stream().map(c -> {
            CommitEntity e = new CommitEntity();
            e.id = UUID.randomUUID();
            e.snapshotId = snapshotId;
            e.sha = c.sha();
            e.authorLogin = c.login();
            e.authorName = c.name();
            e.authorAvatarUrl = c.avatarUrl();
            e.committedAt = c.committedAt();
            e.messageSummary = c.summary();
            e.htmlUrl = c.htmlUrl();
            e.districtKeysJson = json.write(c.districtKeys());
            return e;
        }).toList();

        List<ContributorEntity> contribEntities = network.contributors().stream().map(c -> {
            ContributorEntity e = new ContributorEntity();
            e.id = UUID.randomUUID();
            e.snapshotId = snapshotId;
            e.login = c.login();
            e.displayName = c.displayName();
            e.avatarUrl = c.avatarUrl();
            e.htmlUrl = c.htmlUrl();
            e.commitCount = c.commitCount();
            e.githubContributions = c.githubContributions();
            e.firstCommitAt = c.firstCommitAt();
            e.lastCommitAt = c.lastCommitAt();
            e.primaryDistrictKey = c.primaryDistrictKey();
            e.districtBreakdownJson = json.write(c.districtBreakdown());
            e.monthlyActivityJson = json.write(c.monthlyActivity());
            return e;
        }).toList();

        List<ContributorEdgeEntity> contribEdgeEntities = network.edges().stream().map(ce -> {
            ContributorEdgeEntity e = new ContributorEdgeEntity();
            e.id = UUID.randomUUID();
            e.snapshotId = snapshotId;
            e.sourceLogin = ce.sourceLogin();
            e.targetLogin = ce.targetLogin();
            e.weight = ce.weight();
            e.sharedDistrictsJson = json.write(ce.sharedContext());
            return e;
        }).toList();

        int issuesCount = 0;
        int prsCount = 0;
        List<WorkItemEntity> workEntities = new ArrayList<>();
        for (WorkItemRow w : workItemRows) {
            if ("PR".equals(w.type())) prsCount++; else issuesCount++;
            WorkItemEntity e = new WorkItemEntity();
            e.id = UUID.randomUUID();
            e.snapshotId = snapshotId;
            e.ghNumber = w.number();
            e.itemType = w.type();
            e.state = w.state();
            e.title = w.title();
            e.htmlUrl = w.htmlUrl();
            e.authorLogin = w.authorLogin();
            e.labelsJson = json.write(w.labels());
            e.commentsCount = w.commentsCount();
            e.reviewCommentsCount = w.reviewCommentsCount();
            e.isDraft = w.draft();
            e.createdAtGh = w.createdAt();
            e.updatedAtGh = w.updatedAt();
            e.closedAtGh = w.closedAt();
            e.mergedAtGh = w.mergedAt();
            e.ageDays = w.ageDays();
            e.idleDays = w.idleDays();
            workEntities.add(e);
        }

        List<SignalEntity> signalEntities = signals.stream().map(s -> {
            SignalEntity e = new SignalEntity();
            e.id = UUID.randomUUID();
            e.snapshotId = snapshotId;
            e.category = s.category();
            e.severity = s.severity();
            e.title = s.title();
            e.explanation = s.explanation();
            e.heuristicRule = s.heuristicRule();
            e.evidenceJson = json.write(s.evidence());
            e.targetUrl = s.targetUrl();
            return e;
        }).toList();

        int parsedFilesCount = tarballDiagnostics.get("parsedSourceFiles") instanceof Integer i ? i : 0;
        int unresolvedImportsCount = tarballDiagnostics.get("unresolvedInternalImports") instanceof Integer i ? i : 0;
        String prBasis = pullMetaByNumber.isEmpty() ? "ISSUES_ENDPOINT_FALLBACK" : "PULLS_AND_ISSUES_ENDPOINTS";
        List<Instant> datedInstants = commitRows.stream().map(CommitRow::committedAt).filter(Objects::nonNull).sorted().toList();
        String windowLabel = datedInstants.isEmpty()
                ? commitRows.size() + " commits (no valid timestamps)"
                : datedInstants.getFirst().toString().substring(0, 10) + " to "
                        + datedInstants.getLast().toString().substring(0, 10)
                        + " (" + commitRows.size() + " recent commits)";

        List<EvidenceModel.EvidenceRecord> evidence = EvidenceModel.buildForSnapshot(
                blobs.size(), tarballParsed, parsedFilesCount, unresolvedImportsCount,
                commitRows.size(), commitsTruncated, commitsWithFilesCount, missingTimestampCount,
                network.ownership().edgeBasis(), prBasis, windowLabel
        );

        Map<String, Object> provenance = new LinkedHashMap<>();
        provenance.put("authenticated", properties.github().isAuthenticated());
        provenance.put("endpointsUsed", endpointsUsed);
        provenance.put("dependencyEdgeBasis", tarballParsed ? "TARBALL_STATIC_IMPORTS" : "NONE");
        provenance.put("tarballDiagnostics", tarballDiagnostics);
        provenance.put("contributorEdgeBasis", network.ownership().edgeBasis());
        provenance.put("ownershipConcentration", network.ownership());
        provenance.put("commitsWithFilesCount", commitsWithFilesCount);
        provenance.put("commitsMissingTimestampCount", missingTimestampCount);
        provenance.put("commitsTruncated", commitsTruncated);
        provenance.put("prMetricsBasis", prBasis);
        provenance.put("intelligenceFormulas", intel.formulas());
        provenance.put("evidence", evidence);
        provenance.put("warnings", warnings);
        provenance.put("cacheBackend", snapshotCache.backendName());

        checkCancelled(snapshotId);
        persistenceService.persistSnapshotArtifacts(
                repoId, snapshotId, commitSha, blobs.size(), tarballParsed, commitsTruncated,
                commitsWithFilesCount, missingTimestampCount, issuesCount, prsCount,
                distEntities, edgeEntities, commitEntities, contribEntities, contribEdgeEntities,
                workEntities, signalEntities, milestones, fileEntities, provenance, rateLimitTracker.snapshot(),
                !warnings.isEmpty()
        );
    }

    private RepositoryEntity createRepositoryRow(GitHubRepoRef ref) {
        RepositoryEntity e = new RepositoryEntity();
        e.id = UUID.randomUUID();
        e.owner = ref.owner();
        e.name = ref.repo();
        e.fullName = ref.fullName();
        e.htmlUrl = ref.htmlUrl();
        e.createdAt = Instant.now();
        return repoRepo.save(e);
    }

    private GitHubRepoRef refOf(RepositoryEntity repo) {
        return new GitHubRepoRef(repo.owner, repo.name);
    }

    private EnqueueResult toEnqueueResult(RepositoryEntity repo, SnapshotEntity snap, boolean cached, boolean revalidating) {
        return new EnqueueResult(
                repo.id, snap.id, repo.fullName, snap.status, snap.stage,
                snap.progressPct, cached, revalidating, "/api/v1/analyses/" + snap.id
        );
    }

    private String text(JsonNode root, String field, String nested, String fallback) {
        JsonNode node = nested == null ? root.path(field) : root.path(field).path(nested);
        if (node.isMissingNode() || node.isNull()) {
            return fallback;
        }
        String val = node.asText();
        return val.isBlank() ? fallback : val;
    }

    private Instant parseInstant(String iso) {
        if (iso == null || iso.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(iso);
        } catch (Exception ex) {
            return null;
        }
    }

    private static final class AnalysisCancelledException extends RuntimeException {
    }

    private record PullMeta(boolean draft, Instant mergedAt, Instant closedAt) {
    }

    private record CommitRow(
            String sha,
            String login,
            String name,
            String avatarUrl,
            Instant committedAt,
            String summary,
            String htmlUrl,
            List<String> districtKeys
    ) {
    }

    private record WorkItemRow(
            int number,
            String type,
            String state,
            String title,
            String htmlUrl,
            String authorLogin,
            List<String> labels,
            int commentsCount,
            Integer reviewCommentsCount,
            boolean draft,
            Instant createdAt,
            Instant updatedAt,
            Instant closedAt,
            Instant mergedAt,
            int ageDays,
            int idleDays
    ) {
    }
}
