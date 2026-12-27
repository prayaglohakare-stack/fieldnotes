package com.fieldnotes.v21;

import static org.assertj.core.api.Assertions.assertThat;

import com.fieldnotes.analysis.*;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;

class V2_1HardeningAndBenchmarksTest {

    @Test
    void duplicateBlobShasAreFlaggedAsAmbiguousRatherThanGuessedAsRenames() {
        SnapshotDiffEngine engine = new SnapshotDiffEngine();
        SnapshotDiffEngine.SnapshotInput base = new SnapshotDiffEngine.SnapshotInput(
                "sha-base", true, false, Instant.parse("2026-01-01T00:00:00Z"), 0.5, 1,
                List.of(new SnapshotDiffEngine.SnapshotDistrict("pkg/a", "SOURCE", 2, 0, "Python", "LEAF")),
                List.of(),
                List.of(
                        new SnapshotDiffEngine.SnapshotFile("pkg/a/__init__.py", "pkg/a", 0, "empty-blob-sha"),
                        new SnapshotDiffEngine.SnapshotFile("pkg/b/__init__.py", "pkg/b", 0, "empty-blob-sha"),
                        new SnapshotDiffEngine.SnapshotFile("pkg/a/unique.py", "pkg/a", 42, "unique-sha-1")
                )
        );
        SnapshotDiffEngine.SnapshotInput target = new SnapshotDiffEngine.SnapshotInput(
                "sha-target", true, false, Instant.parse("2026-02-01T00:00:00Z"), 0.5, 1,
                List.of(new SnapshotDiffEngine.SnapshotDistrict("pkg/c", "SOURCE", 2, 42, "Python", "LEAF")),
                List.of(),
                List.of(
                        new SnapshotDiffEngine.SnapshotFile("pkg/c/__init__.py", "pkg/c", 0, "empty-blob-sha"),
                        new SnapshotDiffEngine.SnapshotFile("pkg/c/renamed.py", "pkg/c", 42, "unique-sha-1")
                )
        );

        SnapshotDiffEngine.DiffResult res = engine.diff(base, target);

        assertThat(res.renameDetectionBasis()).isEqualTo("UNIQUE_GIT_BLOB_SHA");
        assertThat(res.summary().filesRenamed()).isEqualTo(1);
        assertThat(res.summary().ambiguousDuplicateShaFiles()).isEqualTo(3);
        assertThat(res.warnings()).anyMatch(w -> w.contains("duplicate blob SHA"));
        assertThat(res.fileChanges()).anySatisfy(fc -> {
            assertThat(fc.status()).isEqualTo("RENAMED");
            assertThat(fc.path()).isEqualTo("pkg/c/renamed.py");
        });
    }

    @Test
    void handlesIdenticalReversedTruncatedAndMissingHistoricalRolesHonestly() {
        SnapshotDiffEngine engine = new SnapshotDiffEngine();
        SnapshotDiffEngine.SnapshotInput newer = new SnapshotDiffEngine.SnapshotInput(
                "sha-new", true, true, Instant.parse("2026-06-01T00:00:00Z"), 0.5, 1,
                List.of(new SnapshotDiffEngine.SnapshotDistrict("src/core", "SOURCE", 5, 500, "Java", "HUB")),
                List.of(),
                List.of(new SnapshotDiffEngine.SnapshotFile("src/core/A.java", "src/core", 500, "a1"))
        );
        SnapshotDiffEngine.SnapshotInput olderNoRole = new SnapshotDiffEngine.SnapshotInput(
                "sha-old", false, false, Instant.parse("2025-06-01T00:00:00Z"), 0.5, 1,
                List.of(new SnapshotDiffEngine.SnapshotDistrict("src/core", "SOURCE", 5, 500, "Java", "UNKNOWN")),
                List.of(),
                List.of(new SnapshotDiffEngine.SnapshotFile("src/core/A.java", "src/core", 500, "a1"))
        );

        // Identical revision
        SnapshotDiffEngine.DiffResult same = engine.diff(newer, newer);
        assertThat(same.identicalRevision()).isTrue();
        assertThat(same.districtChanges()).isEmpty();
        assertThat(same.fileChanges()).isEmpty();

        // Reversed + truncated + missing role + missing tarball
        SnapshotDiffEngine.DiffResult rev = engine.diff(newer, olderNoRole);
        assertThat(rev.reversedChronology()).isTrue();
        assertThat(rev.treeTruncated()).isTrue();
        assertThat(rev.importDiffValid()).isFalse();
        assertThat(rev.warnings()).anyMatch(w -> w.contains("backward in commit chronology"));
        assertThat(rev.warnings()).anyMatch(w -> w.contains("truncated"));
        assertThat(rev.warnings()).anyMatch(w -> w.contains("boundary role classification was absent"));
        assertThat(rev.districtChanges()).isEmpty(); // No false role change emitted!
    }

    @Test
    void benchmarksLargeMonorepoGraphGenerationAndSnapshotDiff() {
        List<DistrictGrouper.TreeBlob> blobs = new ArrayList<>();
        List<SnapshotDiffEngine.SnapshotFile> baseFiles = new ArrayList<>();
        List<SnapshotDiffEngine.SnapshotFile> targetFiles = new ArrayList<>();
        for (int m = 0; m < 80; m++) {
            for (int f = 0; f < 50; f++) {
                String path = "packages/mod-" + m + "/src/file_" + f + ".ts";
                blobs.add(new DistrictGrouper.TreeBlob(path, 1200 + f * 30L));
                baseFiles.add(new SnapshotDiffEngine.SnapshotFile(path, "packages/mod-" + m, 1200 + f * 30L, "b-" + m + "-" + f));
                if (f < 48) {
                    targetFiles.add(new SnapshotDiffEngine.SnapshotFile(path, "packages/mod-" + m, 1250 + f * 30L, "t-" + m + "-" + f));
                }
            }
        }

        long t0 = System.nanoTime();
        List<DistrictGrouper.GroupedDistrict> grouped = new DistrictGrouper().group(blobs);
        List<CartographicLayoutEngine.EdgeWeight> edges = new ArrayList<>();
        for (int i = 0; i < grouped.size() - 1; i++) {
            edges.add(new CartographicLayoutEngine.EdgeWeight(grouped.get(i).key(), grouped.get(i + 1).key(), (i % 7) + 1));
        }
        List<CartographicLayoutEngine.PositionedDistrict> positioned = new CartographicLayoutEngine().layout(grouped, edges, Map.of());
        ArchitecturalIntelligenceEngine.IntelligenceReport intel = new ArchitecturalIntelligenceEngine().analyze(grouped, edges, List.of());

        SnapshotDiffEngine.SnapshotInput s1 = new SnapshotDiffEngine.SnapshotInput(
                "monorepo-sha-1", true, false, null, 0.4, 3,
                grouped.stream().map(d -> new SnapshotDiffEngine.SnapshotDistrict(d.key(), d.kind().name(), d.fileCount(), d.totalBytes(), d.primaryLanguage(), "LEAF")).toList(),
                edges.stream().map(e -> new SnapshotDiffEngine.SnapshotEdge(e.source(), e.target(), e.weight())).toList(),
                baseFiles
        );
        SnapshotDiffEngine.SnapshotInput s2 = new SnapshotDiffEngine.SnapshotInput(
                "monorepo-sha-2", true, false, null, 0.4, 3,
                s1.districts(), s1.edges(), targetFiles
        );
        SnapshotDiffEngine.DiffResult diff = new SnapshotDiffEngine().diff(s1, s2);
        long elapsedMs = (System.nanoTime() - t0) / 1_000_000L;

        System.out.printf("BENCHMARK [4,000 files, %d districts, %d edges]: total=%dms%n",
                grouped.size(), edges.size(), elapsedMs);

        assertThat(grouped).hasSize(80);
        assertThat(positioned).hasSize(80);
        assertThat(intel.byDistrict()).hasSize(80);
        assertThat(diff.summary().filesRemoved()).isEqualTo(160);
        assertThat(elapsedMs).isLessThan(10_000L);
    }
}
