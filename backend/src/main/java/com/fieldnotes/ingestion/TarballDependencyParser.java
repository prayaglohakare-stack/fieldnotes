package com.fieldnotes.ingestion;

import com.fieldnotes.analysis.DistrictPathClassifier;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;

/**
 * Safely streams a GitHub .tar.gz archive in memory to extract REAL inter-district
 * static import dependencies (Java/Kotlin, TypeScript/JavaScript relative imports,
 * Python relative & intra-repo absolute imports, Go local imports, Rust crate:: imports).
 *
 * Defends against zip-slip (".."), absolute paths, symlinks/hardlinks, oversized
 * individual files, archive-entry floods, and zip/tar-bomb decompressed byte explosions.
 */
public class TarballDependencyParser {

    private static final Pattern JAVA_PACKAGE = Pattern.compile("^\\s*package\\s+([A-Za-z0-9_.]+)\\s*;", Pattern.MULTILINE);
    private static final Pattern JAVA_IMPORT = Pattern.compile("^\\s*import\\s+(?:static\\s+)?([A-Za-z0-9_.*]+)\\s*;", Pattern.MULTILINE);
    private static final Pattern TS_IMPORT = Pattern.compile("(?:import\\s+(?:[\\s\\S]*?\\s+from\\s+)?|require\\s*\\(|export\\s+[^;]*?\\s+from\\s+)['\"](\\.[^'\"]+)['\"]");
    private static final Pattern PY_FROM_IMPORT = Pattern.compile("^\\s*from\\s+(\\.+[A-Za-z0-9_.]*)\\s+import\\s+", Pattern.MULTILINE);
    private static final Pattern PY_ABS_IMPORT = Pattern.compile("^\\s*(?:from\\s+([A-Za-z_][A-Za-z0-9_.]*)\\s+import|import\\s+([A-Za-z_][A-Za-z0-9_.]*))", Pattern.MULTILINE);
    private static final Pattern GO_MODULE = Pattern.compile("^\\s*module\\s+(\\S+)", Pattern.MULTILINE);
    private static final Pattern GO_IMPORT_SINGLE = Pattern.compile("^\\s*import\\s+(?:[A-Za-z0-9_.]*\\s+)?\"([^\"]+)\"", Pattern.MULTILINE);
    private static final Pattern GO_IMPORT_BLOCK = Pattern.compile("import\\s*\\(([\\s\\S]*?)\\)");
    private static final Pattern GO_QUOTED = Pattern.compile("\"([^\"]+)\"");
    private static final Pattern RUST_USE_CRATE = Pattern.compile("^\\s*(?:pub\\s+)?use\\s+crate::([A-Za-z0-9_]+)", Pattern.MULTILINE);

    private static final Set<String> SUPPORTED_EXT = Set.of("java", "kt", "ts", "tsx", "js", "jsx", "mjs", "cjs", "py", "go", "rs");
    private static final Set<String> UNSUPPORTED_CODE_EXT = Set.of("rb", "php", "cs", "c", "h", "cpp", "hpp", "swift", "scala", "ex", "exs", "clj", "dart", "zig", "lua", "r", "sh");
    private static final int MAX_EVIDENCE_PER_EDGE = 6;
    private static final long DEFAULT_MAX_DECOMPRESSED = 100L * 1024L * 1024L;
    private static final int DEFAULT_MAX_ENTRIES = 15_000;

    private final int maxParsedFiles;
    private final int maxFileBytes;
    private final long maxDecompressedBytes;
    private final int maxArchiveEntries;

    public TarballDependencyParser(int maxParsedFiles, int maxFileBytes) {
        this(maxParsedFiles, maxFileBytes, DEFAULT_MAX_DECOMPRESSED, DEFAULT_MAX_ENTRIES);
    }

    public TarballDependencyParser(int maxParsedFiles, int maxFileBytes, long maxDecompressedBytes, int maxArchiveEntries) {
        this.maxParsedFiles = Math.max(1, maxParsedFiles);
        this.maxFileBytes = Math.max(1024, maxFileBytes);
        this.maxDecompressedBytes = Math.max(1024L, maxDecompressedBytes);
        this.maxArchiveEntries = Math.max(1, maxArchiveEntries);
    }

    private record SourceFileSnippet(String relativePath, String districtKey, String ext, String content) {
    }

    private record EdgeKey(String source, String target) {
    }

    public TarballParseResult parse(byte[] tarGzBytes) throws IOException {
        List<SourceFileSnippet> snippets = new ArrayList<>();
        int entriesScanned = 0;
        long totalDecompressedBytes = 0L;
        int skippedUnsafe = 0;
        int skippedOversized = 0;
        int unsupportedCodeFiles = 0;
        boolean truncatedFileCap = false;
        boolean truncatedDecompressed = false;
        boolean truncatedEntries = false;

        Map<String, String> javaPackageToDistrict = new HashMap<>();
        Map<String, String> normalizedPathToDistrict = new HashMap<>();
        Map<String, String> pythonTopLevelToDistrict = new HashMap<>();
        Map<String, String> rustModuleToDistrict = new HashMap<>();
        Map<String, Integer> languageCoverage = new TreeMap<>();
        Set<String> javaInternalRoots = new HashSet<>();
        String goModulePath = null;

        try (GZIPInputStream gzis = new GZIPInputStream(new ByteArrayInputStream(tarGzBytes));
             TarArchiveInputStream tais = new TarArchiveInputStream(gzis)) {

            TarArchiveEntry entry;
            while ((entry = tais.getNextEntry()) != null) {
                entriesScanned++;
                if (entriesScanned > maxArchiveEntries) {
                    truncatedEntries = true;
                    break;
                }
                if (entry.isSymbolicLink() || entry.isLink()) {
                    skippedUnsafe++;
                    continue;
                }
                if (entry.isDirectory()) {
                    continue;
                }
                String relPath = sanitizeEntryPath(entry.getName());
                if (relPath == null) {
                    skippedUnsafe++;
                    continue;
                }

                // Capture go.mod for local Go package resolution
                if (relPath.equals("go.mod") && entry.getSize() <= maxFileBytes) {
                    long remainingBudget = maxDecompressedBytes - totalDecompressedBytes;
                    if (remainingBudget <= 0) {
                        truncatedDecompressed = true;
                        break;
                    }
                    ReadResult rr = readBoundedUtf8(tais, (int) Math.min(maxFileBytes, remainingBudget));
                    totalDecompressedBytes += rr.bytesRead();
                    if (rr.content() != null) {
                        Matcher gm = GO_MODULE.matcher(rr.content());
                        if (gm.find()) {
                            goModulePath = gm.group(1).trim();
                        }
                    }
                    continue;
                }

                String ext = extensionOf(relPath);
                if (!SUPPORTED_EXT.contains(ext)) {
                    if (UNSUPPORTED_CODE_EXT.contains(ext)) {
                        unsupportedCodeFiles++;
                    }
                    continue;
                }
                if (snippets.size() >= maxParsedFiles) {
                    truncatedFileCap = true;
                    break;
                }
                if (entry.getSize() > maxFileBytes) {
                    skippedOversized++;
                    continue;
                }

                long remainingBudget = maxDecompressedBytes - totalDecompressedBytes;
                if (remainingBudget <= 0) {
                    truncatedDecompressed = true;
                    break;
                }
                int fileReadCap = (int) Math.min(maxFileBytes, remainingBudget);
                ReadResult rr = readBoundedUtf8(tais, fileReadCap);
                totalDecompressedBytes += rr.bytesRead();
                if (rr.hitDecompressedCap(remainingBudget, maxFileBytes)) {
                    truncatedDecompressed = true;
                    break;
                }
                if (rr.content() == null) {
                    skippedOversized++;
                    continue;
                }

                String content = rr.content();
                String district = DistrictPathClassifier.classify(relPath).key();
                snippets.add(new SourceFileSnippet(relPath, district, ext, content));
                languageCoverage.merge(ext, 1, Integer::sum);

                normalizedPathToDistrict.put(relPath, district);
                normalizedPathToDistrict.put(stripExtension(relPath), district);

                if ("java".equals(ext) || "kt".equals(ext)) {
                    Matcher pkgMatcher = JAVA_PACKAGE.matcher(content);
                    if (pkgMatcher.find()) {
                        String pkg = pkgMatcher.group(1);
                        javaPackageToDistrict.putIfAbsent(pkg, district);
                        String[] segs = pkg.split("\\.");
                        if (segs.length >= 2) {
                            javaInternalRoots.add(segs[0] + "." + segs[1]);
                        }
                    }
                } else if ("py".equals(ext)) {
                    String[] segs = relPath.split("/");
                    if (segs.length >= 3 && "src".equals(segs[0])) {
                        // Modern Python src-layout: src/<package>/...
                        pythonTopLevelToDistrict.putIfAbsent(segs[1], district);
                    } else if (!segs[0].endsWith(".py")) {
                        pythonTopLevelToDistrict.putIfAbsent(segs[0], district);
                    }
                } else if ("rs".equals(ext)) {
                    String stripped = stripExtension(relPath);
                    if (stripped.startsWith("src/")) {
                        String mod = stripped.substring(4).split("/")[0];
                        rustModuleToDistrict.putIfAbsent(mod, district);
                    }
                }
            }
        }

        Map<EdgeKey, Set<String>> edgeEvidence = new LinkedHashMap<>();
        int[] unresolvedCounter = new int[]{0};

        for (SourceFileSnippet file : snippets) {
            switch (file.ext()) {
                case "java", "kt" -> extractJavaEdges(file, javaPackageToDistrict, javaInternalRoots, edgeEvidence, unresolvedCounter);
                case "ts", "tsx", "js", "jsx", "mjs", "cjs" -> extractTsEdges(file, normalizedPathToDistrict, edgeEvidence, unresolvedCounter);
                case "py" -> extractPythonEdges(file, normalizedPathToDistrict, pythonTopLevelToDistrict, edgeEvidence, unresolvedCounter);
                case "go" -> extractGoEdges(file, goModulePath, normalizedPathToDistrict, edgeEvidence, unresolvedCounter);
                case "rs" -> extractRustEdges(file, rustModuleToDistrict, edgeEvidence, unresolvedCounter);
                default -> {
                }
            }
        }

        List<TarballParseResult.ExtractedEdge> edges = new ArrayList<>();
        for (Map.Entry<EdgeKey, Set<String>> e : edgeEvidence.entrySet()) {
            List<String> evidence = e.getValue().stream().limit(MAX_EVIDENCE_PER_EDGE).toList();
            edges.add(new TarballParseResult.ExtractedEdge(
                    e.getKey().source(),
                    e.getKey().target(),
                    e.getValue().size(),
                    evidence
            ));
        }

        return new TarballParseResult(
                snippets.size(),
                entriesScanned,
                totalDecompressedBytes,
                skippedUnsafe,
                skippedOversized,
                unsupportedCodeFiles,
                unresolvedCounter[0],
                truncatedFileCap,
                truncatedDecompressed,
                truncatedEntries,
                languageCoverage,
                edges
        );
    }

    private void extractJavaEdges(
            SourceFileSnippet file,
            Map<String, String> packageToDistrict,
            Set<String> internalRoots,
            Map<EdgeKey, Set<String>> edgeEvidence,
            int[] unresolvedCounter
    ) {
        Matcher m = JAVA_IMPORT.matcher(file.content());
        while (m.find()) {
            String imp = m.group(1);
            String pkg = imp.endsWith(".*") ? imp.substring(0, imp.length() - 2) : trimLastSegment(imp);
            String target = resolveJavaPackage(pkg, packageToDistrict);
            if (target != null) {
                if (!target.equals(file.districtKey())) {
                    addEvidence(edgeEvidence, file.districtKey(), target, file.relativePath() + " -> " + imp);
                }
            } else if (isLikelyInternalJava(pkg, internalRoots)) {
                unresolvedCounter[0]++;
            }
        }
    }

    private boolean isLikelyInternalJava(String pkg, Set<String> internalRoots) {
        for (String root : internalRoots) {
            if (pkg.equals(root) || pkg.startsWith(root + ".")) {
                return true;
            }
        }
        return false;
    }

    private String resolveJavaPackage(String pkg, Map<String, String> packageToDistrict) {
        String current = pkg;
        while (!current.isEmpty()) {
            String match = packageToDistrict.get(current);
            if (match != null) {
                return match;
            }
            String parent = trimLastSegment(current);
            if (parent.equals(current)) {
                break;
            }
            current = parent;
        }
        return null;
    }

    private void extractTsEdges(
            SourceFileSnippet file,
            Map<String, String> pathToDistrict,
            Map<EdgeKey, Set<String>> edgeEvidence,
            int[] unresolvedCounter
    ) {
        Path baseDir = Path.of(file.relativePath()).getParent();
        if (baseDir == null) {
            baseDir = Path.of("");
        }
        Matcher m = TS_IMPORT.matcher(file.content());
        while (m.find()) {
            String spec = m.group(1);
            String resolved = normalizeRelative(baseDir, spec);
            if (resolved == null) {
                unresolvedCounter[0]++;
                continue;
            }
            String target = pathToDistrict.get(resolved);
            if (target == null) {
                target = pathToDistrict.get(resolved + "/index");
            }
            if (target == null) {
                unresolvedCounter[0]++;
                continue;
            }
            if (!target.equals(file.districtKey())) {
                addEvidence(edgeEvidence, file.districtKey(), target, file.relativePath() + " -> " + spec);
            }
        }
    }

    private void extractPythonEdges(
            SourceFileSnippet file,
            Map<String, String> pathToDistrict,
            Map<String, String> topLevelToDistrict,
            Map<EdgeKey, Set<String>> edgeEvidence,
            int[] unresolvedCounter
    ) {
        Path baseDir = Path.of(file.relativePath()).getParent();
        if (baseDir == null) {
            baseDir = Path.of("");
        }
        Matcher m = PY_FROM_IMPORT.matcher(file.content());
        while (m.find()) {
            String spec = m.group(1);
            int dots = 0;
            while (dots < spec.length() && spec.charAt(dots) == '.') {
                dots++;
            }
            String rest = spec.substring(dots).replace('.', '/');
            Path cursor = baseDir;
            for (int i = 1; i < dots && cursor != null; i++) {
                cursor = cursor.getParent();
            }
            if (cursor == null && dots > 1) {
                unresolvedCounter[0]++;
                continue;
            }
            String candidate = (cursor == null ? "" : cursor.toString().replace('\\', '/') + "/") + rest;
            candidate = candidate.replaceAll("^/+", "").replaceAll("/+$", "");
            if (candidate.isEmpty()) {
                continue;
            }
            String target = pathToDistrict.get(candidate);
            if (target == null) {
                target = pathToDistrict.get(candidate + "/__init__");
            }
            if (target == null) {
                unresolvedCounter[0]++;
            } else if (!target.equals(file.districtKey())) {
                addEvidence(edgeEvidence, file.districtKey(), target, file.relativePath() + " -> " + spec);
            }
        }

        Matcher abs = PY_ABS_IMPORT.matcher(file.content());
        while (abs.find()) {
            String mod = abs.group(1) != null ? abs.group(1) : abs.group(2);
            if (mod == null || mod.isBlank()) continue;
            String top = mod.split("\\.")[0];
            if (!topLevelToDistrict.containsKey(top)) continue;
            String pathCandidate = mod.replace('.', '/');
            String target = pathToDistrict.get(pathCandidate);
            if (target == null) {
                target = pathToDistrict.get(pathCandidate + "/__init__");
            }
            if (target == null) {
                target = topLevelToDistrict.get(top);
            }
            if (target != null && !target.equals(file.districtKey())) {
                addEvidence(edgeEvidence, file.districtKey(), target, file.relativePath() + " -> " + mod);
            }
        }
    }

    private void extractGoEdges(
            SourceFileSnippet file,
            String goModulePath,
            Map<String, String> pathToDistrict,
            Map<EdgeKey, Set<String>> edgeEvidence,
            int[] unresolvedCounter
    ) {
        if (goModulePath == null || goModulePath.isBlank()) {
            return;
        }
        List<String> specs = new ArrayList<>();
        Matcher single = GO_IMPORT_SINGLE.matcher(file.content());
        while (single.find()) {
            specs.add(single.group(1));
        }
        Matcher block = GO_IMPORT_BLOCK.matcher(file.content());
        while (block.find()) {
            Matcher q = GO_QUOTED.matcher(block.group(1));
            while (q.find()) {
                specs.add(q.group(1));
            }
        }
        for (String spec : specs) {
            if (!spec.startsWith(goModulePath + "/")) {
                continue;
            }
            String relDir = spec.substring(goModulePath.length() + 1);
            String target = findDistrictForDir(relDir, pathToDistrict);
            if (target == null) {
                unresolvedCounter[0]++;
            } else if (!target.equals(file.districtKey())) {
                addEvidence(edgeEvidence, file.districtKey(), target, file.relativePath() + " -> " + spec);
            }
        }
    }

    private void extractRustEdges(
            SourceFileSnippet file,
            Map<String, String> rustModuleToDistrict,
            Map<EdgeKey, Set<String>> edgeEvidence,
            int[] unresolvedCounter
    ) {
        Matcher m = RUST_USE_CRATE.matcher(file.content());
        while (m.find()) {
            String mod = m.group(1);
            String target = rustModuleToDistrict.get(mod);
            if (target == null) {
                unresolvedCounter[0]++;
            } else if (!target.equals(file.districtKey())) {
                addEvidence(edgeEvidence, file.districtKey(), target, file.relativePath() + " -> crate::" + mod);
            }
        }
    }

    private String findDistrictForDir(String relDir, Map<String, String> pathToDistrict) {
        String prefix = relDir.endsWith("/") ? relDir : relDir + "/";
        for (Map.Entry<String, String> entry : pathToDistrict.entrySet()) {
            if (entry.getKey().startsWith(prefix)) {
                return entry.getValue();
            }
        }
        return null;
    }

    private void addEvidence(Map<EdgeKey, Set<String>> map, String source, String target, String detail) {
        map.computeIfAbsent(new EdgeKey(source, target), k -> new LinkedHashSet<>()).add(detail);
    }

    static String sanitizeEntryPath(String rawName) {
        if (rawName == null || rawName.isBlank() || rawName.indexOf('\0') >= 0) {
            return null;
        }
        String unified = rawName.replace('\\', '/');
        if (unified.startsWith("/") || unified.matches("^[A-Za-z]:.*")) {
            return null;
        }
        String[] segments = unified.split("/");
        if (segments.length < 2) {
            return null;
        }
        List<String> clean = new ArrayList<>();
        for (int i = 1; i < segments.length; i++) {
            String seg = segments[i];
            if (seg.isEmpty() || ".".equals(seg)) {
                continue;
            }
            if ("..".equals(seg)) {
                return null;
            }
            clean.add(seg);
        }
        return clean.isEmpty() ? null : String.join("/", clean);
    }

    private String normalizeRelative(Path baseDir, String spec) {
        try {
            Path resolved = baseDir.resolve(spec).normalize();
            String text = resolved.toString().replace('\\', '/');
            if (text.startsWith("..") || text.startsWith("/")) {
                return null;
            }
            return stripExtension(text);
        } catch (Exception ex) {
            return null;
        }
    }

    private record ReadResult(String content, long bytesRead, boolean hitLimit) {
        boolean hitDecompressedCap(long remainingBudget, int maxFileBytes) {
            return hitLimit && remainingBudget <= maxFileBytes;
        }
    }

    private ReadResult readBoundedUtf8(TarArchiveInputStream in, int maxBytes) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int total = 0;
        int n;
        while ((n = in.read(buf)) != -1) {
            total += n;
            if (total > maxBytes) {
                return new ReadResult(null, total, true);
            }
            out.write(buf, 0, n);
        }
        return new ReadResult(out.toString(StandardCharsets.UTF_8), total, false);
    }

    private String extensionOf(String path) {
        int slash = path.lastIndexOf('/');
        int dot = path.lastIndexOf('.');
        if (dot <= slash || dot == path.length() - 1) {
            return "";
        }
        return path.substring(dot + 1).toLowerCase();
    }

    private String stripExtension(String path) {
        int slash = path.lastIndexOf('/');
        int dot = path.lastIndexOf('.');
        if (dot > slash) {
            return path.substring(0, dot);
        }
        return path;
    }

    private String trimLastSegment(String dotted) {
        int idx = dotted.lastIndexOf('.');
        return idx > 0 ? dotted.substring(0, idx) : "";
    }
}
