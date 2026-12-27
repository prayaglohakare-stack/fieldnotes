package com.fieldnotes.analysis;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

public class DistrictGrouper {

    public record TreeBlob(String path, long sizeBytes) {
    }

    public record FileSummary(String path, long sizeBytes, String language) {
    }

    public record GroupedDistrict(
            String key,
            String displayName,
            String pathPrefix,
            DistrictPathClassifier.DistrictKind kind,
            int fileCount,
            long totalBytes,
            String primaryLanguage,
            Map<String, Integer> languages,
            List<FileSummary> topFiles,
            String colorToken
    ) {
    }

    private static final Map<String, String> EXT_LANGUAGE = Map.ofEntries(
            Map.entry("java", "Java"),
            Map.entry("kt", "Kotlin"),
            Map.entry("groovy", "Groovy"),
            Map.entry("ts", "TypeScript"),
            Map.entry("tsx", "TypeScript"),
            Map.entry("js", "JavaScript"),
            Map.entry("jsx", "JavaScript"),
            Map.entry("mjs", "JavaScript"),
            Map.entry("cjs", "JavaScript"),
            Map.entry("py", "Python"),
            Map.entry("go", "Go"),
            Map.entry("rs", "Rust"),
            Map.entry("rb", "Ruby"),
            Map.entry("cs", "C#"),
            Map.entry("cpp", "C++"),
            Map.entry("c", "C"),
            Map.entry("h", "C/C++"),
            Map.entry("html", "HTML"),
            Map.entry("css", "CSS"),
            Map.entry("scss", "SCSS"),
            Map.entry("md", "Markdown"),
            Map.entry("jelly", "Jenkins Jelly"),
            Map.entry("json", "JSON"),
            Map.entry("yml", "YAML"),
            Map.entry("yaml", "YAML"),
            Map.entry("xml", "XML"),
            Map.entry("properties", "Properties"),
            Map.entry("sql", "SQL"),
            Map.entry("sh", "Shell"),
            Map.entry("svg", "SVG")
    );

    public List<GroupedDistrict> group(List<TreeBlob> blobs) {
        Map<String, DistrictPathClassifier.ClassifiedDistrict> meta = new LinkedHashMap<>();
        Map<String, List<FileSummary>> filesByDistrict = new LinkedHashMap<>();

        for (TreeBlob blob : blobs) {
            if (blob.path() == null || blob.path().isBlank()) {
                continue;
            }
            DistrictPathClassifier.ClassifiedDistrict classified = DistrictPathClassifier.classify(blob.path());
            meta.putIfAbsent(classified.key(), classified);
            String lang = detectLanguage(blob.path());
            filesByDistrict.computeIfAbsent(classified.key(), k -> new ArrayList<>())
                    .add(new FileSummary(blob.path(), Math.max(0L, blob.sizeBytes()), lang));
        }

        List<GroupedDistrict> result = new ArrayList<>();
        for (Map.Entry<String, List<FileSummary>> entry : filesByDistrict.entrySet()) {
            DistrictPathClassifier.ClassifiedDistrict info = meta.get(entry.getKey());
            List<FileSummary> files = entry.getValue();
            long totalBytes = 0L;
            Map<String, Integer> langCounts = new HashMap<>();
            for (FileSummary f : files) {
                totalBytes += f.sizeBytes();
                if (!"Other".equals(f.language())) {
                    langCounts.merge(f.language(), 1, Integer::sum);
                }
            }
            String primaryLang = langCounts.entrySet().stream()
                    .max(Map.Entry.<String, Integer>comparingByValue().thenComparing(Map.Entry::getKey))
                    .map(Map.Entry::getKey)
                    .orElse("Mixed");

            Map<String, Integer> sortedLangs = new TreeMap<>();
            langCounts.entrySet().stream()
                    .sorted(Map.Entry.<String, Integer>comparingByValue(Comparator.reverseOrder()))
                    .limit(6)
                    .forEach(e -> sortedLangs.put(e.getKey(), e.getValue()));

            List<FileSummary> topFiles = files.stream()
                    .sorted(Comparator.comparingLong(FileSummary::sizeBytes).reversed().thenComparing(FileSummary::path))
                    .limit(10)
                    .toList();

            result.add(new GroupedDistrict(
                    info.key(),
                    info.displayName(),
                    info.pathPrefix(),
                    info.kind(),
                    files.size(),
                    totalBytes,
                    primaryLang,
                    sortedLangs,
                    topFiles,
                    colorTokenFor(info.kind())
            ));
        }

        result.sort(Comparator
                .comparingInt((GroupedDistrict d) -> kindRank(d.kind()))
                .thenComparing(Comparator.comparingInt(GroupedDistrict::fileCount).reversed())
                .thenComparing(GroupedDistrict::key));
        return result;
    }

    public static String detectLanguage(String path) {
        int slash = path.lastIndexOf('/');
        int dot = path.lastIndexOf('.');
        if (dot <= slash || dot == path.length() - 1) {
            return "Other";
        }
        String ext = path.substring(dot + 1).toLowerCase();
        return EXT_LANGUAGE.getOrDefault(ext, "Other");
    }

    private static String colorTokenFor(DistrictPathClassifier.DistrictKind kind) {
        return switch (kind) {
            case SOURCE -> "verdigris";
            case TEST -> "brass";
            case RESOURCES -> "slate";
            case DOCS -> "parchment";
            case INFRA -> "iron";
            case ROOT -> "pewter";
        };
    }

    private static int kindRank(DistrictPathClassifier.DistrictKind kind) {
        return switch (kind) {
            case SOURCE -> 0;
            case TEST -> 1;
            case RESOURCES -> 2;
            case DOCS -> 3;
            case INFRA -> 4;
            case ROOT -> 5;
        };
    }
}
