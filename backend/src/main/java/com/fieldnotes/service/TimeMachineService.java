package com.fieldnotes.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fieldnotes.analysis.*;
import com.fieldnotes.api.FieldnotesException;
import com.fieldnotes.config.FieldnotesProperties;
import com.fieldnotes.ingestion.*;
import com.fieldnotes.persistence.*;
import java.io.IOException;
import java.time.Instant;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Real revision-pinned Time Machine service.
 * Resolves tags/branches/SHAs to immutable commit SHAs, caches immutable trees
 * permanently, snapshots exact historical structures (never reconstructed from HEAD),
 * and runs SnapshotDiffEngine + GitHub /compare for authoritative diffs.
 */
@Service
public class TimeMachineService {

    private static final List<String> READY_STATUSES = List.of("COMPLETED", "PARTIAL");

    private final FieldnotesProperties properties;
    private final GitHubRestClient gitHubClient;
    private final GitHubRateLimitTracker rateLimitTracker;
    private final TarballDependencyParser tarballParser;
    private final SnapshotPersistenceService persistenceService;
    private final JsonSupport json;

    private final RepositoryJpaRepository repoRepo;
    private final SnapshotJpaRepository snapshotRepo;
    private final DistrictJpaRepository districtRepo;
    private final DistrictEdgeJpaRepository edgeRepo;
    private final SnapshotFileJpaRepository fileRepo;
    private final SnapshotComparisonJpaRepository comparisonRepo;

    public TimeMachineService(
            FieldnotesProperties properties,
            GitHubRestClient gitHubClient,
            GitHubRateLimitTracker rateLimitTracker,
            TarballDependencyParser tarballParser,
            SnapshotPersistenceService persistenceService,
            JsonSupport json,
            RepositoryJpaRepository repoRepo,
            SnapshotJpaRepository snapshotRepo,
            DistrictJpaRepository districtRepo,
            DistrictEdgeJpaRepository edgeRepo,
            SnapshotFileJpaRepository fileRepo,
            SnapshotComparisonJpaRepository comparisonRepo
    ) {
        this.properties = properties;
        this.gitHubClient = gitHubClient;
        this.rateLimitTracker = rateLimitTracker;
        this.tarballParser = tarballParser;
        this.persistenceService = persistenceService;
        this.json = json;
        this.repoRepo = repoRepo;
        this.snapshotRepo = snapshotRepo;
        this.districtRepo = districtRepo;
        this.edgeRepo = edgeRepo;
        this.fileRepo = fileRepo;
        this.comparisonRepo = comparisonRepo;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> listRevisions(String owner, String repoName) {
        RepositoryEntity repo = requireRepo(owner, repoName);
        List<SnapshotEntity> stored = snapshotRepo.findByRepositoryIdAndStatusInOrderByCompletedAtDesc(repo.id, READY_STATUSES);

        Map<String, SnapshotEntity> storedBySha = new LinkedHashMap<>();
        List<Map<String, Object>> snapshotsOut = new ArrayList<>();
        for (SnapshotEntity s : stored) {
            if (s.commitSha != null && !s.commitSha.isBlank()) {
                storedBySha.putIfAbsent(s.commitSha, s);
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("snapshotId", s.id);
            m.put("commitSha", s.commitSha);
            m.put("shortSha", shortSha(s.commitSha));
            m.put("revisionRef", s.revisionRef != null ? s.revisionRef : repo.defaultBranch);
            m.put("isHistorical", s.isHistorical);
            m.put("filesIndexed", s.filesIndexed);
            m.put("tarballParsed", s.tarballParsed);
            m.put("status", s.status);
            m.put("capturedAt", s.completedAt != null ? s.completedAt : s.startedAt);
            snapshotsOut.add(m);
        }

        // Fetch GitHub tags (ETag cached; fails gracefully if rate limited)
        List<Map<String, Object>> tagsOut = new ArrayList<>();
        String tagsWarning = null;
        try {
            String tagsPath = "/repos/" + repo.owner + "/" + repo.name + "/tags?per_page=30";
            JsonNode tagsNode = gitHubClient.getJsonNode(tagsPath, true);
            if (tagsNode.isArray()) {
                for (JsonNode t : tagsNode) {
                    String name = t.path("name").asText();
                    String sha = t.path("commit").path("sha").asText();
                    SnapshotEntity cached = storedBySha.get(sha);
                    Map<String, Object> tm = new LinkedHashMap<>();
                    tm.put("name", name);
                    tm.put("commitSha", sha);
                    tm.put("shortSha", shortSha(sha));
                    tm.put("cached", cached != null);
                    tm.put("snapshotId", cached != null ? cached.id : null);
                    tm.put("tarballParsed", cached != null && cached.tarballParsed);
                    tagsOut.add(tm);
                }
            }
        } catch (FieldnotesException ex) {
            tagsWarning = "Could not load GitHub tags: " + ex.getMessage();
        }

        List<Map<String, Object>> comparisons = comparisonRepo.findByRepositoryIdOrderByCreatedAtDesc(repo.id).stream()
                .limit(10)
                .map(c -> {
                    Map<String, Object> cm = new LinkedHashMap<>();
                    cm.put("comparisonId", c.id);
                    cm.put("baseCommitSha", c.baseCommitSha);
                    cm.put("targetCommitSha", c.targetCommitSha);
                    cm.put("commitsBetween", c.commitsBetween);
                    cm.put("importDiffValid", c.importDiffValid);
                    cm.put("createdAt", c.createdAt);
                    return cm;
                })
                .toList();

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("repository", Map.of("owner", repo.owner, "name", repo.name, "fullName", repo.fullName, "defaultBranch", repo.defaultBranch));
        out.put("storedSnapshots", snapshotsOut);
        out.put("tags", tagsOut);
        out.put("recentComparisons", comparisons);
        out.put("warnings", tagsWarning != null ? List.of(tagsWarning) : List.of());
        return out;
    }

    public Map<String, Object> captureHistoricalSnapshot(String owner, String repoName, String rawRef, boolean includeImports) {
        if (rawRef == null || rawRef.isBlank()) {
            throw new FieldnotesException("INVALID_REVISION_REF", "Provide a valid Git tag, branch name, or commit SHA.", HttpStatus.UNPROCESSABLE_ENTITY);
        }
        String ref = rawRef.trim();
        RepositoryEntity repo = requireRepo(owner, repoName);

        // 1. Resolve ref to immutable commit SHA (cached permanently once resolved)
        String commitPath = "/repos/" + repo.owner + "/" + repo.name + "/commits/" + encodePathSegment(ref);
        JsonNode commitNode;
        try {
            commitNode = ref.matches("^[0-9a-fA-F]{40}$")
                    ? gitHubClient.getImmutableJsonNode(commitPath)
                    : gitHubClient.getJsonNode(commitPath, true);
        } catch (FieldnotesException ex) {
            if ("GITHUB_NOT_FOUND".equals(ex.code())) {
                throw new FieldnotesException("REVISION_NOT_FOUND", "Revision '" + ref + "' does not exist or is inaccessible in " + repo.fullName + ".", HttpStatus.NOT_FOUND);
            }
            throw ex;
        }
        String commitSha = commitNode.path("sha").asText();
        if (commitSha == null || commitSha.isBlank()) {
            throw new FieldnotesException("REVISION_NOT_FOUND", "Could not resolve commit SHA for '" + ref + "'.", HttpStatus.NOT_FOUND);
        }
        String committedAtIso = commitNode.path("commit").path("author").path("date").asText(null);

        // 2. Reuse existing snapshot for this exact SHA if already captured (and satisfies includeImports)
        Optional<SnapshotEntity> existing = snapshotRepo.findTopByRepositoryIdAndCommitShaAndStatusInOrderByCompletedAtDesc(
                repo.id, commitSha, READY_STATUSES
        );
        if (existing.isPresent() && (!includeImports || existing.get().tarballParsed)) {
            return snapshotResponse(repo, existing.get(), true);
        }

        // 3. Fetch IMMUTABLE recursive git tree for THAT EXACT commit SHA
        String treePath = "/repos/" + repo.owner + "/" + repo.name + "/git/trees/" + commitSha + "?recursive=1";
        JsonNode treeRoot = gitHubClient.getImmutableJsonNode(treePath);
        List<String> warnings = new ArrayList<>();
        if (treeRoot.path("truncated").asBoolean(false)) {
            warnings.add("GitHub tree API returned a truncated file list at commit " + shortSha(commitSha) + ".");
        }

        UUID snapshotId = UUID.randomUUID();
        List<DistrictGrouper.TreeBlob> blobs = new ArrayList<>();
        List<SnapshotFileEntity> fileEntities = new ArrayList<>();
        if (treeRoot.has("tree") && treeRoot.get("tree").isArray()) {
            for (JsonNode entry : treeRoot.get("tree")) {
                if ("blob".equals(entry.path("type").asText())) {
                    String path = entry.path("path").asText();
                    long size = entry.path("size").asLong(0);
                    String blobSha = entry.path("sha").asText(null);
                    blobs.add(new DistrictGrouper.TreeBlob(path, size));

                    SnapshotFileEntity fe = new SnapshotFileEntity();
                    fe.id = UUID.randomUUID();
                    fe.snapshotId = snapshotId;
                    fe.path = path;
                    fe.districtKey = DistrictPathClassifier.classify(path).key();
                    fe.sizeBytes = size;
                    fe.blobSha = blobSha;
                    fileEntities.add(fe);
                }
            }
        }

        List<DistrictGrouper.GroupedDistrict> grouped = new DistrictGrouper().group(blobs);

        // 4. Optional tarball at THAT EXACT commit SHA for static import pathways
        boolean tarballParsed = false;
        int parsedFiles = 0;
        int unresolvedImports = 0;
        List<TarballParseResult.ExtractedEdge> extractedEdges = List.of();
        if (includeImports) {
            Optional<byte[]> tarball = gitHubClient.downloadTarball(repo.owner, repo.name, commitSha);
            if (tarball.isPresent()) {
                try {
                    TarballDependencyParser.DetailedParseResult detailed = tarballParser.parseDetailed(tarball.get());
                    TarballParseResult pr = detailed.result();
                    tarballParsed = true;
                    parsedFiles = pr.parsedSourceFiles();
                    unresolvedImports = pr.unresolvedInternalImports();
                    extractedEdges = pr.edges();
                    if (pr.truncatedByFileCap() || pr.truncatedByDecompressedLimit() || pr.truncatedByEntryLimit()) {
                        warnings.add("Tarball parsing reached configured safety ceiling for revision " + shortSha(commitSha) + ".");
                    }
                    if (pr.skippedUnsafeEntries() > 0) {
                        warnings.add("Skipped " + pr.skippedUnsafeEntries() + " unsafe archive entry/entries.");
                    }
                    for (String limitation : detailed.tsAliasStats().configLimitations()) {
                        if (limitation != null && !limitation.isBlank() && !warnings.contains(limitation)) {
                            warnings.add(limitation);
                        }
                    }
                } catch (IOException ex) {
                    warnings.add("Historical tarball parse failed: " + ex.getMessage());
                }
            } else {
                warnings.add("Tarball unavailable at " + shortSha(commitSha) + "; structure captured without static import edges.");
            }
        } else {
            warnings.add("Static import parsing skipped (includeImports=false).");
        }

        Set<String> validKeys = new HashSet<>();
        grouped.forEach(d -> validKeys.add(d.key()));
        List<TarballParseResult.ExtractedEdge> validEdges = extractedEdges.stream()
                .filter(e -> validKeys.contains(e.sourceDistrict()) && validKeys.contains(e.targetDistrict()))
                .toList();
        List<CartographicLayoutEngine.EdgeWeight> edgeWeights = validEdges.stream()
                .map(e -> new CartographicLayoutEngine.EdgeWeight(e.sourceDistrict(), e.targetDistrict(), e.weight()))
                .toList();

        ArchitecturalIntelligenceEngine.IntelligenceReport intel =
                new ArchitecturalIntelligenceEngine().analyze(grouped, edgeWeights, List.of());

        Map<String, CartographicLayoutEngine.PositionedDistrict> positioned = new HashMap<>();
        new CartographicLayoutEngine().layout(grouped, edgeWeights, Map.of())
                .forEach(p -> positioned.put(p.districtKey(), p));

        List<DistrictEntity> distEntities = new ArrayList<>();
        for (DistrictGrouper.GroupedDistrict d : grouped) {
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
            if (di != null) {
                e.inboundWeight = di.inboundWeight();
                e.outboundWeight = di.outboundWeight();
                e.centralityScore = di.centralityScore();
                e.boundaryRole = di.boundaryRole();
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

        List<EvidenceModel.EvidenceRecord> evidence = EvidenceModel.buildForSnapshot(
                blobs.size(), tarballParsed, parsedFiles, unresolvedImports,
                0, false, 0, 0, "NONE", "NONE",
                "Historical revision " + ref + " (" + shortSha(commitSha) + ")"
                        + (committedAtIso != null ? " committed " + committedAtIso : "")
        );

        Map<String, Object> provenance = new LinkedHashMap<>();
        provenance.put("revisionRef", ref);
        provenance.put("commitSha", commitSha);
        provenance.put("committedAt", committedAtIso);
        provenance.put("dependencyEdgeBasis", tarballParsed ? "TARBALL_STATIC_IMPORTS" : "NONE");
        provenance.put("evidence", evidence);
        provenance.put("warnings", warnings);
        provenance.put("isHistorical", true);

        GitHubRateLimitTracker.RateLimitSnapshot rl = rateLimitTracker.snapshot();
        SnapshotEntity snap = new SnapshotEntity();
        snap.id = snapshotId;
        snap.repositoryId = repo.id;
        snap.commitSha = commitSha;
        snap.revisionRef = ref;
        snap.isHistorical = true;
        snap.status = warnings.isEmpty() ? "COMPLETED" : "PARTIAL";
        snap.stage = "DONE";
        snap.progressPct = 100;
        snap.filesIndexed = blobs.size();
        snap.tarballParsed = tarballParsed;
        snap.rateLimitRemaining = rl.remaining();
        snap.rateLimitLimit = rl.limit();
        snap.rateLimitResetAt = rl.resetAt();
        snap.provenanceJson = json.write(provenance);
        snap.startedAt = Instant.now();
        snap.completedAt = Instant.now();

        persistenceService.persistHistoricalSnapshot(snap, distEntities, edgeEntities, fileEntities);
        return snapshotResponse(repo, snap, false);
    }

    public Map<String, Object> compareRevisions(String owner, String repoName, String baseRef, String targetRef, boolean includeImports) {
        if (baseRef == null || baseRef.isBlank() || targetRef == null || targetRef.isBlank()) {
            throw new FieldnotesException("INVALID_COMPARISON", "Select two distinct revisions to compare.", HttpStatus.UNPROCESSABLE_ENTITY);
        }
        RepositoryEntity repo = requireRepo(owner, repoName);
        Map<String, Object> baseRes = captureHistoricalSnapshot(owner, repoName, baseRef, includeImports);
        Map<String, Object> targetRes = captureHistoricalSnapshot(owner, repoName, targetRef, includeImports);

        UUID baseId = (UUID) baseRes.get("snapshotId");
        UUID targetId = (UUID) targetRes.get("snapshotId");
        if (baseId.equals(targetId)) {
            throw new FieldnotesException("SAME_REVISION", "Both selected revisions resolve to the same commit SHA.", HttpStatus.UNPROCESSABLE_ENTITY);
        }

        Optional<SnapshotComparisonEntity> existing = comparisonRepo.findByBaseSnapshotIdAndTargetSnapshotId(baseId, targetId);
        if (existing.isPresent()) {
            return comparisonResponse(existing.get());
        }

        SnapshotEntity baseSnap = snapshotRepo.findById(baseId).orElseThrow();
        SnapshotEntity targetSnap = snapshotRepo.findById(targetId).orElseThrow();

        SnapshotDiffEngine.SnapshotInput baseIn = toDiffInput(baseSnap);
        SnapshotDiffEngine.SnapshotInput targetIn = toDiffInput(targetSnap);
        SnapshotDiffEngine.DiffResult diff = new SnapshotDiffEngine().diff(baseIn, targetIn);

        // Optional immutable /compare/{base}...{target} call for commit & contributor delta
        Integer commitsBetween = null;
        boolean diffTruncated = false;
        List<Map<String, Object>> contributorsBetween = new ArrayList<>();
        try {
            String comparePath = "/repos/" + repo.owner + "/" + repo.name + "/compare/" + baseSnap.commitSha + "..." + targetSnap.commitSha;
            JsonNode cmp = gitHubClient.getImmutableJsonNode(comparePath);
            if (cmp.has("total_commits")) {
                commitsBetween = cmp.path("total_commits").asInt();
                if (commitsBetween > 250) {
                    diffTruncated = true;
                }
            }
            Map<String, Integer> authorCounts = new HashMap<>();
            if (cmp.has("commits") && cmp.get("commits").isArray()) {
                for (JsonNode c : cmp.get("commits")) {
                    String login = c.path("author").isNull() || c.path("author").isMissingNode()
                            ? c.path("commit").path("author").path("name").asText("Unknown")
                            : c.path("author").path("login").asText();
                    authorCounts.merge(login, 1, Integer::sum);
                }
            }
            authorCounts.entrySet().stream()
                    .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                    .limit(12)
                    .forEach(e -> contributorsBetween.add(Map.of("login", e.getKey(), "commits", e.getValue())));
        } catch (FieldnotesException ignored) {
            // Non-fatal: tree & import diff remain completely valid from immutable snapshots
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("baseSnapshot", Map.of(
                "snapshotId", baseSnap.id, "commitSha", baseSnap.commitSha,
                "shortSha", shortSha(baseSnap.commitSha), "revisionRef", Objects.toString(baseSnap.revisionRef, baseRef),
                "filesIndexed", baseSnap.filesIndexed, "tarballParsed", baseSnap.tarballParsed
        ));
        payload.put("targetSnapshot", Map.of(
                "snapshotId", targetSnap.id, "commitSha", targetSnap.commitSha,
                "shortSha", shortSha(targetSnap.commitSha), "revisionRef", Objects.toString(targetSnap.revisionRef, targetRef),
                "filesIndexed", targetSnap.filesIndexed, "tarballParsed", targetSnap.tarballParsed
        ));
        payload.put("commitsBetween", commitsBetween);
        payload.put("diffTruncated", diffTruncated);
        payload.put("contributorsBetween", contributorsBetween);
        payload.put("diff", diff);

        SnapshotComparisonEntity entity = new SnapshotComparisonEntity();
        entity.id = UUID.randomUUID();
        entity.repositoryId = repo.id;
        entity.baseSnapshotId = baseSnap.id;
        entity.targetSnapshotId = targetSnap.id;
        entity.baseCommitSha = baseSnap.commitSha;
        entity.targetCommitSha = targetSnap.commitSha;
        entity.commitsBetween = commitsBetween;
        entity.diffTruncated = diffTruncated;
        entity.importDiffValid = diff.importDiffValid();
        entity.diffJson = json.write(payload);
        entity.createdAt = Instant.now();
        comparisonRepo.save(entity);

        return comparisonResponse(entity);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getComparison(UUID comparisonId) {
        SnapshotComparisonEntity entity = comparisonRepo.findById(comparisonId)
                .orElseThrow(() -> new FieldnotesException("COMPARISON_NOT_FOUND", "Snapshot comparison not found.", HttpStatus.NOT_FOUND));
        return comparisonResponse(entity);
    }

    private SnapshotDiffEngine.SnapshotInput toDiffInput(SnapshotEntity snap) {
        List<DistrictEntity> dists = districtRepo.findBySnapshotIdOrderByFileCountDescDistrictKeyAsc(snap.id);
        List<DistrictEdgeEntity> edges = edgeRepo.findBySnapshotIdOrderByWeightDesc(snap.id);
        List<SnapshotFileEntity> files = fileRepo.findBySnapshotIdOrderByPathAsc(snap.id);
        boolean truncated = snap.provenanceJson != null && snap.provenanceJson.contains("truncated file list");
        Instant committedAt = null;
        try {
            JsonNode prov = json.mapper().readTree(snap.provenanceJson == null ? "{}" : snap.provenanceJson);
            if (prov.has("committedAt") && !prov.get("committedAt").isNull()) {
                committedAt = Instant.parse(prov.get("committedAt").asText());
            }
        } catch (Exception ignored) {
        }

        return new SnapshotDiffEngine.SnapshotInput(
                snap.commitSha,
                snap.tarballParsed,
                truncated,
                committedAt,
                0.0,
                0,
                dists.stream().map(d -> new SnapshotDiffEngine.SnapshotDistrict(
                        d.districtKey, d.districtKind, d.fileCount, d.totalBytes, d.primaryLanguage, d.boundaryRole
                )).toList(),
                edges.stream().map(e -> new SnapshotDiffEngine.SnapshotEdge(
                        e.sourceDistrictKey, e.targetDistrictKey, e.weight
                )).toList(),
                files.stream().map(f -> new SnapshotDiffEngine.SnapshotFile(
                        f.path, f.districtKey, f.sizeBytes, f.blobSha
                )).toList()
        );
    }

    private Map<String, Object> snapshotResponse(RepositoryEntity repo, SnapshotEntity snap, boolean cached) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("snapshotId", snap.id);
        out.put("fullName", repo.fullName);
        out.put("commitSha", snap.commitSha);
        out.put("shortSha", shortSha(snap.commitSha));
        out.put("revisionRef", snap.revisionRef);
        out.put("filesIndexed", snap.filesIndexed);
        out.put("tarballParsed", snap.tarballParsed);
        out.put("status", snap.status);
        out.put("cached", cached);
        return out;
    }

    private Map<String, Object> comparisonResponse(SnapshotComparisonEntity entity) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("comparisonId", entity.id);
        out.put("createdAt", entity.createdAt);
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> parsed = json.mapper().readValue(entity.diffJson, LinkedHashMap.class);
            out.putAll(parsed);
        } catch (IOException ex) {
            out.put("error", "Stored comparison payload could not be parsed.");
        }
        return out;
    }

    private RepositoryEntity requireRepo(String owner, String repoName) {
        String full = owner + "/" + repoName;
        return repoRepo.findByFullNameIgnoreCase(full)
                .orElseThrow(() -> new FieldnotesException("REPOSITORY_NOT_ANALYZED", "Analyze '" + full + "' first before exploring historical revisions.", HttpStatus.NOT_FOUND));
    }

    private String shortSha(String sha) {
        if (sha == null) return "";
        return sha.length() > 7 ? sha.substring(0, 7) : sha;
    }

    private String encodePathSegment(String s) {
        return s.replace(" ", "%20");
    }
}
