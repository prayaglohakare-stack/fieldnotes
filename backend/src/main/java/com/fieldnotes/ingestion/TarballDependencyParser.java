package com.fieldnotes.ingestion;

import com.fasterxml.jackson.core.json.JsonReadFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fieldnotes.analysis.DistrictPathClassifier;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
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
 * static import dependencies (Java/Kotlin, TypeScript/JavaScript relative & tsconfig/jsconfig
 * path-alias imports, Python relative & intra-repo absolute imports, Go local imports,
 * Rust crate:: imports).
 *
 * Defends against zip-slip (".."), absolute paths, symlinks/hardlinks, oversized
 * individual files, archive-entry floods, and zip/tar-bomb decompressed byte explosions.
 */
public class TarballDependencyParser {

    private static final ObjectMapper TSCONFIG_MAPPER = JsonMapper.builder()
            .enable(JsonReadFeature.ALLOW_JAVA_COMMENTS)
            .enable(JsonReadFeature.ALLOW_TRAILING_COMMA)
            .build();
    private static final Pattern JAVA_PACKAGE = Pattern.compile("^\\s*package\\s+([A-Za-z0-9_.]+)\\s*;", Pattern.MULTILINE);
    private static final Pattern JAVA_IMPORT = Pattern.compile("^\\s*import\\s+(?:static\\s+)?([A-Za-z0-9_.*]+)\\s*;", Pattern.MULTILINE);
    private static final Pattern PY_FROM_IMPORT = Pattern.compile("^\\s*from\\s+(\\.+[A-Za-z0-9_.]*)\\s+import\\s+", Pattern.MULTILINE);
    private static final Pattern PY_ABS_IMPORT = Pattern.compile("^\\s*(?:from\\s+([A-Za-z_][A-Za-z0-9_.]*)\\s+import|import\\s+([A-Za-z_][A-Za-z0-9_.]*))", Pattern.MULTILINE);
    private static final Pattern GO_MODULE = Pattern.compile("^\\s*module\\s+(\\S+)", Pattern.MULTILINE);
    private static final Pattern GO_IMPORT_SINGLE = Pattern.compile("^\\s*import\\s+(?:[A-Za-z0-9_.]*\\s+)?\"([^\"]+)\"", Pattern.MULTILINE);
    private static final Pattern GO_IMPORT_BLOCK = Pattern.compile("import\\s*\\(([\\s\\S]*?)\\)");
    private static final Pattern GO_QUOTED = Pattern.compile("\"([^\"]+)\"");
    private static final Pattern RUST_USE_CRATE = Pattern.compile("^\\s*(?:pub\\s+)?use\\s+crate::([A-Za-z0-9_]+)", Pattern.MULTILINE);

    private static final Set<String> SUPPORTED_EXT = Set.of("java", "kt", "ts", "tsx", "js", "jsx", "mjs", "cjs", "py", "go", "rs");
    private static final Set<String> UNSUPPORTED_CODE_EXT = Set.of("rb", "php", "cs", "c", "h", "cpp", "hpp", "swift", "scala", "ex", "exs", "clj", "dart", "zig", "lua", "r", "sh");
    private static final Set<String> STATIC_ASSET_EXT = Set.of(
            "css", "scss", "sass", "less", "svg", "png", "jpg", "jpeg",
            "webp", "gif", "ico", "woff", "woff2", "ttf", "eot", "avif"
    );
    private static final int MAX_EVIDENCE_PER_EDGE = 6;
    private static final int MAX_TS_CONFIG_FILES = 64;
    private static final int MAX_TS_EXTENDS_DEPTH = 8;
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

    private record PathAliasRule(String pattern, boolean hasWildcard, String prefix, String suffix, List<String> targets, String originDir) {
        boolean matches(String spec) {
            if (!hasWildcard) {
                return spec.equals(pattern);
            }
            return spec.length() >= prefix.length() + suffix.length()
                    && spec.startsWith(prefix)
                    && spec.endsWith(suffix);
        }

        String capturedWildcard(String spec) {
            if (!hasWildcard) {
                return "";
            }
            return spec.substring(prefix.length(), spec.length() - suffix.length());
        }
    }

    private record ResolvedTsConfig(
            String configPath,
            String configDir,
            String baseUrlDir,
            List<PathAliasRule> orderedRules,
            boolean valid,
            boolean cyclicOrBroken
    ) {
    }

    public record TsAliasStats(
            int configsDiscovered,
            int configsLoaded,
            int configFilesParsed,
            int aliasImportsDiscovered,
            int aliasImportsResolved,
            int aliasImportsUnresolved,
            int baseUrlImportsResolved,
            int relativeImportsResolved,
            int relativeImportsUnresolved,
            int assetImportsIgnored,
            int externalImportsIgnored,
            List<String> configLimitations
    ) {
    }

    public record DetailedParseResult(
            TarballParseResult result,
            TsAliasStats tsAliasStats
    ) {
    }

    private static final class MutableTsStats {
        int configFilesParsed;
        int aliasImportsDiscovered;
        int aliasImportsResolved;
        int aliasImportsUnresolved;
        int baseUrlImportsResolved;
        int relativeImportsResolved;
        int relativeImportsUnresolved;
        int assetImportsIgnored;
        int externalImportsIgnored;
    }

    public TarballParseResult parse(byte[] tarGzBytes) throws IOException {
        return parseDetailed(tarGzBytes).result();
    }

    public DetailedParseResult parseDetailed(byte[] tarGzBytes) throws IOException {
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
        Map<String, String> rawTsConfigs = new LinkedHashMap<>();
        Map<String, Integer> languageCoverage = new TreeMap<>();
        Set<String> javaInternalRoots = new HashSet<>();
        List<String> configLimitations = new ArrayList<>();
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

                // Capture tsconfig/jsconfig files (including local extended base configs)
                if (isTsConfigCandidate(relPath)) {
                    if (rawTsConfigs.size() >= MAX_TS_CONFIG_FILES) {
                        configLimitations.add("TS/JS config scan capped at " + MAX_TS_CONFIG_FILES + " files; skipped " + relPath);
                        continue;
                    }
                    if (entry.getSize() > maxFileBytes) {
                        skippedOversized++;
                        configLimitations.add("Skipped oversized TS/JS config: " + relPath);
                        continue;
                    }
                    long remainingBudget = maxDecompressedBytes - totalDecompressedBytes;
                    if (remainingBudget <= 0) {
                        truncatedDecompressed = true;
                        break;
                    }
                    ReadResult rr = readBoundedUtf8(tais, (int) Math.min(maxFileBytes, remainingBudget));
                    totalDecompressedBytes += rr.bytesRead();
                    if (rr.hitDecompressedCap(remainingBudget, maxFileBytes)) {
                        truncatedDecompressed = true;
                        break;
                    }
                    if (rr.content() != null) {
                        rawTsConfigs.put(relPath, rr.content());
                    } else {
                        skippedOversized++;
                        configLimitations.add("Skipped oversized TS/JS config: " + relPath);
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

        // Resolve active tsconfig.json / jsconfig.json by directory (tsconfig.json takes precedence)
        MutableTsStats tsStats = new MutableTsStats();
        Map<String, ResolvedTsConfig> activeConfigsByDir = buildActiveTsConfigs(rawTsConfigs, configLimitations, tsStats);
        int configsLoaded = (int) activeConfigsByDir.values().stream().filter(ResolvedTsConfig::valid).count();

        Map<EdgeKey, Set<String>> edgeEvidence = new LinkedHashMap<>();
        int[] unresolvedCounter = new int[]{0};

        for (SourceFileSnippet file : snippets) {
            switch (file.ext()) {
                case "java", "kt" -> extractJavaEdges(file, javaPackageToDistrict, javaInternalRoots, edgeEvidence, unresolvedCounter);
                case "ts", "tsx", "js", "jsx", "mjs", "cjs" -> extractTsEdges(file, normalizedPathToDistrict, activeConfigsByDir, edgeEvidence, unresolvedCounter, tsStats);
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

        TarballParseResult result = new TarballParseResult(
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
        TsAliasStats stats = new TsAliasStats(
                activeConfigsByDir.size(),
                configsLoaded,
                tsStats.configFilesParsed,
                tsStats.aliasImportsDiscovered,
                tsStats.aliasImportsResolved,
                tsStats.aliasImportsUnresolved,
                tsStats.baseUrlImportsResolved,
                tsStats.relativeImportsResolved,
                tsStats.relativeImportsUnresolved,
                tsStats.assetImportsIgnored,
                tsStats.externalImportsIgnored,
                List.copyOf(configLimitations)
        );
        return new DetailedParseResult(result, stats);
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
            Map<String, ResolvedTsConfig> activeConfigsByDir,
            Map<EdgeKey, Set<String>> edgeEvidence,
            int[] unresolvedCounter,
            MutableTsStats tsStats
    ) {
        Path baseDir = parentPath(file.relativePath());
        ResolvedTsConfig config = findNearestTsConfig(file.relativePath(), activeConfigsByDir);
        for (String spec : scanTsImportSpecifiers(file.content())) {
            if (spec == null || spec.isBlank()) {
                continue;
            }
            if (spec.startsWith(".")) {
                if (isStaticAssetSpecifier(spec)) {
                    tsStats.assetImportsIgnored++;
                    continue;
                }
                String resolved = normalizeRelative(baseDir, stripQueryAndHash(spec));
                String target = resolved == null ? null : lookupTsTarget(resolved, pathToDistrict);
                if (target == null) {
                    unresolvedCounter[0]++;
                    tsStats.relativeImportsUnresolved++;
                    continue;
                }
                tsStats.relativeImportsResolved++;
                if (!target.equals(file.districtKey())) {
                    addEvidence(edgeEvidence, file.districtKey(), target, file.relativePath() + " -> " + spec);
                }
                continue;
            }

            if (config == null || !config.valid()) {
                tsStats.externalImportsIgnored++;
                continue;
            }

            PathAliasRule matchedRule = matchBestAliasRule(spec, config.orderedRules());
            if (matchedRule != null) {
                if (isStaticAssetSpecifier(spec)) {
                    tsStats.assetImportsIgnored++;
                    continue;
                }
                tsStats.aliasImportsDiscovered++;
                String captured = matchedRule.capturedWildcard(stripQueryAndHash(spec));
                String effectiveBase = config.baseUrlDir() != null ? config.baseUrlDir() : matchedRule.originDir();
                String target = null;
                for (String targetPattern : matchedRule.targets()) {
                    String substituted = targetPattern.contains("*")
                            ? targetPattern.replaceFirst("\\*", Matcher.quoteReplacement(captured))
                            : targetPattern;
                    String resolved = normalizeRelative(pathFromDirString(effectiveBase), substituted);
                    if (resolved != null) {
                        target = lookupTsTarget(resolved, pathToDistrict);
                        if (target != null) {
                            break;
                        }
                    }
                }
                if (target == null) {
                    unresolvedCounter[0]++;
                    tsStats.aliasImportsUnresolved++;
                } else {
                    tsStats.aliasImportsResolved++;
                    if (!target.equals(file.districtKey())) {
                        addEvidence(edgeEvidence, file.districtKey(), target, file.relativePath() + " -> " + spec);
                    }
                }
                continue;
            }

            // Explicit baseUrl fallback: tracked separately so aliasImportsResolved <= aliasImportsDiscovered
            if (config.baseUrlDir() != null) {
                if (isStaticAssetSpecifier(spec)) {
                    tsStats.assetImportsIgnored++;
                    continue;
                }
                String resolved = normalizeRelative(pathFromDirString(config.baseUrlDir()), stripQueryAndHash(spec));
                String target = resolved == null ? null : lookupTsTarget(resolved, pathToDistrict);
                if (target != null) {
                    tsStats.baseUrlImportsResolved++;
                    if (!target.equals(file.districtKey())) {
                        addEvidence(edgeEvidence, file.districtKey(), target, file.relativePath() + " -> " + spec);
                    }
                    continue;
                }
            }

            tsStats.externalImportsIgnored++;
        }
    }

    private boolean isStaticAssetSpecifier(String spec) {
        return STATIC_ASSET_EXT.contains(extensionOf(stripQueryAndHash(spec)));
    }

    private String stripQueryAndHash(String spec) {
        int q = spec.indexOf('?');
        int h = spec.indexOf('#');
        int cut = -1;
        if (q >= 0 && h >= 0) {
            cut = Math.min(q, h);
        } else if (q >= 0) {
            cut = q;
        } else if (h >= 0) {
            cut = h;
        }
        return cut >= 0 ? spec.substring(0, cut) : spec;
    }

    private String lookupTsTarget(String normalizedNoExt, Map<String, String> pathToDistrict) {
        String target = pathToDistrict.get(normalizedNoExt);
        if (target == null) {
            target = pathToDistrict.get(normalizedNoExt + "/index");
        }
        return target;
    }

    private PathAliasRule matchBestAliasRule(String spec, List<PathAliasRule> orderedRules) {
        for (PathAliasRule rule : orderedRules) {
            if (rule.matches(spec)) {
                return rule;
            }
        }
        return null;
    }

    private boolean isTsConfigCandidate(String relPath) {
        if (relPath.startsWith("node_modules/") || relPath.contains("/node_modules/")) {
            return false;
        }
        String baseName = baseNameOf(relPath).toLowerCase();
        return baseName.equals("tsconfig.json")
                || baseName.equals("jsconfig.json")
                || (baseName.startsWith("tsconfig.") && baseName.endsWith(".json"))
                || (baseName.startsWith("jsconfig.") && baseName.endsWith(".json"));
    }

    private Map<String, ResolvedTsConfig> buildActiveTsConfigs(
            Map<String, String> rawTsConfigs,
            List<String> configLimitations,
            MutableTsStats tsStats
    ) {
        // Choose tsconfig.json over jsconfig.json when both reside in the same directory
        Map<String, String> selectedPathByDir = new LinkedHashMap<>();
        List<String> sortedPaths = new ArrayList<>(rawTsConfigs.keySet());
        sortedPaths.sort(Comparator.naturalOrder());
        for (String path : sortedPaths) {
            String baseName = baseNameOf(path).toLowerCase();
            if (!baseName.equals("tsconfig.json") && !baseName.equals("jsconfig.json")) {
                continue;
            }
            String dir = dirStringOf(path);
            String existing = selectedPathByDir.get(dir);
            if (existing == null || (baseName.equals("tsconfig.json") && baseNameOf(existing).equalsIgnoreCase("jsconfig.json"))) {
                selectedPathByDir.put(dir, path);
            }
        }

        Map<String, ResolvedTsConfig> memo = new HashMap<>();
        Map<String, ResolvedTsConfig> resolvedByDir = new HashMap<>();
        for (Map.Entry<String, String> entry : selectedPathByDir.entrySet()) {
            ResolvedTsConfig resolved = resolveSingleTsConfig(
                    entry.getValue(),
                    rawTsConfigs,
                    memo,
                    new LinkedHashSet<>(),
                    0,
                    configLimitations,
                    tsStats
            );
            resolvedByDir.put(entry.getKey(), resolved);
        }
        return resolvedByDir;
    }

    private ResolvedTsConfig resolveSingleTsConfig(
            String configPath,
            Map<String, String> rawTsConfigs,
            Map<String, ResolvedTsConfig> memo,
            Set<String> visiting,
            int depth,
            List<String> configLimitations,
            MutableTsStats tsStats
    ) {
        ResolvedTsConfig cached = memo.get(configPath);
        if (cached != null) {
            return cached;
        }
        String configDir = dirStringOf(configPath);
        if (depth > MAX_TS_EXTENDS_DEPTH) {
            configLimitations.add("Exceeded max extends depth (" + MAX_TS_EXTENDS_DEPTH + ") while resolving " + configPath);
            return new ResolvedTsConfig(configPath, configDir, null, List.of(), false, true);
        }
        if (!visiting.add(configPath)) {
            configLimitations.add("Detected cyclic extends involving " + configPath);
            return new ResolvedTsConfig(configPath, configDir, null, List.of(), false, true);
        }
        boolean brokenChain = false;
        try {
            String raw = rawTsConfigs.get(configPath);
            if (raw == null) {
                return new ResolvedTsConfig(configPath, configDir, null, List.of(), false, true);
            }
            if (raw.startsWith("\uFEFF")) {
                raw = raw.substring(1);
            }
            tsStats.configFilesParsed++;
            JsonNode root;
            try {
                root = TSCONFIG_MAPPER.readTree(raw);
            } catch (Exception ex) {
                configLimitations.add("Malformed TS/JS config ignored: " + configPath);
                ResolvedTsConfig invalid = new ResolvedTsConfig(configPath, configDir, null, List.of(), false, true);
                memo.put(configPath, invalid);
                return invalid;
            }
            if (root == null || !root.isObject()) {
                configLimitations.add("Malformed TS/JS config ignored (expected JSON object): " + configPath);
                ResolvedTsConfig invalid = new ResolvedTsConfig(configPath, configDir, null, List.of(), false, true);
                memo.put(configPath, invalid);
                return invalid;
            }

            String inheritedBaseUrl = null;
            List<PathAliasRule> inheritedRules = List.of();

            JsonNode extendsNode = root.get("extends");
            if (extendsNode != null && !extendsNode.isNull()) {
                if (extendsNode.isTextual()) {
                    String extSpec = extendsNode.asText().trim();
                    if (!extSpec.startsWith(".")) {
                        configLimitations.add("Non-relative extends not supported in " + configPath + ": " + extSpec);
                    } else {
                        String extPath = resolveExtendedConfigPath(configDir, extSpec, rawTsConfigs);
                        if (extPath == null) {
                            configLimitations.add("Unresolved local extends in " + configPath + ": " + extSpec);
                            brokenChain = true;
                        } else {
                            ResolvedTsConfig parent = resolveSingleTsConfig(extPath, rawTsConfigs, memo, visiting, depth + 1, configLimitations, tsStats);
                            if (parent.cyclicOrBroken() || !parent.valid()) {
                                brokenChain = true;
                            } else {
                                inheritedBaseUrl = parent.baseUrlDir();
                                inheritedRules = parent.orderedRules();
                            }
                        }
                    }
                } else if (extendsNode.isArray()) {
                    configLimitations.add("Array extends syntax is not supported in " + configPath);
                } else {
                    configLimitations.add("Unsupported extends value in " + configPath);
                    brokenChain = true;
                }
            }

            if (brokenChain) {
                // Do not return a falsely valid config or cache a cycle-tainted intermediate result
                return new ResolvedTsConfig(configPath, configDir, null, List.of(), false, true);
            }

            JsonNode compilerOptions = root.get("compilerOptions");
            String baseUrlDir = inheritedBaseUrl;
            List<PathAliasRule> rules = inheritedRules;

            if (compilerOptions != null && compilerOptions.isObject()) {
                JsonNode baseUrlNode = compilerOptions.get("baseUrl");
                if (baseUrlNode != null && !baseUrlNode.isNull()) {
                    if (!baseUrlNode.isTextual() || baseUrlNode.asText().isBlank()) {
                        configLimitations.add("Invalid baseUrl in " + configPath + "; inherited baseUrl was not retained.");
                        baseUrlDir = null;
                    } else {
                        String resolvedBase = normalizeRelativeRaw(pathFromDirString(configDir), baseUrlNode.asText().trim());
                        if (resolvedBase == null) {
                            configLimitations.add("baseUrl escapes repository root in " + configPath + ": " + baseUrlNode.asText() + "; inherited baseUrl was not retained.");
                            baseUrlDir = null;
                        } else {
                            baseUrlDir = resolvedBase;
                        }
                    }
                }

                JsonNode pathsNode = compilerOptions.get("paths");
                if (pathsNode != null) {
                    if (pathsNode.isObject()) {
                        List<PathAliasRule> parsed = new ArrayList<>();
                        for (var f : pathsNode.properties()) {
                            String pattern = f.getKey();
                            JsonNode targetsNode = f.getValue();
                            if (pattern == null || pattern.isBlank() || targetsNode == null || !targetsNode.isArray()) {
                                continue;
                            }
                            int starIdx = pattern.indexOf('*');
                            if (starIdx >= 0 && pattern.indexOf('*', starIdx + 1) >= 0) {
                                configLimitations.add("Ignored multi-wildcard alias pattern in " + configPath + ": " + pattern);
                                continue;
                            }
                            List<String> targets = new ArrayList<>();
                            for (JsonNode t : targetsNode) {
                                if (t != null && t.isTextual() && !t.asText().isBlank()) {
                                    targets.add(t.asText().trim());
                                }
                            }
                            if (targets.isEmpty()) {
                                continue;
                            }
                            if (starIdx >= 0) {
                                parsed.add(new PathAliasRule(
                                        pattern,
                                        true,
                                        pattern.substring(0, starIdx),
                                        pattern.substring(starIdx + 1),
                                        List.copyOf(targets),
                                        configDir
                                ));
                            } else {
                                parsed.add(new PathAliasRule(
                                        pattern,
                                        false,
                                        pattern,
                                        "",
                                        List.copyOf(targets),
                                        configDir
                                ));
                            }
                        }
                        // Deterministic priority: exact matches first, then longest prefix, then longest suffix
                        parsed.sort(Comparator
                                .comparing(PathAliasRule::hasWildcard)
                                .thenComparing(Comparator.comparingInt((PathAliasRule r) -> r.prefix().length()).reversed())
                                .thenComparing(Comparator.comparingInt((PathAliasRule r) -> r.suffix().length()).reversed())
                        );
                        rules = List.copyOf(parsed);
                    } else {
                        configLimitations.add("Malformed compilerOptions.paths ignored in " + configPath);
                    }
                }
            }

            ResolvedTsConfig valid = new ResolvedTsConfig(configPath, configDir, baseUrlDir, rules, true, false);
            memo.put(configPath, valid);
            return valid;
        } finally {
            visiting.remove(configPath);
        }
    }

    private String resolveExtendedConfigPath(String fromDir, String extSpec, Map<String, String> rawTsConfigs) {
        String base = normalizeRelativeRaw(pathFromDirString(fromDir), extSpec);
        if (base == null) {
            return null;
        }
        if (rawTsConfigs.containsKey(base)) {
            return base;
        }
        if (!base.endsWith(".json") && rawTsConfigs.containsKey(base + ".json")) {
            return base + ".json";
        }
        String nested = base.isEmpty() ? "tsconfig.json" : base + "/tsconfig.json";
        if (rawTsConfigs.containsKey(nested)) {
            return nested;
        }
        return null;
    }

    private ResolvedTsConfig findNearestTsConfig(String relFilePath, Map<String, ResolvedTsConfig> activeConfigsByDir) {
        if (activeConfigsByDir.isEmpty()) {
            return null;
        }
        String dir = dirStringOf(relFilePath);
        while (true) {
            ResolvedTsConfig match = activeConfigsByDir.get(dir);
            if (match != null) {
                return match;
            }
            if (dir.isEmpty()) {
                return null;
            }
            int slash = dir.lastIndexOf('/');
            dir = slash >= 0 ? dir.substring(0, slash) : "";
        }
    }

    private enum TsTokKind { WORD, STRING, PUNCT }

    private record TsTok(TsTokKind kind, String text) {
    }

    private static final Set<String> EXPORT_DECL_STOP_WORDS = Set.of(
            "const", "let", "var", "function", "class", "interface", "enum",
            "default", "async", "abstract", "namespace", "declare"
    );

    /**
     * Lightweight lexical scanner for JS/TS import, export-from, require(), and dynamic import()
     * module specifiers. Skips comments (preserving token boundaries), ordinary strings, and
     * template literals (with nested ${...} depth tracking) so import-like text inside comments,
     * strings, or template literals cannot produce false dependencies.
     * Single/double-quoted strings stop at unescaped newlines so JSX apostrophes (e.g. "Don't")
     * cannot poison comment/code scanning on subsequent lines.
     */
    static List<String> scanTsImportSpecifiers(String source) {
        List<TsTok> tokens = tokenizeTsForImports(source);
        List<String> specs = new ArrayList<>();
        int n = tokens.size();
        for (int i = 0; i < n; i++) {
            TsTok tok = tokens.get(i);
            if (tok.kind() != TsTokKind.WORD) {
                continue;
            }
            boolean afterDot = i > 0 && tokens.get(i - 1).kind() == TsTokKind.PUNCT && ".".equals(tokens.get(i - 1).text());
            if (afterDot) {
                continue;
            }
            String word = tok.text();
            if ("require".equals(word)) {
                if (i + 3 < n && isPunct(tokens.get(i + 1), "(")
                        && tokens.get(i + 2).kind() == TsTokKind.STRING
                        && isPunct(tokens.get(i + 3), ")")) {
                    specs.add(tokens.get(i + 2).text());
                }
            } else if ("import".equals(word)) {
                if (i + 2 < n && isPunct(tokens.get(i + 1), "(")
                        && tokens.get(i + 2).kind() == TsTokKind.STRING
                        && (i + 3 < n && (isPunct(tokens.get(i + 3), ")") || isPunct(tokens.get(i + 3), ",")))) {
                    specs.add(tokens.get(i + 2).text());
                } else if (i + 1 < n && tokens.get(i + 1).kind() == TsTokKind.STRING) {
                    specs.add(tokens.get(i + 1).text());
                } else {
                    i = scanFromClause(tokens, i + 1, specs, false);
                }
            } else if ("export".equals(word)) {
                if (i + 1 < n && tokens.get(i + 1).kind() == TsTokKind.WORD
                        && EXPORT_DECL_STOP_WORDS.contains(tokens.get(i + 1).text())) {
                    continue;
                }
                i = scanFromClause(tokens, i + 1, specs, true);
            }
        }
        return specs;
    }

    private static int scanFromClause(List<TsTok> tokens, int start, List<String> specs, boolean isExport) {
        int braceDepth = 0;
        int parenDepth = 0;
        int i = start;
        while (i < tokens.size()) {
            TsTok t = tokens.get(i);
            if (isPunct(t, ";")) {
                return i;
            }
            if (isPunct(t, "{")) {
                braceDepth++;
            } else if (isPunct(t, "}")) {
                if (braceDepth == 0) {
                    return i;
                }
                braceDepth--;
            } else if (isPunct(t, "(")) {
                parenDepth++;
            } else if (isPunct(t, ")")) {
                if (parenDepth == 0) {
                    return i;
                }
                parenDepth--;
            } else if (braceDepth == 0 && parenDepth == 0) {
                if (isPunct(t, "=")) {
                    // For 'export type Foo = ...' or 'import x = require(...)', stop here so
                    // require() is still seen by the outer loop on the next iteration.
                    return i;
                }
                if (t.kind() == TsTokKind.WORD && "from".equals(t.text())
                        && i + 1 < tokens.size() && tokens.get(i + 1).kind() == TsTokKind.STRING) {
                    specs.add(tokens.get(i + 1).text());
                    return i + 1;
                }
                if (isExport && t.kind() == TsTokKind.WORD && EXPORT_DECL_STOP_WORDS.contains(t.text())
                        && !"type".equals(tokens.get(i - 1).text())) {
                    return i - 1;
                }
                // Stop ASI-style unclosed import before next top-level import/export statement
                if (i > start && t.kind() == TsTokKind.WORD && ("import".equals(t.text()) || "export".equals(t.text()))) {
                    return i - 1;
                }
            }
            i++;
        }
        return i;
    }

    private static boolean isPunct(TsTok tok, String s) {
        return tok.kind() == TsTokKind.PUNCT && s.equals(tok.text());
    }

    private static List<TsTok> tokenizeTsForImports(String source) {
        List<TsTok> tokens = new ArrayList<>();
        int n = source.length();
        int i = 0;
        // Tracks brace depth inside template-literal ${...} interpolations
        int[] templateBraceStack = new int[16];
        int templateDepth = 0;

        while (i < n) {
            char c = source.charAt(i);
            char next = i + 1 < n ? source.charAt(i + 1) : '\0';

            if (Character.isWhitespace(c)) {
                i++;
                continue;
            }
            // Line comment
            if (c == '/' && next == '/') {
                i += 2;
                while (i < n && source.charAt(i) != '\n' && source.charAt(i) != '\r') {
                    i++;
                }
                continue;
            }
            // Block comment (naturally separates adjacent tokens)
            if (c == '/' && next == '*') {
                i += 2;
                while (i + 1 < n && !(source.charAt(i) == '*' && source.charAt(i + 1) == '/')) {
                    i++;
                }
                i = i + 1 < n ? i + 2 : n;
                continue;
            }
            // Template literal
            if (c == '`') {
                i = skipTemplateSegment(source, i + 1, templateBraceStack, templateDepth);
                if (i < 0) {
                    // Encountered '${' — enter expression inside template literal
                    i = -i;
                    if (templateDepth < templateBraceStack.length) {
                        templateBraceStack[templateDepth++] = 0;
                    }
                }
                continue;
            }
            // Inside template ${...}: resume template literal on matching '}'
            if (templateDepth > 0 && c == '}') {
                if (templateBraceStack[templateDepth - 1] == 0) {
                    templateDepth--;
                    tokens.add(new TsTok(TsTokKind.PUNCT, "}"));
                    i = skipTemplateSegment(source, i + 1, templateBraceStack, templateDepth);
                    if (i < 0) {
                        i = -i;
                        if (templateDepth < templateBraceStack.length) {
                            templateBraceStack[templateDepth++] = 0;
                        }
                    }
                    continue;
                } else {
                    templateBraceStack[templateDepth - 1]--;
                }
            } else if (templateDepth > 0 && c == '{') {
                templateBraceStack[templateDepth - 1]++;
            }
            // Single/double quoted string literal (stops at unescaped newline to isolate JSX apostrophes)
            if (c == '\'' || c == '"') {
                char quote = c;
                StringBuilder sb = new StringBuilder();
                int j = i + 1;
                boolean closed = false;
                while (j < n) {
                    char sc = source.charAt(j);
                    if (sc == '\\' && j + 1 < n) {
                        char esc = source.charAt(j + 1);
                        if (esc != '\n' && esc != '\r') {
                            sb.append(esc);
                        }
                        j += 2;
                        continue;
                    }
                    if (sc == quote) {
                        closed = true;
                        j++;
                        break;
                    }
                    if (sc == '\n' || sc == '\r') {
                        break;
                    }
                    sb.append(sc);
                    j++;
                }
                if (closed) {
                    tokens.add(new TsTok(TsTokKind.STRING, sb.toString()));
                }
                i = j;
                continue;
            }
            // Regex literal heuristic: skip /.../ when preceded by expression-starting token
            if (c == '/' && looksLikeRegexStart(tokens)) {
                int j = i + 1;
                boolean inClass = false;
                boolean closed = false;
                while (j < n) {
                    char rc = source.charAt(j);
                    if (rc == '\\' && j + 1 < n) {
                        j += 2;
                        continue;
                    }
                    if (rc == '[') {
                        inClass = true;
                    } else if (rc == ']') {
                        inClass = false;
                    } else if (rc == '/' && !inClass) {
                        closed = true;
                        j++;
                        break;
                    } else if (rc == '\n' || rc == '\r') {
                        break;
                    }
                    j++;
                }
                if (closed) {
                    while (j < n && Character.isLetter(source.charAt(j))) {
                        j++;
                    }
                    i = j;
                    continue;
                }
            }
            // Identifier / keyword
            if (Character.isJavaIdentifierStart(c)) {
                int j = i + 1;
                while (j < n && Character.isJavaIdentifierPart(source.charAt(j))) {
                    j++;
                }
                tokens.add(new TsTok(TsTokKind.WORD, source.substring(i, j)));
                i = j;
                continue;
            }
            // Punctuation (collapse nothing except keep '.' distinct from other chars)
            tokens.add(new TsTok(TsTokKind.PUNCT, String.valueOf(c)));
            i++;
        }
        return tokens;
    }

    /**
     * Skips template literal literal text from {@code start}.
     * Returns positive index after closing backtick (or EOF), or negative {@code -nextIndex}
     * when {@code ${} begins an interpolated expression.
     */
    private static int skipTemplateSegment(String source, int start, int[] stack, int depth) {
        int n = source.length();
        int i = start;
        while (i < n) {
            char c = source.charAt(i);
            if (c == '\\' && i + 1 < n) {
                i += 2;
                continue;
            }
            if (c == '`') {
                return i + 1;
            }
            if (c == '$' && i + 1 < n && source.charAt(i + 1) == '{') {
                return -(i + 2);
            }
            i++;
        }
        return n;
    }

    private static boolean looksLikeRegexStart(List<TsTok> tokens) {
        if (tokens.isEmpty()) {
            return true;
        }
        TsTok prev = tokens.get(tokens.size() - 1);
        if (prev.kind() == TsTokKind.PUNCT) {
            return switch (prev.text()) {
                case "=", "(", "[", ",", ":", ";", "!", "&", "|", "?", "{", "}", "+", "-", "*", "%" -> true;
                default -> false;
            };
        }
        if (prev.kind() == TsTokKind.WORD) {
            return switch (prev.text()) {
                case "return", "throw", "case", "typeof", "void", "delete", "in", "instanceof", "of", "new", "yield", "await" -> true;
                default -> false;
            };
        }
        return false;
    }

    private Path parentPath(String relPath) {
        Path p = Path.of(relPath).getParent();
        return p == null ? Path.of("") : p;
    }

    private Path pathFromDirString(String dir) {
        return dir == null || dir.isEmpty() ? Path.of("") : Path.of(dir);
    }

    private String dirStringOf(String relPath) {
        int slash = relPath.lastIndexOf('/');
        return slash >= 0 ? relPath.substring(0, slash) : "";
    }

    private String baseNameOf(String relPath) {
        int slash = relPath.lastIndexOf('/');
        return slash >= 0 ? relPath.substring(slash + 1) : relPath;
    }

    private String normalizeRelativeRaw(Path baseDir, String spec) {
        try {
            Path resolved = baseDir.resolve(spec).normalize();
            String text = resolved.toString().replace('\\', '/');
            if (text.equals("..")) {
                return null;
            }
            if (text.startsWith("../") || text.startsWith("/")) {
                return null;
            }
            if (text.equals(".")) {
                return "";
            }
            return text.replaceAll("/+$", "");
        } catch (Exception ex) {
            return null;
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
