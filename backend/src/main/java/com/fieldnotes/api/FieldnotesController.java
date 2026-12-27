package com.fieldnotes.api;

import com.fieldnotes.cache.SnapshotCache;
import com.fieldnotes.config.FieldnotesProperties;
import com.fieldnotes.service.AnalysisJobService;
import com.fieldnotes.service.RepositoryQueryService;
import com.fieldnotes.service.TimeMachineService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class FieldnotesController {

    public record AnalyzeRequest(
            @NotBlank(message = "GitHub repository URL is required") String url,
            boolean forceRefresh
    ) {
    }

    public record RevisionSnapshotRequest(
            @NotBlank(message = "Revision ref (tag, branch, or commit SHA) is required") String ref,
            Boolean includeImports
    ) {
    }

    public record CompareRevisionsRequest(
            @NotBlank(message = "baseRef is required") String baseRef,
            @NotBlank(message = "targetRef is required") String targetRef,
            Boolean includeImports
    ) {
    }

    private final Environment environment;
    private final FieldnotesProperties properties;
    private final SnapshotCache snapshotCache;
    private final AnalysisJobService analysisJobService;
    private final RepositoryQueryService queryService;
    private final TimeMachineService timeMachineService;

    public FieldnotesController(
            Environment environment,
            FieldnotesProperties properties,
            SnapshotCache snapshotCache,
            AnalysisJobService analysisJobService,
            RepositoryQueryService queryService,
            TimeMachineService timeMachineService
    ) {
        this.environment = environment;
        this.properties = properties;
        this.snapshotCache = snapshotCache;
        this.analysisJobService = analysisJobService;
        this.queryService = queryService;
        this.timeMachineService = timeMachineService;
    }

    @GetMapping("/health")
    public Map<String, Object> health() {
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("status", "ok");
        res.put("profiles", environment.getActiveProfiles());
        res.put("cacheBackend", snapshotCache.backendName());
        res.put("demoRepoUrl", properties.demo().repoUrl());
        res.put("rateLimit", queryService.rateLimitMap());
        return res;
    }

    @GetMapping("/repositories")
    public Map<String, Object> listRepositories(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int pageSize
    ) {
        return queryService.listRepositories(page, pageSize);
    }

    @PostMapping("/repositories/analyze")
    public ResponseEntity<AnalysisJobService.EnqueueResult> analyze(
            @Valid @RequestBody AnalyzeRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey
    ) {
        AnalysisJobService.EnqueueResult result = analysisJobService.enqueue(
                request.url(),
                request.forceRefresh(),
                idempotencyKey
        );
        HttpStatus status = result.cached() ? HttpStatus.OK : HttpStatus.ACCEPTED;
        return ResponseEntity.status(status).body(result);
    }

    @GetMapping("/analyses/{snapshotId}")
    public Map<String, Object> getAnalysis(@PathVariable UUID snapshotId) {
        return queryService.getAnalysisStatus(snapshotId);
    }

    @PostMapping("/analyses/{snapshotId}/cancel")
    public AnalysisJobService.CancelResult cancelAnalysis(@PathVariable UUID snapshotId) {
        return analysisJobService.cancel(snapshotId);
    }

    @GetMapping("/repositories/{owner}/{repo}/intelligence")
    public Map<String, Object> getIntelligence(@PathVariable String owner, @PathVariable String repo) {
        return queryService.getIntelligence(owner, repo);
    }

    @GetMapping("/repositories/{owner}/{repo}/atlas")
    public Map<String, Object> getAtlas(
            @PathVariable String owner,
            @PathVariable String repo,
            @RequestParam(required = false) String sha
    ) {
        return queryService.getAtlas(owner, repo, sha);
    }

    @GetMapping("/repositories/{owner}/{repo}/revisions")
    public Map<String, Object> listRevisions(@PathVariable String owner, @PathVariable String repo) {
        return timeMachineService.listRevisions(owner, repo);
    }

    @PostMapping("/repositories/{owner}/{repo}/revisions/snapshot")
    public Map<String, Object> snapshotRevision(
            @PathVariable String owner,
            @PathVariable String repo,
            @Valid @RequestBody RevisionSnapshotRequest request
    ) {
        return timeMachineService.captureHistoricalSnapshot(
                owner, repo, request.ref(), request.includeImports() == null || request.includeImports()
        );
    }

    @PostMapping("/repositories/{owner}/{repo}/compare")
    public Map<String, Object> compareRevisions(
            @PathVariable String owner,
            @PathVariable String repo,
            @Valid @RequestBody CompareRevisionsRequest request
    ) {
        return timeMachineService.compareRevisions(
                owner, repo, request.baseRef(), request.targetRef(),
                request.includeImports() == null || request.includeImports()
        );
    }

    @GetMapping("/repositories/{owner}/{repo}/comparisons/{comparisonId}")
    public Map<String, Object> getComparison(
            @PathVariable String owner,
            @PathVariable String repo,
            @PathVariable UUID comparisonId
    ) {
        return timeMachineService.getComparison(comparisonId);
    }

    @GetMapping("/repositories/{owner}/{repo}/atlas/districts")
    public Map<String, Object> getDistrictDetail(
            @PathVariable String owner,
            @PathVariable String repo,
            @RequestParam String key
    ) {
        return queryService.getDistrictDetail(owner, repo, key);
    }

    @GetMapping("/repositories/{owner}/{repo}/timeline")
    public Map<String, Object> getTimeline(
            @PathVariable String owner,
            @PathVariable String repo,
            @RequestParam(defaultValue = "month") String granularity
    ) {
        return queryService.getTimeline(owner, repo, granularity);
    }

    @GetMapping("/repositories/{owner}/{repo}/humans")
    public Map<String, Object> getHumans(@PathVariable String owner, @PathVariable String repo) {
        return queryService.getHumans(owner, repo);
    }

    @GetMapping("/repositories/{owner}/{repo}/unfinished")
    public Map<String, Object> getUnfinished(@PathVariable String owner, @PathVariable String repo) {
        return queryService.getUnfinished(owner, repo);
    }

    @GetMapping("/repositories/{owner}/{repo}/report")
    public ResponseEntity<?> getReport(
            @PathVariable String owner,
            @PathVariable String repo,
            @RequestParam(defaultValue = "json") String format
    ) {
        Map<String, Object> report = queryService.getReport(owner, repo);
        if ("markdown".equalsIgnoreCase(format) || "md".equalsIgnoreCase(format)) {
            String md = queryService.renderReportMarkdown(report);
            return ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + owner + "-" + repo + "-field-report.md\"")
                    .contentType(new MediaType("text", "markdown"))
                    .body(md);
        }
        return ResponseEntity.ok(report);
    }
}
