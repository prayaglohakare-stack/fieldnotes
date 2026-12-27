package com.fieldnotes.ingestion;

import java.util.List;
import java.util.Map;

public record TarballParseResult(
        int parsedSourceFiles,
        int entriesScanned,
        long totalDecompressedBytes,
        int skippedUnsafeEntries,
        int skippedOversizedFiles,
        int unsupportedLanguageFiles,
        int unresolvedInternalImports,
        boolean truncatedByFileCap,
        boolean truncatedByDecompressedLimit,
        boolean truncatedByEntryLimit,
        Map<String, Integer> languageCoverage,
        List<ExtractedEdge> edges
) {
    public record ExtractedEdge(
            String sourceDistrict,
            String targetDistrict,
            int weight,
            List<String> evidence
    ) {
    }
}
