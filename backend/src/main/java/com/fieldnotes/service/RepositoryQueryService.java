package com.fieldnotes.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fieldnotes.analysis.TimelineAggregator;
import com.fieldnotes.api.FieldnotesException;
import com.fieldnotes.config.FieldnotesProperties;
import com.fieldnotes.ingestion.GitHubRateLimitTracker;
import com.fieldnotes.persistence.*;
import java.io.IOException;
import java.time.Instant;
import java.util.*;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RepositoryQueryService {

    private static final List<String> READY_STATUSES = List.of("COMPLETED", "PARTIAL");

    private final FieldnotesProperties properties;
    private final GitHubRateLimitTracker rateLimitTracker;
    private final JsonSupport json;
    private final RepositoryJpaRepository repoRepo;
    private final SnapshotJpaRepository snapshotRepo;
    private final DistrictJpaRepository districtRepo;
    private final DistrictEdgeJpaRepository edgeRepo;
    private final CommitJpaRepository commitRepo;
    private final ContributorJpaRepository contributorRepo;
    private final ContributorEdgeJpaRepository contributorEdgeRepo;
    private final WorkItemJpaRepository workItemRepo;
    private final SignalJpaRepository signalRepo;
    private final MilestoneJpaRepository milestoneRepo;

    public RepositoryQueryService(
            FieldnotesProperties properties,
            GitHubRateLimitTracker rateLimitTracker,
            JsonSupport json,
            RepositoryJpaRepository repoRepo,
            SnapshotJpaRepository snapshotRepo,
            DistrictJpaRepository districtRepo,
            DistrictEdgeJpaRepository edgeRepo,
            CommitJpaRepository commitRepo,
            ContributorJpaRepository contributorRepo,
            ContributorEdgeJpaRepository contributorEdgeRepo,
            WorkItemJpaRepository workItemRepo,
            SignalJpaRepository signalRepo,
            MilestoneJpaRepository milestoneRepo
    ) {
        this.properties = properties;
        this.rateLimitTracker = rateLimitTracker;
        this.json = json;
        this.repoRepo = repoRepo;
        this.snapshotRepo = snapshotRepo;
        this.districtRepo = districtRepo;
        this.edgeRepo = edgeRepo;
        this.commitRepo = commitRepo;
        this.contributorRepo = contributorRepo;
        this.contributorEdgeRepo = contributorEdgeRepo;
        this.workItemRepo = workItemRepo;
        this.signalRepo = signalRepo;
        this.milestoneRepo = milestoneRepo;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> listRepositories(int page, int pageSize) {
        int safePage = Math.max(1, page);
        int safeSize = Math.max(1, Math.min(50, pageSize));
        Page<RepositoryEntity> result = repoRepo.findAllByOrderByLastAnalyzedAtDescCreatedAtDesc(
                PageRequest.of(safePage - 1, safeSize)
        );
        List<Map<String, Object>> items = new ArrayList<>();
        for (RepositoryEntity repo : result.getContent()) {
            Optional<SnapshotEntity> latest = snapshotRepo.findTopByRepositoryIdOrderByStartedAtDesc(repo.id);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", repo.id);
            item.put("owner", repo.owner);
            item.put("name", repo.name);
            item.put("fullName", repo.fullName);
            item.put("htmlUrl", repo.htmlUrl);
            item.put("description", repo.description);
            item.put("primaryLanguage", repo.primaryLanguage);
            item.put("starsCount", repo.starsCount);
            item.put("forksCount", repo.forksCount);
            item.put("openIssuesCount", repo.openIssuesCount);
            item.put("lastAnalyzedAt", repo.lastAnalyzedAt);
            item.put("latestSnapshot", latest.map(this::snapshotSummary).orElse(null));
            items.add(item);
        }
        return Map.of(
                "data", items,
                "pagination", Map.of(
                        "page", safePage,
                        "pageSize", safeSize,
                        "totalItems", result.getTotalElements(),
                        "totalPages", result.getTotalPages()
                )
        );
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getAnalysisStatus(UUID snapshotId) {
        SnapshotEntity snap = snapshotRepo.findById(snapshotId)
                .orElseThrow(() -> new FieldnotesException("SNAPSHOT_NOT_FOUND", "Analysis snapshot not found.", HttpStatus.NOT_FOUND));
        RepositoryEntity repo = repoRepo.findById(snap.repositoryId).orElseThrow();
        Map<String, Object> res = snapshotSummary(snap);
        res.put("repositoryId", repo.id);
        res.put("fullName", repo.fullName);
        res.put("owner", repo.owner);
        res.put("name", repo.name);
        res.put("rateLimit", rateLimitMap());
        return res;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getAtlas(String owner, String repoName) {
        return getAtlas(owner, repoName, null);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getAtlas(String owner, String repoName, String commitSha) {
        RepoAndSnapshot rs = (commitSha == null || commitSha.isBlank())
                ? requireReadySnapshot(owner, repoName)
                : requireSnapshotBySha(owner, repoName, commitSha.trim());
        List<DistrictEntity> districts = districtRepo.findBySnapshotIdOrderByFileCountDescDistrictKeyAsc(rs.snapshot().id);
        List<DistrictEdgeEntity> edges = edgeRepo.findBySnapshotIdOrderByWeightDesc(rs.snapshot().id);
        List<SignalEntity> signals = signalRepo.findBySnapshotId(rs.snapshot().id);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("repository", repositorySummary(rs.repo()));
        out.put("snapshot", snapshotSummary(rs.snapshot()));
        out.put("evidence", extractEvidence(rs.snapshot()));
        out.put("districts", districts.stream().map(this::districtMap).toList());
        out.put("edges", edges.stream().map(this::edgeMap).toList());
        out.put("signalCount", signals.size());
        return out;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getDistrictDetail(String owner, String repoName, String districtKey) {
        RepoAndSnapshot rs = requireReadySnapshot(owner, repoName);
        DistrictEntity district = districtRepo.findBySnapshotIdAndDistrictKey(rs.snapshot().id, districtKey)
                .orElseThrow(() -> new FieldnotesException("DISTRICT_NOT_FOUND", "District '" + districtKey + "' not found in snapshot.", HttpStatus.NOT_FOUND));

        List<DistrictEdgeEntity> allEdges = edgeRepo.findBySnapshotIdOrderByWeightDesc(rs.snapshot().id);
        List<Map<String, Object>> inbound = allEdges.stream()
                .filter(e -> e.targetDistrictKey.equals(districtKey))
                .map(this::edgeMap).toList();
        List<Map<String, Object>> outbound = allEdges.stream()
                .filter(e -> e.sourceDistrictKey.equals(districtKey))
                .map(this::edgeMap).toList();

        List<Map<String, Object>> relatedSignals = signalRepo.findBySnapshotId(rs.snapshot().id).stream()
                .filter(s -> s.evidenceJson.contains("\"" + districtKey + "\""))
                .map(this::signalMap).toList();

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("repository", repositorySummary(rs.repo()));
        out.put("district", districtMap(district));
        out.put("inboundEdges", inbound);
        out.put("outboundEdges", outbound);
        out.put("signals", relatedSignals);
        return out;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getTimeline(String owner, String repoName, String granularity) {
        RepoAndSnapshot rs = requireReadySnapshot(owner, repoName);
        String gran = "week".equalsIgnoreCase(granularity) ? "week" : "month";
        List<CommitEntity> commits = commitRepo.findBySnapshotIdOrderByCommittedAtDesc(rs.snapshot().id);
        List<MilestoneEntity> milestones = milestoneRepo.findBySnapshotIdOrderByOccurredAtAsc(rs.snapshot().id);

        List<TimelineAggregator.CommitPoint> points = commits.stream()
                .filter(c -> c.committedAt != null)
                .map(c -> new TimelineAggregator.CommitPoint(
                        c.sha,
                        c.authorLogin != null ? c.authorLogin : c.authorName,
                        c.committedAt,
                        c.messageSummary
                ))
                .toList();

        List<TimelineAggregator.TimelineBucket> buckets = new TimelineAggregator().aggregate(points, gran);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("repository", repositorySummary(rs.repo()));
        out.put("snapshot", snapshotSummary(rs.snapshot()));
        out.put("granularity", gran);
        out.put("buckets", buckets);
        out.put("milestones", milestones.stream().map(m -> {
            Map<String, Object> mm = new LinkedHashMap<>();
            mm.put("tagName", m.tagName);
            mm.put("title", m.title);
            mm.put("kind", m.kind);
            mm.put("occurredAt", m.occurredAt);
            mm.put("htmlUrl", m.htmlUrl);
            return mm;
        }).toList());
        out.put("commits", commits.stream().map(c -> {
            Map<String, Object> cm = new LinkedHashMap<>();
            cm.put("sha", c.sha);
            cm.put("shortSha", c.sha.length() > 7 ? c.sha.substring(0, 7) : c.sha);
            cm.put("authorLogin", c.authorLogin);
            cm.put("authorName", c.authorName);
            cm.put("authorAvatarUrl", c.authorAvatarUrl);
            cm.put("committedAt", c.committedAt);
            cm.put("messageSummary", c.messageSummary);
            cm.put("htmlUrl", c.htmlUrl);
            return cm;
        }).toList());
        return out;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getHumans(String owner, String repoName) {
        RepoAndSnapshot rs = requireReadySnapshot(owner, repoName);
        List<ContributorEntity> contributors = contributorRepo
                .findBySnapshotIdOrderByCommitCountDescGithubContributionsDescLoginAsc(rs.snapshot().id);
        List<ContributorEdgeEntity> edges = contributorEdgeRepo.findBySnapshotIdOrderByWeightDesc(rs.snapshot().id);
        Map<String, Object> provenance = parseMap(rs.snapshot().provenanceJson);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("repository", repositorySummary(rs.repo()));
        out.put("snapshot", snapshotSummary(rs.snapshot()));
        out.put("edgeBasis", provenance.getOrDefault("contributorEdgeBasis", "SHARED_ACTIVE_MONTH"));
        out.put("ownership", provenance.getOrDefault("ownershipConcentration", Map.of()));
        out.put("evidence", extractEvidence(rs.snapshot()));
        out.put("contributors", contributors.stream().map(c -> {
            Map<String, Object> cm = new LinkedHashMap<>();
            cm.put("login", c.login);
            cm.put("displayName", c.displayName);
            cm.put("avatarUrl", c.avatarUrl);
            cm.put("htmlUrl", c.htmlUrl);
            cm.put("commitCount", c.commitCount);
            cm.put("githubContributions", c.githubContributions);
            cm.put("firstCommitAt", c.firstCommitAt);
            cm.put("lastCommitAt", c.lastCommitAt);
            cm.put("primaryDistrictKey", c.primaryDistrictKey);
            cm.put("districtBreakdown", parseMap(c.districtBreakdownJson));
            cm.put("monthlyActivity", parseMap(c.monthlyActivityJson));
            return cm;
        }).toList());
        out.put("edges", edges.stream().map(e -> Map.of(
                "source", e.sourceLogin,
                "target", e.targetLogin,
                "weight", e.weight,
                "sharedContext", parseList(e.sharedDistrictsJson)
        )).toList());
        return out;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getUnfinished(String owner, String repoName) {
        RepoAndSnapshot rs = requireReadySnapshot(owner, repoName);
        List<WorkItemEntity> items = workItemRepo.findBySnapshotIdOrderByUpdatedAtGhDesc(rs.snapshot().id);
        List<SignalEntity> signals = signalRepo.findBySnapshotId(rs.snapshot().id);

        long openIssues = items.stream().filter(w -> "ISSUE".equals(w.itemType) && "OPEN".equals(w.state)).count();
        long openPrs = items.stream().filter(w -> "PR".equals(w.itemType) && "OPEN".equals(w.state)).count();
        long closedIssues = items.stream().filter(w -> "ISSUE".equals(w.itemType) && !"OPEN".equals(w.state)).count();
        long mergedOrClosedPrs = items.stream().filter(w -> "PR".equals(w.itemType) && !"OPEN".equals(w.state)).count();

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("repository", repositorySummary(rs.repo()));
        out.put("snapshot", snapshotSummary(rs.snapshot()));
        out.put("summary", Map.of(
                "openIssues", openIssues,
                "openPrs", openPrs,
                "closedIssuesAnalyzed", closedIssues,
                "closedOrMergedPrsAnalyzed", mergedOrClosedPrs,
                "totalSignals", signals.size(),
                "attentionSignals", signals.stream().filter(s -> "ATTENTION".equals(s.severity)).count()
        ));
        out.put("signals", signals.stream().map(this::signalMap).toList());
        out.put("workItems", items.stream().map(w -> {
            Map<String, Object> wm = new LinkedHashMap<>();
            wm.put("number", w.ghNumber);
            wm.put("type", w.itemType);
            wm.put("state", w.state);
            wm.put("title", w.title);
            wm.put("htmlUrl", w.htmlUrl);
            wm.put("authorLogin", w.authorLogin);
            wm.put("labels", parseList(w.labelsJson));
            wm.put("commentsCount", w.commentsCount);
            wm.put("reviewCommentsCount", w.reviewCommentsCount);
            wm.put("isDraft", w.isDraft);
            wm.put("createdAt", w.createdAtGh);
            wm.put("updatedAt", w.updatedAtGh);
            wm.put("closedAt", w.closedAtGh);
            wm.put("mergedAt", w.mergedAtGh);
            wm.put("ageDays", w.ageDays);
            wm.put("idleDays", w.idleDays);
            return wm;
        }).toList());
        return out;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getIntelligence(String owner, String repoName) {
        RepoAndSnapshot rs = requireReadySnapshot(owner, repoName);
        List<DistrictEntity> districts = districtRepo.findBySnapshotIdOrderByFileCountDescDistrictKeyAsc(rs.snapshot().id);
        List<DistrictEdgeEntity> edges = edgeRepo.findBySnapshotIdOrderByWeightDesc(rs.snapshot().id);
        Map<String, Object> provenance = parseMap(rs.snapshot().provenanceJson);

        List<Map<String, Object>> hotspots = districts.stream()
                .filter(d -> d.changeHotspotScore > 0 || d.centralityScore > 0)
                .sorted(Comparator.comparingDouble((DistrictEntity d) -> d.changeHotspotScore).reversed()
                        .thenComparing(Comparator.comparingDouble((DistrictEntity d) -> d.centralityScore).reversed()))
                .limit(10)
                .map(this::districtMap)
                .toList();

        Map<String, List<String>> boundaryGroups = new LinkedHashMap<>();
        for (DistrictEntity d : districts) {
            boundaryGroups.computeIfAbsent(d.boundaryRole, k -> new ArrayList<>()).add(d.districtKey);
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("repository", repositorySummary(rs.repo()));
        out.put("snapshot", snapshotSummary(rs.snapshot()));
        out.put("formulas", provenance.getOrDefault("intelligenceFormulas", Map.of()));
        out.put("evidence", extractEvidence(rs.snapshot()));
        out.put("commitsWithFilesCount", rs.snapshot().commitsWithFilesCount);
        out.put("commitsAnalyzed", rs.snapshot().commitsAnalyzed);
        out.put("boundaryGroups", boundaryGroups);
        out.put("hotspots", hotspots);
        out.put("crossModuleCoupling", edges.stream().limit(15).map(this::edgeMap).toList());
        return out;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getReport(String owner, String repoName) {
        Map<String, Object> atlas = getAtlas(owner, repoName);
        Map<String, Object> timeline = getTimeline(owner, repoName, "month");
        Map<String, Object> humans = getHumans(owner, repoName);
        Map<String, Object> unfinished = getUnfinished(owner, repoName);

        Map<String, Object> report = new LinkedHashMap<>();
        report.put("generatedAt", Instant.now());
        report.put("repository", atlas.get("repository"));
        report.put("snapshot", atlas.get("snapshot"));
        report.put("evidence", atlas.get("evidence"));
        report.put("architecture", Map.of(
                "districtCount", ((List<?>) atlas.get("districts")).size(),
                "importEdgeCount", ((List<?>) atlas.get("edges")).size(),
                "topDistricts", ((List<?>) atlas.get("districts")).stream().limit(8).toList()
        ));
        report.put("timeline", Map.of(
                "buckets", timeline.get("buckets"),
                "milestones", timeline.get("milestones"),
                "commitsCount", ((List<?>) timeline.get("commits")).size()
        ));
        report.put("humans", Map.of(
                "contributorCount", ((List<?>) humans.get("contributors")).size(),
                "ownership", humans.get("ownership"),
                "edgeBasis", humans.get("edgeBasis"),
                "topContributors", ((List<?>) humans.get("contributors")).stream().limit(8).toList()
        ));
        report.put("unfinished", Map.of(
                "summary", unfinished.get("summary"),
                "signals", unfinished.get("signals")
        ));
        return report;
    }

    @SuppressWarnings("unchecked")
    public String renderReportMarkdown(Map<String, Object> report) {
        Map<String, Object> repo = (Map<String, Object>) report.get("repository");
        Map<String, Object> snap = (Map<String, Object>) report.get("snapshot");
        Map<String, Object> arch = (Map<String, Object>) report.get("architecture");
        Map<String, Object> humans = (Map<String, Object>) report.get("humans");
        Map<String, Object> unfinished = (Map<String, Object>) report.get("unfinished");
        Map<String, Object> ufSummary = (Map<String, Object>) unfinished.get("summary");

        StringBuilder sb = new StringBuilder();
        sb.append("# FIELD REPORT: ").append(repo.get("fullName")).append("\n\n");
        if (repo.get("description") != null) {
            sb.append("> ").append(repo.get("description")).append("\n\n");
        }
        sb.append("- **Repository:** ").append(repo.get("htmlUrl")).append("\n");
        sb.append("- **Primary Language:** ").append(Objects.toString(repo.get("primaryLanguage"), "Unknown")).append("\n");
        sb.append("- **License:** ").append(Objects.toString(repo.get("licenseSpdx"), "Unspecified")).append("\n");
        sb.append("- **Stars / Forks / Open Issues:** ")
                .append(repo.get("starsCount")).append(" / ")
                .append(repo.get("forksCount")).append(" / ")
                .append(repo.get("openIssuesCount")).append("\n");
        sb.append("- **Snapshot Status:** ").append(snap.get("status"))
                .append(" (analyzed ").append(snap.get("completedAt")).append(")\n");
        sb.append("- **Files Indexed / Commits Analyzed:** ")
                .append(snap.get("filesIndexed")).append(" / ")
                .append(snap.get("commitsAnalyzed")).append("\n\n");

        sb.append("## Architectural Districts\n\n");
        sb.append("| District | Kind | Files | Bytes | Language |\n");
        sb.append("| --- | --- | ---: | ---: | --- |\n");
        for (Object dObj : (List<?>) arch.get("topDistricts")) {
            Map<String, Object> d = (Map<String, Object>) dObj;
            sb.append("| `").append(d.get("districtKey")).append("` | ")
                    .append(d.get("districtKind")).append(" | ")
                    .append(d.get("fileCount")).append(" | ")
                    .append(d.get("totalBytes")).append(" | ")
                    .append(d.get("primaryLanguage")).append(" |\n");
        }

        sb.append("\n## Contributor Constellations\n\n");
        Map<String, Object> ownership = (Map<String, Object>) humans.get("ownership");
        sb.append("- Contributors identified: ").append(humans.get("contributorCount")).append("\n");
        sb.append("- Collaboration edge basis: `").append(humans.get("edgeBasis")).append("`\n");
        if (ownership != null && !ownership.isEmpty()) {
            sb.append("- Top author share: ").append(ownership.get("topAuthorShare"))
                    .append(" (bus factor 50%: ").append(ownership.get("busFactor50")).append(")\n");
        }

        sb.append("\n## Unfinished Business\n\n");
        sb.append("- Open issues: ").append(ufSummary.get("openIssues"))
                .append(" | Open PRs: ").append(ufSummary.get("openPrs"))
                .append(" | Signals: ").append(ufSummary.get("totalSignals")).append("\n\n");
        for (Object sObj : (List<?>) unfinished.get("signals")) {
            Map<String, Object> s = (Map<String, Object>) sObj;
            sb.append("- **[").append(s.get("severity")).append("]** ").append(s.get("title"))
                    .append(" — ").append(s.get("explanation"))
                    .append(" (`").append(s.get("heuristicRule")).append("`)\n");
        }

        sb.append("\n---\n_Generated by FIELDNOTES from real GitHub API data._\n");
        return sb.toString();
    }

    public Map<String, Object> rateLimitMap() {
        GitHubRateLimitTracker.RateLimitSnapshot rl = rateLimitTracker.snapshot();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("authenticated", properties.github().isAuthenticated());
        m.put("limit", rl.limit());
        m.put("remaining", rl.remaining());
        m.put("resetAt", rl.resetAt());
        m.put("exhausted", rl.isExhausted());
        return m;
    }

    private RepoAndSnapshot requireSnapshotBySha(String owner, String repoName, String commitSha) {
        String fullName = owner + "/" + repoName;
        RepositoryEntity repo = repoRepo.findByFullNameIgnoreCase(fullName)
                .orElseThrow(() -> new FieldnotesException("REPOSITORY_NOT_ANALYZED", "Repository '" + fullName + "' has not been analyzed yet.", HttpStatus.NOT_FOUND));
        SnapshotEntity snap = snapshotRepo.findTopByRepositoryIdAndCommitShaAndStatusInOrderByCompletedAtDesc(repo.id, commitSha, READY_STATUSES)
                .orElseThrow(() -> new FieldnotesException("SNAPSHOT_NOT_FOUND", "No cached snapshot found for commit SHA '" + commitSha + "'.", HttpStatus.NOT_FOUND));
        return new RepoAndSnapshot(repo, snap);
    }

    @SuppressWarnings("unchecked")
    private List<Object> extractEvidence(SnapshotEntity snap) {
        Map<String, Object> prov = parseMap(snap.provenanceJson);
        Object existing = prov.get("evidence");
        if (existing instanceof List<?> list && !list.isEmpty()) {
            return (List<Object>) list;
        }
        // Synthesize honest EvidenceRecord list dynamically for older pre-V2 cached snapshots
        Map<String, Object> diag = prov.get("tarballDiagnostics") instanceof Map<?, ?> m
                ? (Map<String, Object>) m : Map.of();
        int parsed = diag.get("parsedSourceFiles") instanceof Number n ? n.intValue() : 0;
        int unresolved = diag.get("unresolvedInternalImports") instanceof Number n ? n.intValue() : 0;
        String edgeBasis = Objects.toString(prov.get("contributorEdgeBasis"), "SHARED_ACTIVE_MONTH");
        String prBasis = Objects.toString(prov.get("prMetricsBasis"), "ISSUES_ENDPOINT_FALLBACK");
        String window = snap.commitsAnalyzed > 0 ? snap.commitsAnalyzed + " analyzed commits" : "Snapshot tree";
        return List.copyOf(com.fieldnotes.analysis.EvidenceModel.buildForSnapshot(
                snap.filesIndexed, snap.tarballParsed, parsed, unresolved,
                snap.commitsAnalyzed, snap.commitsTotalTruncated,
                snap.commitsWithFilesCount, snap.commitsMissingTimestampCount,
                edgeBasis, prBasis, window
        ));
    }

    private RepoAndSnapshot requireReadySnapshot(String owner, String repoName) {
        String fullName = owner + "/" + repoName;
        RepositoryEntity repo = repoRepo.findByFullNameIgnoreCase(fullName)
                .orElseThrow(() -> new FieldnotesException(
                        "REPOSITORY_NOT_ANALYZED",
                        "Repository '" + fullName + "' has not been analyzed yet. Submit it via POST /api/v1/repositories/analyze.",
                        HttpStatus.NOT_FOUND
                ));
        SnapshotEntity snap = snapshotRepo
                .findTopByRepositoryIdAndIsHistoricalFalseAndStatusInOrderByCompletedAtDescStartedAtDesc(repo.id, READY_STATUSES)
                .orElseGet(() -> snapshotRepo.findTopByRepositoryIdAndStatusInOrderByCompletedAtDescStartedAtDesc(repo.id, READY_STATUSES).orElse(null));
        if (snap == null) {
            Optional<SnapshotEntity> latest = snapshotRepo.findTopByRepositoryIdOrderByStartedAtDesc(repo.id);
            if (latest.isPresent() && ("QUEUED".equals(latest.get().status) || "RUNNING".equals(latest.get().status))) {
                throw new FieldnotesException(
                        "ANALYSIS_IN_PROGRESS",
                        "Analysis for '" + fullName + "' is currently running (" + latest.get().stage + ").",
                        HttpStatus.CONFLICT,
                        Map.of("snapshotId", latest.get().id, "stage", latest.get().stage, "progressPct", latest.get().progressPct)
                );
            }
            if (latest.isPresent() && "FAILED".equals(latest.get().status)) {
                throw new FieldnotesException(
                        latest.get().errorCode != null ? latest.get().errorCode : "ANALYSIS_FAILED",
                        latest.get().errorMessage != null ? latest.get().errorMessage : "Latest analysis failed.",
                        HttpStatus.BAD_GATEWAY
                );
            }
            throw new FieldnotesException("SNAPSHOT_NOT_FOUND", "No completed snapshot available for '" + fullName + "'.", HttpStatus.NOT_FOUND);
        }
        return new RepoAndSnapshot(repo, snap);
    }

    private Map<String, Object> repositorySummary(RepositoryEntity r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", r.id);
        m.put("owner", r.owner);
        m.put("name", r.name);
        m.put("fullName", r.fullName);
        m.put("htmlUrl", r.htmlUrl);
        m.put("description", r.description);
        m.put("defaultBranch", r.defaultBranch);
        m.put("primaryLanguage", r.primaryLanguage);
        m.put("licenseSpdx", r.licenseSpdx);
        m.put("topics", parseList(r.topicsJson));
        m.put("languages", parseMap(r.languagesJson));
        m.put("starsCount", r.starsCount);
        m.put("forksCount", r.forksCount);
        m.put("openIssuesCount", r.openIssuesCount);
        m.put("repoSizeKb", r.repoSizeKb);
        m.put("createdAtGh", r.createdAtGh);
        m.put("updatedAtGh", r.updatedAtGh);
        m.put("pushedAtGh", r.pushedAtGh);
        m.put("lastAnalyzedAt", r.lastAnalyzedAt);
        return m;
    }

    private Map<String, Object> snapshotSummary(SnapshotEntity s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("snapshotId", s.id);
        m.put("commitSha", s.commitSha);
        m.put("status", s.status);
        m.put("stage", s.stage);
        m.put("progressPct", s.progressPct);
        m.put("commitsAnalyzed", s.commitsAnalyzed);
        m.put("commitsTotalTruncated", s.commitsTotalTruncated);
        m.put("commitsWithFilesCount", s.commitsWithFilesCount);
        m.put("commitsMissingTimestampCount", s.commitsMissingTimestampCount);
        m.put("issuesAnalyzed", s.issuesAnalyzed);
        m.put("prsAnalyzed", s.prsAnalyzed);
        m.put("filesIndexed", s.filesIndexed);
        m.put("tarballParsed", s.tarballParsed);
        m.put("retryCount", s.retryCount);
        m.put("cancelledAt", s.cancelledAt);
        m.put("errorCode", s.errorCode);
        m.put("errorMessage", s.errorMessage);
        m.put("provenance", parseMap(s.provenanceJson));
        m.put("startedAt", s.startedAt);
        m.put("completedAt", s.completedAt);
        return m;
    }

    private Map<String, Object> districtMap(DistrictEntity d) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("districtKey", d.districtKey);
        m.put("displayName", d.displayName);
        m.put("pathPrefix", d.pathPrefix);
        m.put("districtKind", d.districtKind);
        m.put("fileCount", d.fileCount);
        m.put("totalBytes", d.totalBytes);
        m.put("commitCount", d.commitCount);
        m.put("primaryLanguage", d.primaryLanguage);
        m.put("dominantAuthor", d.dominantAuthor);
        m.put("ownershipShare", d.ownershipShare);
        m.put("contributorCount", d.contributorCount);
        m.put("busFactor50", d.busFactor50);
        m.put("hhiConcentration", d.hhiConcentration);
        m.put("inboundWeight", d.inboundWeight);
        m.put("outboundWeight", d.outboundWeight);
        m.put("centralityScore", d.centralityScore);
        m.put("changeHotspotScore", d.changeHotspotScore);
        m.put("boundaryRole", d.boundaryRole);
        m.put("lastModifiedAt", d.lastModifiedAt);
        m.put("attentionSignalCount", d.attentionSignalCnt);
        m.put("posX", d.posX);
        m.put("posZ", d.posZ);
        m.put("elevation", d.elevation);
        m.put("radius", d.radius);
        m.put("colorToken", d.colorToken);
        m.put("topFiles", parseListObjects(d.topFilesJson));
        m.put("languages", parseMap(d.languagesJson));
        return m;
    }

    private Map<String, Object> edgeMap(DistrictEdgeEntity e) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("source", e.sourceDistrictKey);
        m.put("target", e.targetDistrictKey);
        m.put("kind", e.edgeKind);
        m.put("weight", e.weight);
        m.put("evidence", parseList(e.evidenceJson));
        return m;
    }

    private Map<String, Object> signalMap(SignalEntity s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", s.id);
        m.put("category", s.category);
        m.put("severity", s.severity);
        m.put("title", s.title);
        m.put("explanation", s.explanation);
        m.put("heuristicRule", s.heuristicRule);
        m.put("evidence", parseMap(s.evidenceJson));
        m.put("targetUrl", s.targetUrl);
        return m;
    }

    private Map<String, Object> parseMap(String raw) {
        if (raw == null || raw.isBlank()) return Map.of();
        try {
            return json.mapper().readValue(raw, new TypeReference<LinkedHashMap<String, Object>>() {});
        } catch (IOException ex) {
            return Map.of();
        }
    }

    private List<String> parseList(String raw) {
        if (raw == null || raw.isBlank()) return List.of();
        try {
            return json.mapper().readValue(raw, new TypeReference<List<String>>() {});
        } catch (IOException ex) {
            return List.of();
        }
    }

    private List<Map<String, Object>> parseListObjects(String raw) {
        if (raw == null || raw.isBlank()) return List.of();
        try {
            return json.mapper().readValue(raw, new TypeReference<List<Map<String, Object>>>() {});
        } catch (IOException ex) {
            return List.of();
        }
    }

    private record RepoAndSnapshot(RepositoryEntity repo, SnapshotEntity snapshot) {
    }
}
