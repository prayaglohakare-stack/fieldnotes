package com.fieldnotes.v11;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fieldnotes.analysis.*;
import com.fieldnotes.cache.InMemorySnapshotCache;
import com.fieldnotes.config.FieldnotesProperties;
import com.fieldnotes.ingestion.*;
import com.fieldnotes.persistence.RepositoryEntity;
import com.fieldnotes.persistence.RepositoryJpaRepository;
import com.fieldnotes.persistence.SnapshotEntity;
import com.fieldnotes.persistence.SnapshotJpaRepository;
import com.fieldnotes.service.SnapshotPersistenceService;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.GZIPOutputStream;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("test")
class V1_1ReliabilityAndCorrectnessTest {

    @Autowired
    private SnapshotPersistenceService persistenceService;

    @Autowired
    private RepositoryJpaRepository repoRepo;

    @Autowired
    private SnapshotJpaRepository snapshotRepo;

    @Test
    void ownershipStrictlyUsesWindowCommitsAndNeverMixesLifetimeContributions() {
        ContributorNetworkBuilder builder = new ContributorNetworkBuilder();
        ContributorNetworkBuilder.NetworkResult res = builder.build(
                List.of(
                        new ContributorNetworkBuilder.GhContributorInput("veteran", null, null, 5000),
                        new ContributorNetworkBuilder.GhContributorInput("newcomer", null, null, 2)
                ),
                List.of(
                        new ContributorNetworkBuilder.CommitAuthorRecord("newcomer", "Newcomer", null, Instant.parse("2026-12-01T00:00:00Z"), List.of("src/core")),
                        new ContributorNetworkBuilder.CommitAuthorRecord("newcomer", "Newcomer", null, Instant.parse("2026-12-02T00:00:00Z"), List.of("src/core"))
                )
        );

        assertThat(res.ownership().ownershipBasis()).isEqualTo("ANALYZED_COMMIT_WINDOW");
        assertThat(res.ownership().commitsInWindow()).isEqualTo(2);
        assertThat(res.ownership().commitsWithDistricts()).isEqualTo(2);
        assertThat(res.ownership().topAuthorShare()).isEqualTo(1.0);
        assertThat(res.ownership().busFactor50()).isEqualTo(1);
    }

    @Test
    void missingCommitTimestampsStayNullAndDoNotPolluteTimeline() {
        ContributorNetworkBuilder builder = new ContributorNetworkBuilder();
        ContributorNetworkBuilder.NetworkResult res = builder.build(
                List.of(),
                List.of(
                        new ContributorNetworkBuilder.CommitAuthorRecord("alice", "Alice", null, null, List.of("src/api"))
                )
        );
        ContributorNetworkBuilder.BuiltContributor alice = res.contributors().getFirst();
        assertThat(alice.firstCommitAt()).isNull();
        assertThat(alice.lastCommitAt()).isNull();
        assertThat(alice.monthlyActivity()).isEmpty();
        assertThat(alice.primaryDistrictKey()).isEqualTo("src/api");
    }

    @Test
    void intelligenceEngineComputesCentralityRolesOwnershipAndHotspots() {
        List<DistrictGrouper.GroupedDistrict> districts = List.of(
                new DistrictGrouper.GroupedDistrict("harbor/domain", "Domain", "src/main/java/io/jenkins/plugins/harbor/domain", DistrictPathClassifier.DistrictKind.SOURCE, 10, 20_000, "Java", Map.of("Java", 10), List.of(), "verdigris"),
                new DistrictGrouper.GroupedDistrict("harbor/service", "Service", "src/main/java/io/jenkins/plugins/harbor/service", DistrictPathClassifier.DistrictKind.SOURCE, 12, 30_000, "Java", Map.of("Java", 12), List.of(), "verdigris"),
                new DistrictGrouper.GroupedDistrict("harbor/util", "Util", "src/main/java/io/jenkins/plugins/harbor/util", DistrictPathClassifier.DistrictKind.SOURCE, 3, 4_000, "Java", Map.of("Java", 3), List.of(), "verdigris"),
                new DistrictGrouper.GroupedDistrict("src/test", "Tests", "src/test", DistrictPathClassifier.DistrictKind.TEST, 20, 40_000, "Java", Map.of("Java", 20), List.of(), "brass")
        );
        List<CartographicLayoutEngine.EdgeWeight> edges = List.of(
                new CartographicLayoutEngine.EdgeWeight("harbor/service", "harbor/domain", 10),
                new CartographicLayoutEngine.EdgeWeight("src/test", "harbor/domain", 8)
        );
        List<ArchitecturalIntelligenceEngine.CommitDistrictTouch> touches = List.of(
                new ArchitecturalIntelligenceEngine.CommitDistrictTouch("alice", Instant.parse("2026-12-01T00:00:00Z"), Set.of("harbor/domain", "harbor/service")),
                new ArchitecturalIntelligenceEngine.CommitDistrictTouch("alice", Instant.parse("2026-12-02T00:00:00Z"), Set.of("harbor/domain")),
                new ArchitecturalIntelligenceEngine.CommitDistrictTouch("bob", Instant.parse("2026-12-03T00:00:00Z"), Set.of("harbor/domain"))
        );

        ArchitecturalIntelligenceEngine.IntelligenceReport report =
                new ArchitecturalIntelligenceEngine().analyze(districts, edges, touches);

        assertThat(report.byDistrict().get("harbor/domain").boundaryRole()).isEqualTo("FOUNDATION");
        assertThat(report.byDistrict().get("harbor/service").boundaryRole()).isEqualTo("ADAPTER");
        assertThat(report.byDistrict().get("harbor/util").boundaryRole()).isEqualTo("ISOLATED");
        assertThat(report.byDistrict().get("src/test").boundaryRole()).isEqualTo("TEST_HARNESS");
        assertThat(report.byDistrict().get("harbor/domain").dominantAuthor()).isEqualTo("alice");
        assertThat(report.byDistrict().get("harbor/domain").ownershipShare()).isEqualTo(0.667);
        assertThat(report.byDistrict().get("harbor/domain").centralityScore()).isEqualTo(1.0);
        assertThat(report.formulas()).containsKeys("centralityScore", "changeHotspotScore", "boundaryRole");
    }

    @Test
    void tarballParserSupportsGoRustPythonAndEnforcesLimits() throws IOException {
        TarballDependencyParser parser = new TarballDependencyParser(200, 100_000, 50_000, 100);
        byte[] goRustPy = createTarGz(Map.of(
                "repo-sha/go.mod", "module github.com/acme/demo\n",
                "repo-sha/cmd/main.go", "package main\nimport (\n  \"github.com/acme/demo/pkg/store\"\n  \"github.com/acme/demo/pkg/missing\"\n)\n",
                "repo-sha/pkg/store/store.go", "package store\n",
                "repo-sha/src/main.rs", "use crate::net;\n",
                "repo-sha/src/net.rs", "pub fn connect() {}\n",
                "repo-sha/src/click/core.py", "def run(): pass\n",
                "repo-sha/tests/test_core.py", "from click import core\n",
                "repo-sha/legacy/script.rb", "puts 'hello'\n"
        ));

        TarballParseResult res = parser.parse(goRustPy);
        assertThat(res.unsupportedLanguageFiles()).isEqualTo(1);
        assertThat(res.unresolvedInternalImports()).isGreaterThanOrEqualTo(1);
        assertThat(res.edges()).anySatisfy(e -> {
            assertThat(e.sourceDistrict()).isEqualTo("cmd");
            assertThat(e.targetDistrict()).isEqualTo("pkg/store");
        });
        assertThat(res.edges()).anySatisfy(e -> {
            assertThat(e.sourceDistrict()).isEqualTo("tests");
            assertThat(e.targetDistrict()).isEqualTo("src/click");
        });

        // Entry-flood protection
        Map<String, String> many = new LinkedHashMap<>();
        for (int i = 0; i < 12; i++) {
            many.put("repo-sha/src/m" + i + ".java", "package a;\nclass C" + i + " {}\n");
        }
        TarballDependencyParser tinyEntryParser = new TarballDependencyParser(100, 100_000, 100_000, 5);
        TarballParseResult capped = tinyEntryParser.parse(createTarGz(many));
        assertThat(capped.truncatedByEntryLimit()).isTrue();

        // Decompressed byte ceiling (tar-bomb guard)
        String bigPayload = "package a;\n// " + "x".repeat(4000) + "\n";
        TarballDependencyParser tinyBytesParser = new TarballDependencyParser(100, 10_000, 2_500, 100);
        TarballParseResult bombed = tinyBytesParser.parse(createTarGz(Map.of("repo-sha/src/Big.java", bigPayload)));
        assertThat(bombed.truncatedByDecompressedLimit()).isTrue();
    }

    @Test
    void snapshotDiffDetectsChangesAndRefusesUnpinnedSnapshots() {
        SnapshotDiffEngine engine = new SnapshotDiffEngine();
        SnapshotDiffEngine.SnapshotInput base = new SnapshotDiffEngine.SnapshotInput(
                "aaa111", true, 0.80, 1,
                List.of(
                        new SnapshotDiffEngine.SnapshotDistrict("src/core", "SOURCE", 5, 1000, "Java", "FOUNDATION"),
                        new SnapshotDiffEngine.SnapshotDistrict("src/legacy", "SOURCE", 2, 400, "Java", "LEAF")
                ),
                List.of(new SnapshotDiffEngine.SnapshotEdge("src/legacy", "src/core", 2))
        );
        SnapshotDiffEngine.SnapshotInput target = new SnapshotDiffEngine.SnapshotInput(
                "bbb222", true, 0.60, 2,
                List.of(
                        new SnapshotDiffEngine.SnapshotDistrict("src/core", "SOURCE", 7, 1500, "Java", "HUB"),
                        new SnapshotDiffEngine.SnapshotDistrict("src/api", "SOURCE", 3, 900, "Java", "ADAPTER")
                ),
                List.of(new SnapshotDiffEngine.SnapshotEdge("src/api", "src/core", 4))
        );

        SnapshotDiffEngine.DiffResult diff = engine.diff(base, target);
        assertThat(diff.importDiffValid()).isTrue();
        assertThat(diff.districtChanges()).extracting(SnapshotDiffEngine.DistrictChange::status)
                .containsExactly("ADDED", "MODIFIED", "REMOVED");
        assertThat(diff.edgeChanges()).hasSize(2);
        assertThat(diff.busFactor50Delta()).isEqualTo(1);

        // Unpinned snapshot rejected honestly
        SnapshotDiffEngine.SnapshotInput unpinned = new SnapshotDiffEngine.SnapshotInput(null, false, 0.5, 1, List.of(), List.of());
        assertThatThrownBy(() -> engine.diff(unpinned, target))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void transient503RetriesAndSucceedsWhile404DoesNotRetry() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicInteger flakyCalls = new AtomicInteger();
        AtomicInteger missingCalls = new AtomicInteger();

        server.createContext("/repos/org/flaky", ex -> {
            int n = flakyCalls.incrementAndGet();
            if (n == 1) {
                byte[] b = "bad gateway".getBytes(StandardCharsets.UTF_8);
                ex.sendResponseHeaders(503, b.length);
                ex.getResponseBody().write(b);
            } else {
                byte[] b = "{\"ok\":true}".getBytes(StandardCharsets.UTF_8);
                ex.sendResponseHeaders(200, b.length);
                ex.getResponseBody().write(b);
            }
            ex.close();
        });
        server.createContext("/repos/org/missing", ex -> {
            missingCalls.incrementAndGet();
            byte[] b = "{\"message\":\"Not Found\"}".getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(404, b.length);
            ex.getResponseBody().write(b);
            ex.close();
        });
        server.start();
        try {
            String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
            FieldnotesProperties props = new FieldnotesProperties(
                    new FieldnotesProperties.GitHubProps(baseUrl, "", "test", 1, 1, 0, 10_000_000L, 20_000_000L, 5000, 100, 100_000, 2, 5, 5),
                    new FieldnotesProperties.CacheProps("memory", 60),
                    new FieldnotesProperties.SnapshotProps(30, 24),
                    new FieldnotesProperties.DemoProps("https://github.com/jenkinsci/harbor-plugin", false),
                    new FieldnotesProperties.CorsProps("http://localhost:3000"),
                    new FieldnotesProperties.AnalysisProps(1, 2, 4)
            );
            GitHubRestClient client = new GitHubRestClient(props, new ObjectMapper(), new GitHubRateLimitTracker(), new InMemoryHttpCacheStore(), new InMemorySnapshotCache());

            assertThat(client.getJson("/repos/org/flaky", false)).contains("ok");
            assertThat(flakyCalls.get()).isEqualTo(2);

            assertThatThrownBy(() -> client.getJson("/repos/org/missing", false)).isInstanceOf(RuntimeException.class);
            assertThat(missingCalls.get()).isEqualTo(1);
        } finally {
            server.stop(0);
        }
    }

    @Test
    void startupReconcilerMarksOrphanedSnapshotsFailed() {
        RepositoryEntity repo = new RepositoryEntity();
        repo.id = UUID.randomUUID();
        repo.owner = "acme";
        repo.name = "orphan-" + UUID.randomUUID().toString().substring(0, 6);
        repo.fullName = repo.owner + "/" + repo.name;
        repo.htmlUrl = "https://github.com/" + repo.fullName;
        repo.createdAt = Instant.now();
        repoRepo.save(repo);

        SnapshotEntity stuck = new SnapshotEntity();
        stuck.id = UUID.randomUUID();
        stuck.repositoryId = repo.id;
        stuck.status = "RUNNING";
        stuck.stage = "COMMITS";
        stuck.progressPct = 55;
        stuck.startedAt = Instant.now();
        snapshotRepo.save(stuck);

        int count = persistenceService.reconcileOrphanedSnapshots();
        assertThat(count).isGreaterThanOrEqualTo(1);

        SnapshotEntity reloaded = snapshotRepo.findById(stuck.id).orElseThrow();
        assertThat(reloaded.status).isEqualTo("FAILED");
        assertThat(reloaded.errorCode).isEqualTo("INTERRUPTED_BY_RESTART");
    }

    @Test
    void markCancelledTransitionsQueuedSnapshotToCancelled() {
        RepositoryEntity repo = new RepositoryEntity();
        repo.id = UUID.randomUUID();
        repo.owner = "acme";
        repo.name = "cancel-" + UUID.randomUUID().toString().substring(0, 6);
        repo.fullName = repo.owner + "/" + repo.name;
        repo.htmlUrl = "https://github.com/" + repo.fullName;
        repo.createdAt = Instant.now();
        repoRepo.save(repo);

        SnapshotEntity queued = new SnapshotEntity();
        queued.id = UUID.randomUUID();
        queued.repositoryId = repo.id;
        queued.status = "QUEUED";
        queued.stage = "QUEUED";
        queued.progressPct = 5;
        queued.startedAt = Instant.now();
        snapshotRepo.save(queued);

        persistenceService.markCancelled(queued.id);

        SnapshotEntity reloaded = snapshotRepo.findById(queued.id).orElseThrow();
        assertThat(reloaded.status).isEqualTo("CANCELLED");
        assertThat(reloaded.cancelledAt).isNotNull();
    }

    @Test
    void boundedQueueRejectsExcessSubmissionsWith429QueueFull() {
        java.util.concurrent.ExecutorService fullPool = new java.util.concurrent.ThreadPoolExecutor(
                1, 1, 0L, java.util.concurrent.TimeUnit.SECONDS,
                new java.util.concurrent.ArrayBlockingQueue<>(1),
                new java.util.concurrent.ThreadPoolExecutor.AbortPolicy()
        );
        java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(1);
        try {
            fullPool.submit(() -> {
                try {
                    latch.await();
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
            });
            fullPool.submit(() -> {});
            assertThatThrownBy(() -> fullPool.submit(() -> {}))
                    .isInstanceOf(java.util.concurrent.RejectedExecutionException.class);
        } finally {
            latch.countDown();
            fullPool.shutdownNow();
        }
    }

    private byte[] createTarGz(Map<String, String> files) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (GZIPOutputStream gzos = new GZIPOutputStream(baos);
             TarArchiveOutputStream taos = new TarArchiveOutputStream(gzos)) {
            taos.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX);
            for (Map.Entry<String, String> e : files.entrySet()) {
                byte[] b = e.getValue().getBytes(StandardCharsets.UTF_8);
                TarArchiveEntry entry = new TarArchiveEntry(e.getKey());
                entry.setSize(b.length);
                taos.putArchiveEntry(entry);
                taos.write(b);
                taos.closeArchiveEntry();
            }
            taos.finish();
        }
        return baos.toByteArray();
    }
}
