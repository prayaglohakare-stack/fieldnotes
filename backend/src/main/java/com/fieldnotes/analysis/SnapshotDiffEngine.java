package com.fieldnotes.analysis;

import java.time.Instant;
import java.util.*;

/**
 * Pure structural comparison engine for the FIELDNOTES Time Machine.
 * Compares two immutable commit-SHA-pinned snapshots ONLY — never synthesizes
 * historical structure from current repository files.
 *
 * Rename detection pairs removed and added paths strictly when BOTH sides have
 * a UNIQUE matching Git blob SHA (1-to-1). Duplicate identical blobs (e.g. empty
 * __init__.py or copied licenses) are classified honestly as REMOVED + ADDED
 * with an explicit ambiguity warning rather than guessed as renames.
 */
public class SnapshotDiffEngine {

    public record SnapshotFile(String path, String districtKey, long sizeBytes, String blobSha) {
    }

    public record SnapshotDistrict(String districtKey, String kind, int fileCount, long totalBytes, String primaryLanguage, String boundaryRole) {
    }

    public record SnapshotEdge(String source, String target, int weight) {
    }

    public record SnapshotInput(
            String commitSha,
            boolean tarballParsed,
            boolean treeTruncated,
            Instant committedAt,
            double topAuthorShare,
            int busFactor50,
            List<SnapshotDistrict> districts,
            List<SnapshotEdge> edges,
            List<SnapshotFile> files
    ) {
        public SnapshotInput(
                String commitSha,
                boolean tarballParsed,
                double topAuthorShare,
                int busFactor50,
                List<SnapshotDistrict> districts,
                List<SnapshotEdge> edges,
                List<SnapshotFile> files
        ) {
            this(commitSha, tarballParsed, false, null, topAuthorShare, busFactor50, districts, edges, files);
        }

        public SnapshotInput(
                String commitSha,
                boolean tarballParsed,
                double topAuthorShare,
                int busFactor50,
                List<SnapshotDistrict> districts,
                List<SnapshotEdge> edges
        ) {
            this(commitSha, tarballParsed, false, null, topAuthorShare, busFactor50, districts, edges, List.of());
        }
    }

    public record FileChange(String path, String previousPath, String districtKey, String status, long bytesDelta, String blobSha) {
    }

    public record DistrictChange(
            String districtKey,
            String status,
            int fileDelta,
            long bytesDelta,
            String previousRole,
            String currentRole,
            String previousLanguage,
            String currentLanguage
    ) {
    }

    public record EdgeChange(String source, String target, String status, int weightDelta) {
    }

    public record LanguageDelta(String language, int fileDelta, long bytesDelta) {
    }

    public record DiffSummary(
            int modulesAdded,
            int modulesRemoved,
            int modulesModified,
            int filesAdded,
            int filesRemoved,
            int filesRenamed,
            int filesModified,
            int ambiguousDuplicateShaFiles,
            int edgesAdded,
            int edgesRemoved,
            int edgesModified
    ) {
    }

    public record DiffResult(
            String baseCommitSha,
            String targetCommitSha,
            boolean identicalRevision,
            boolean reversedChronology,
            boolean treeTruncated,
            boolean importDiffValid,
            boolean fileDiffValid,
            String renameDetectionBasis,
            List<String> warnings,
            DiffSummary summary,
            List<DistrictChange> districtChanges,
            List<EdgeChange> edgeChanges,
            List<FileChange> fileChanges,
            List<LanguageDelta> languageDeltas,
            double topAuthorShareDelta,
            int busFactor50Delta
    ) {
    }

    public DiffResult diff(SnapshotInput base, SnapshotInput target) {
        if (base.commitSha() == null || base.commitSha().isBlank()
                || target.commitSha() == null || target.commitSha().isBlank()) {
            throw new IllegalArgumentException("Both snapshots must be pinned to a commit SHA for historical comparison.");
        }

        List<String> warnings = new ArrayList<>();
        boolean identical = base.commitSha().equalsIgnoreCase(target.commitSha());
        boolean reversed = base.committedAt() != null && target.committedAt() != null
                && base.committedAt().isAfter(target.committedAt());
        boolean anyTreeTruncated = base.treeTruncated() || target.treeTruncated();

        if (identical) {
            warnings.add("Base and target revisions resolve to the identical commit SHA; zero structural differences exist.");
        }
        if (reversed) {
            warnings.add("Comparison runs backward in commit chronology (base commit is newer than target commit).");
        }
        if (anyTreeTruncated) {
            warnings.add("One or both Git trees were truncated by GitHub; added/removed file and module counts represent a lower bound.");
        }

        // 1. District / module changes (never fabricate missing historical role classifications)
        Map<String, SnapshotDistrict> baseD = new LinkedHashMap<>();
        base.districts().forEach(d -> baseD.put(d.districtKey(), d));
        Map<String, SnapshotDistrict> targetD = new LinkedHashMap<>();
        target.districts().forEach(d -> targetD.put(d.districtKey(), d));

        Set<String> allDistrictKeys = new TreeSet<>();
        allDistrictKeys.addAll(baseD.keySet());
        allDistrictKeys.addAll(targetD.keySet());

        List<DistrictChange> districtChanges = new ArrayList<>();
        int modAdded = 0, modRemoved = 0, modModified = 0;
        boolean missingHistoricalRole = false;

        if (!identical) {
            for (String key : allDistrictKeys) {
                SnapshotDistrict b = baseD.get(key);
                SnapshotDistrict t = targetD.get(key);
                if (b == null) {
                    modAdded++;
                    districtChanges.add(new DistrictChange(key, "ADDED", t.fileCount(), t.totalBytes(), null, cleanRole(t.boundaryRole()), null, t.primaryLanguage()));
                } else if (t == null) {
                    modRemoved++;
                    districtChanges.add(new DistrictChange(key, "REMOVED", -b.fileCount(), -b.totalBytes(), cleanRole(b.boundaryRole()), null, b.primaryLanguage(), null));
                } else {
                    String prevRole = cleanRole(b.boundaryRole());
                    String currRole = cleanRole(t.boundaryRole());
                    boolean roleComparable = prevRole != null && currRole != null;
                    if (!roleComparable && (prevRole != null || currRole != null)) {
                        missingHistoricalRole = true;
                    }
                    boolean roleChanged = roleComparable && !prevRole.equals(currRole);
                    if (b.fileCount() != t.fileCount() || b.totalBytes() != t.totalBytes()
                            || !Objects.equals(b.primaryLanguage(), t.primaryLanguage())
                            || roleChanged) {
                        modModified++;
                        districtChanges.add(new DistrictChange(
                                key, "MODIFIED",
                                t.fileCount() - b.fileCount(),
                                t.totalBytes() - b.totalBytes(),
                                prevRole,
                                currRole,
                                b.primaryLanguage(),
                                t.primaryLanguage()
                        ));
                    }
                }
            }
        }
        if (missingHistoricalRole) {
            warnings.add("Historical boundary role classification was absent in one revision snapshot and was not inferred as a role change.");
        }

        // 2. Static dependency / import edge changes
        boolean importDiffValid = base.tarballParsed() && target.tarballParsed();
        List<EdgeChange> edgeChanges = new ArrayList<>();
        int eAdded = 0, eRemoved = 0, eModified = 0;
        if (!importDiffValid) {
            warnings.add("Import edge diff skipped because at least one revision snapshot does not have parsed tarball dependencies.");
        } else if (!identical) {
            Map<String, SnapshotEdge> baseE = new LinkedHashMap<>();
            base.edges().forEach(e -> baseE.put(e.source() + "->" + e.target(), e));
            Map<String, SnapshotEdge> targetE = new LinkedHashMap<>();
            target.edges().forEach(e -> targetE.put(e.source() + "->" + e.target(), e));

            Set<String> allEdges = new TreeSet<>();
            allEdges.addAll(baseE.keySet());
            allEdges.addAll(targetE.keySet());

            for (String ek : allEdges) {
                SnapshotEdge b = baseE.get(ek);
                SnapshotEdge t = targetE.get(ek);
                if (b == null) {
                    eAdded++;
                    edgeChanges.add(new EdgeChange(t.source(), t.target(), "ADDED", t.weight()));
                } else if (t == null) {
                    eRemoved++;
                    edgeChanges.add(new EdgeChange(b.source(), b.target(), "REMOVED", -b.weight()));
                } else if (b.weight() != t.weight()) {
                    eModified++;
                    edgeChanges.add(new EdgeChange(t.source(), t.target(), "MODIFIED", t.weight() - b.weight()));
                }
            }
        }

        // 3. File-level diff with strict UNIQUE 1-to-1 Git blob SHA rename detection
        boolean fileDiffValid = !base.files().isEmpty() || !target.files().isEmpty();
        List<FileChange> fileChanges = new ArrayList<>();
        Map<String, Integer> langFileDelta = new TreeMap<>();
        Map<String, Long> langBytesDelta = new TreeMap<>();
        int fAdded = 0, fRemoved = 0, fRenamed = 0, fModified = 0, ambiguousDupFiles = 0;

        if (!fileDiffValid) {
            warnings.add("File-level blob lists were unavailable for both snapshots; showing district-level diff only.");
        } else if (!identical) {
            Map<String, SnapshotFile> baseF = new LinkedHashMap<>();
            base.files().forEach(f -> baseF.put(f.path(), f));
            Map<String, SnapshotFile> targetF = new LinkedHashMap<>();
            target.files().forEach(f -> targetF.put(f.path(), f));

            for (SnapshotFile f : base.files()) {
                String lang = DistrictGrouper.detectLanguage(f.path());
                langFileDelta.merge(lang, -1, Integer::sum);
                langBytesDelta.merge(lang, -f.sizeBytes(), Long::sum);
            }
            for (SnapshotFile f : target.files()) {
                String lang = DistrictGrouper.detectLanguage(f.path());
                langFileDelta.merge(lang, 1, Integer::sum);
                langBytesDelta.merge(lang, f.sizeBytes(), Long::sum);
            }

            List<SnapshotFile> rawRemoved = new ArrayList<>();
            List<SnapshotFile> rawAdded = new ArrayList<>();
            for (SnapshotFile bf : base.files()) {
                SnapshotFile tf = targetF.get(bf.path());
                if (tf == null) {
                    rawRemoved.add(bf);
                } else if (!Objects.equals(bf.blobSha(), tf.blobSha()) || bf.sizeBytes() != tf.sizeBytes()) {
                    fModified++;
                    fileChanges.add(new FileChange(tf.path(), null, tf.districtKey(), "MODIFIED", tf.sizeBytes() - bf.sizeBytes(), tf.blobSha()));
                }
            }
            for (SnapshotFile tf : target.files()) {
                if (!baseF.containsKey(tf.path())) {
                    rawAdded.add(tf);
                }
            }

            Map<String, List<SnapshotFile>> removedBySha = new HashMap<>();
            for (SnapshotFile rf : rawRemoved) {
                if (rf.blobSha() != null && !rf.blobSha().isBlank()) {
                    removedBySha.computeIfAbsent(rf.blobSha(), k -> new ArrayList<>()).add(rf);
                }
            }
            Map<String, List<SnapshotFile>> addedBySha = new HashMap<>();
            for (SnapshotFile af : rawAdded) {
                if (af.blobSha() != null && !af.blobSha().isBlank()) {
                    addedBySha.computeIfAbsent(af.blobSha(), k -> new ArrayList<>()).add(af);
                }
            }

            // Pair ONLY unambiguous 1-to-1 duplicate-free blob SHA matches
            Set<String> matchedRemovedPaths = new HashSet<>();
            Set<String> matchedAddedPaths = new HashSet<>();
            Set<String> ambiguousShas = new HashSet<>();

            for (Map.Entry<String, List<SnapshotFile>> entry : addedBySha.entrySet()) {
                String sha = entry.getKey();
                List<SnapshotFile> addedList = entry.getValue();
                List<SnapshotFile> removedList = removedBySha.get(sha);
                if (removedList == null || removedList.isEmpty()) {
                    continue;
                }
                if (addedList.size() == 1 && removedList.size() == 1) {
                    SnapshotFile af = addedList.getFirst();
                    SnapshotFile rf = removedList.getFirst();
                    matchedAddedPaths.add(af.path());
                    matchedRemovedPaths.add(rf.path());
                    fRenamed++;
                    fileChanges.add(new FileChange(af.path(), rf.path(), af.districtKey(), "RENAMED", af.sizeBytes() - rf.sizeBytes(), sha));
                } else {
                    ambiguousShas.add(sha);
                    ambiguousDupFiles += addedList.size() + removedList.size();
                }
            }

            for (SnapshotFile af : rawAdded) {
                if (!matchedAddedPaths.contains(af.path())) {
                    fAdded++;
                    fileChanges.add(new FileChange(af.path(), null, af.districtKey(), "ADDED", af.sizeBytes(), af.blobSha()));
                }
            }
            for (SnapshotFile rf : rawRemoved) {
                if (!matchedRemovedPaths.contains(rf.path())) {
                    fRemoved++;
                    fileChanges.add(new FileChange(rf.path(), null, rf.districtKey(), "REMOVED", -rf.sizeBytes(), rf.blobSha()));
                }
            }
            if (!ambiguousShas.isEmpty()) {
                warnings.add(ambiguousShas.size() + " duplicate blob SHA(s) matched multiple added/removed paths ("
                        + ambiguousDupFiles + " files); kept as REMOVED + ADDED rather than guessing renames.");
            }
            fileChanges.sort(Comparator.comparing(FileChange::status).thenComparing(FileChange::path));
        }

        List<LanguageDelta> languageDeltas = new ArrayList<>();
        for (String lang : langFileDelta.keySet()) {
            int fd = langFileDelta.getOrDefault(lang, 0);
            long bd = langBytesDelta.getOrDefault(lang, 0L);
            if (fd != 0 || bd != 0L) {
                languageDeltas.add(new LanguageDelta(lang, fd, bd));
            }
        }
        languageDeltas.sort(Comparator.comparingLong((LanguageDelta l) -> Math.abs(l.bytesDelta())).reversed());

        double shareDelta = Math.round((target.topAuthorShare() - base.topAuthorShare()) * 1000.0) / 1000.0;
        return new DiffResult(
                base.commitSha(),
                target.commitSha(),
                identical,
                reversed,
                anyTreeTruncated,
                importDiffValid,
                fileDiffValid,
                fileDiffValid ? "UNIQUE_GIT_BLOB_SHA" : "UNAVAILABLE",
                warnings,
                new DiffSummary(modAdded, modRemoved, modModified, fAdded, fRemoved, fRenamed, fModified, ambiguousDupFiles, eAdded, eRemoved, eModified),
                districtChanges,
                edgeChanges,
                fileChanges.stream().limit(250).toList(),
                languageDeltas,
                shareDelta,
                target.busFactor50() - base.busFactor50()
        );
    }

    private String cleanRole(String role) {
        if (role == null || role.isBlank() || "UNKNOWN".equalsIgnoreCase(role)) {
            return null;
        }
        return role;
    }
}
