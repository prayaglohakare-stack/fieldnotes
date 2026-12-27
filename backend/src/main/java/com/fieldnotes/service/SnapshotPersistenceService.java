package com.fieldnotes.service;

import com.fieldnotes.cache.SnapshotCache;
import com.fieldnotes.ingestion.GitHubRateLimitTracker;
import com.fieldnotes.persistence.*;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Dedicated Spring bean owning every @Transactional boundary for snapshots.
 * Avoids Spring AOP self-invocation bypasses that occur when @Transactional
 * methods are called inside the same service class.
 */
@Service
public class SnapshotPersistenceService {

    private static final Logger log = LoggerFactory.getLogger(SnapshotPersistenceService.class);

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
    private final SnapshotFileJpaRepository snapshotFileRepo;
    private final SnapshotCache snapshotCache;
    private final JsonSupport json;

    public SnapshotPersistenceService(
            RepositoryJpaRepository repoRepo,
            SnapshotJpaRepository snapshotRepo,
            DistrictJpaRepository districtRepo,
            DistrictEdgeJpaRepository edgeRepo,
            CommitJpaRepository commitRepo,
            ContributorJpaRepository contributorRepo,
            ContributorEdgeJpaRepository contributorEdgeRepo,
            WorkItemJpaRepository workItemRepo,
            SignalJpaRepository signalRepo,
            MilestoneJpaRepository milestoneRepo,
            SnapshotFileJpaRepository snapshotFileRepo,
            SnapshotCache snapshotCache,
            JsonSupport json
    ) {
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
        this.snapshotFileRepo = snapshotFileRepo;
        this.snapshotCache = snapshotCache;
        this.json = json;
    }

    @Transactional
    public void updateProgress(UUID snapshotId, String status, String stage, int pct) {
        snapshotRepo.findById(snapshotId).ifPresent(snap -> {
            if ("CANCELLED".equals(snap.status)) {
                return;
            }
            snap.status = status;
            snap.stage = stage;
            snap.progressPct = pct;
            snapshotRepo.save(snap);
        });
    }

    @Transactional
    public void markFailed(UUID snapshotId, String errorCode, String message, GitHubRateLimitTracker.RateLimitSnapshot rl) {
        snapshotRepo.findById(snapshotId).ifPresent(snap -> {
            if ("CANCELLED".equals(snap.status)) {
                return;
            }
            snap.status = "FAILED";
            snap.stage = "FAILED";
            snap.errorCode = errorCode;
            snap.errorMessage = message;
            if (rl != null) {
                snap.rateLimitRemaining = rl.remaining();
                snap.rateLimitLimit = rl.limit();
                snap.rateLimitResetAt = rl.resetAt();
            }
            snap.completedAt = Instant.now();
            snapshotRepo.save(snap);
        });
    }

    @Transactional
    public void markCancelled(UUID snapshotId) {
        snapshotRepo.findById(snapshotId).ifPresent(snap -> {
            if ("COMPLETED".equals(snap.status) || "PARTIAL".equals(snap.status) || "FAILED".equals(snap.status)) {
                return;
            }
            Instant now = Instant.now();
            snap.status = "CANCELLED";
            snap.stage = "CANCELLED";
            snap.errorCode = "ANALYSIS_CANCELLED";
            snap.errorMessage = "Analysis was cancelled by user request.";
            snap.cancelledAt = now;
            snap.completedAt = now;
            snapshotRepo.save(snap);
        });
    }

    /**
     * Reconciles snapshots left in QUEUED or RUNNING by an unclean process restart
     * so clients never poll orphaned jobs indefinitely.
     */
    @Transactional
    public int reconcileOrphanedSnapshots() {
        List<SnapshotEntity> orphans = snapshotRepo.findByStatusIn(List.of("QUEUED", "RUNNING"));
        if (orphans.isEmpty()) {
            return 0;
        }
        Instant now = Instant.now();
        for (SnapshotEntity snap : orphans) {
            snap.status = "FAILED";
            snap.stage = "FAILED";
            snap.errorCode = "INTERRUPTED_BY_RESTART";
            snap.errorMessage = "Analysis was interrupted when the backend restarted. Re-survey to retry.";
            snap.completedAt = now;
        }
        snapshotRepo.saveAll(orphans);
        log.warn("Reconciled {} orphaned QUEUED/RUNNING snapshot(s) as INTERRUPTED_BY_RESTART", orphans.size());
        return orphans.size();
    }

    @Transactional
    public void persistSnapshotArtifacts(
            UUID repoId,
            UUID snapshotId,
            String commitSha,
            int filesIndexed,
            boolean tarballParsed,
            boolean commitsTruncated,
            int commitsWithFilesCount,
            int commitsMissingTimestampCount,
            int issuesCount,
            int prsCount,
            List<DistrictEntity> distEntities,
            List<DistrictEdgeEntity> edgeEntities,
            List<CommitEntity> commitEntities,
            List<ContributorEntity> contribEntities,
            List<ContributorEdgeEntity> contribEdgeEntities,
            List<WorkItemEntity> workEntities,
            List<SignalEntity> signalEntities,
            List<MilestoneEntity> milestones,
            List<SnapshotFileEntity> fileEntities,
            Map<String, Object> provenance,
            GitHubRateLimitTracker.RateLimitSnapshot rl,
            boolean hasWarnings
    ) {
        SnapshotEntity snap = snapshotRepo.findById(snapshotId).orElseThrow();
        if ("CANCELLED".equals(snap.status)) {
            return;
        }

        districtRepo.saveAll(distEntities);
        edgeRepo.saveAll(edgeEntities);
        commitRepo.saveAll(commitEntities);
        contributorRepo.saveAll(contribEntities);
        contributorEdgeRepo.saveAll(contribEdgeEntities);
        workItemRepo.saveAll(workEntities);
        signalRepo.saveAll(signalEntities);
        milestoneRepo.saveAll(milestones);
        if (fileEntities != null && !fileEntities.isEmpty()) {
            snapshotFileRepo.saveAll(fileEntities);
        }

        snap.commitSha = commitSha;
        snap.status = hasWarnings ? "PARTIAL" : "COMPLETED";
        snap.stage = "DONE";
        snap.progressPct = 100;
        snap.commitsAnalyzed = commitEntities.size();
        snap.commitsTotalTruncated = commitsTruncated;
        snap.commitsWithFilesCount = commitsWithFilesCount;
        snap.commitsMissingTimestampCount = commitsMissingTimestampCount;
        snap.issuesAnalyzed = issuesCount;
        snap.prsAnalyzed = prsCount;
        snap.filesIndexed = filesIndexed;
        snap.tarballParsed = tarballParsed;
        if (rl != null) {
            snap.rateLimitRemaining = rl.remaining();
            snap.rateLimitLimit = rl.limit();
            snap.rateLimitResetAt = rl.resetAt();
        }
        snap.provenanceJson = json.write(provenance);
        snap.completedAt = Instant.now();
        snapshotRepo.save(snap);

        RepositoryEntity repo = repoRepo.findById(repoId).orElseThrow();
        repo.lastAnalyzedAt = snap.completedAt;
        repoRepo.save(repo);
        snapshotCache.evictNamespace("view:" + repo.fullName.toLowerCase(Locale.ROOT));
    }

    @Transactional
    public void persistHistoricalSnapshot(
            SnapshotEntity snap,
            List<DistrictEntity> distEntities,
            List<DistrictEdgeEntity> edgeEntities,
            List<SnapshotFileEntity> fileEntities
    ) {
        snapshotRepo.save(snap);
        if (!distEntities.isEmpty()) districtRepo.saveAll(distEntities);
        if (!edgeEntities.isEmpty()) edgeRepo.saveAll(edgeEntities);
        if (!fileEntities.isEmpty()) snapshotFileRepo.saveAll(fileEntities);
    }
}
