package com.fieldnotes.analysis;

import java.util.ArrayList;
import java.util.List;

/**
 * Transparent Evidence & Confidence model attached consistently to Atlas,
 * Human Map, Architectural Intelligence, Field Report, and Time Machine outputs.
 * Prevents partial samples (e.g. 12/190 commits with file-level attribution)
 * from silently masquerading as high-confidence facts.
 */
public final class EvidenceModel {

    public enum Confidence {
        HIGH, MEDIUM, LOW, NONE
    }

    public enum RelationshipType {
        OBSERVED, PARTIALLY_OBSERVED, INFERRED
    }

    public record EvidenceRecord(
            String metricKey,
            String label,
            String dataSource,
            int sampleSize,
            Integer populationSize,
            Double coveragePct,
            String analysisWindow,
            Confidence confidence,
            RelationshipType relationshipType,
            String note
    ) {
    }

    private EvidenceModel() {
    }

    public static Confidence classifyCoverage(int sample, Integer population) {
        if (sample <= 0) {
            return Confidence.NONE;
        }
        if (population == null || population <= 0) {
            return Confidence.MEDIUM;
        }
        double pct = (sample * 100.0) / population;
        if (pct >= 80.0) return Confidence.HIGH;
        if (pct >= 30.0) return Confidence.MEDIUM;
        return Confidence.LOW;
    }

    public static Double coveragePct(int sample, Integer population) {
        if (population == null || population <= 0) {
            return null;
        }
        double pct = Math.min(100.0, (sample * 100.0) / population);
        return Math.round(pct * 10.0) / 10.0;
    }

    public static List<EvidenceRecord> buildForSnapshot(
            int filesIndexed,
            boolean tarballParsed,
            int parsedSourceFiles,
            int unresolvedImports,
            int commitsAnalyzed,
            boolean commitsTruncated,
            int commitsWithFiles,
            int commitsMissingTimestamp,
            String contributorEdgeBasis,
            String prMetricsBasis,
            String windowLabel
    ) {
        List<EvidenceRecord> records = new ArrayList<>();

        // 1. Directory & file structure
        records.add(new EvidenceRecord(
                "architecture_tree",
                "Directory & file structure",
                "GET /repos/{owner}/{repo}/git/trees/{sha}?recursive=1",
                filesIndexed,
                filesIndexed > 0 ? filesIndexed : null,
                filesIndexed > 0 ? 100.0 : null,
                windowLabel,
                filesIndexed > 0 ? Confidence.HIGH : Confidence.NONE,
                RelationshipType.OBSERVED,
                filesIndexed > 0
                        ? "Observed directly from the Git tree object."
                        : "No file blobs indexed in this snapshot."
        ));

        // 2. Static dependency graph
        Confidence depConf = !tarballParsed ? Confidence.NONE
                : (unresolvedImports == 0 ? Confidence.HIGH : Confidence.MEDIUM);
        RelationshipType depRel = !tarballParsed ? RelationshipType.INFERRED
                : (unresolvedImports == 0 ? RelationshipType.OBSERVED : RelationshipType.PARTIALLY_OBSERVED);
        String depNote = !tarballParsed
                ? "Tarball could not be parsed; no static import pathways are displayed."
                : unresolvedImports > 0
                        ? "Parsed statically from archive source files; " + unresolvedImports + " internal import(s) could not be resolved."
                        : "Parsed statically from archive source files with no unresolved internal imports detected.";
        records.add(new EvidenceRecord(
                "dependency_graph",
                "Static import pathways",
                tarballParsed ? "GET /repos/{owner}/{repo}/tarball/{sha}" : "Unavailable",
                parsedSourceFiles,
                null,
                null,
                windowLabel,
                depConf,
                depRel,
                depNote
        ));

        // 3. Commit-to-district ownership attribution (the critical 12/190 gap!)
        Double attrPct = coveragePct(commitsWithFiles, commitsAnalyzed);
        Confidence attrConf = classifyCoverage(commitsWithFiles, commitsAnalyzed);
        String attrNote = commitsWithFiles == 0
                ? "No commit file lists were fetched; district ownership is unavailable."
                : (attrConf == Confidence.LOW
                        ? "Only " + commitsWithFiles + " of " + commitsAnalyzed + " commits (" + attrPct + "%) carry file-level attribution. Treat district ownership and shared-district edges as a recent sample, not full history."
                        : "Based on " + commitsWithFiles + " of " + commitsAnalyzed + " commits (" + attrPct + "%) enriched via immutable SHA-cached /commits/{sha} calls.");
        records.add(new EvidenceRecord(
                "district_ownership",
                "Commit-to-module attribution",
                "GET /repos/{owner}/{repo}/commits/{sha} (SHA-cached)",
                commitsWithFiles,
                commitsAnalyzed > 0 ? commitsAnalyzed : null,
                attrPct,
                windowLabel,
                attrConf,
                commitsWithFiles == commitsAnalyzed && commitsAnalyzed > 0
                        ? RelationshipType.OBSERVED
                        : (commitsWithFiles > 0 ? RelationshipType.PARTIALLY_OBSERVED : RelationshipType.INFERRED),
                attrNote
        ));

        // 4. Contributor collaboration edges
        boolean sharedDistrict = "SHARED_DISTRICT".equals(contributorEdgeBasis);
        records.add(new EvidenceRecord(
                "contributor_collaboration",
                "Contributor collaboration links",
                sharedDistrict ? "Derived from enriched commit-to-district overlap" : "Derived from overlapping active calendar months",
                sharedDistrict ? commitsWithFiles : Math.max(0, commitsAnalyzed - commitsMissingTimestamp),
                commitsAnalyzed > 0 ? commitsAnalyzed : null,
                sharedDistrict ? attrPct : coveragePct(Math.max(0, commitsAnalyzed - commitsMissingTimestamp), commitsAnalyzed),
                windowLabel,
                sharedDistrict ? attrConf : (commitsAnalyzed > 0 ? Confidence.LOW : Confidence.NONE),
                sharedDistrict && attrConf == Confidence.HIGH ? RelationshipType.PARTIALLY_OBSERVED : RelationshipType.INFERRED,
                sharedDistrict
                        ? "Links indicate contributors who modified the same module within the enriched sample (" + commitsWithFiles + "/" + commitsAnalyzed + " commits); co-modification does not guarantee direct code review."
                        : "Links are inferred from overlapping active months only because file-level commit data was unavailable."
        ));

        // 5. Timeline cadence
        int datedCommits = Math.max(0, commitsAnalyzed - commitsMissingTimestamp);
        Double tsPct = coveragePct(datedCommits, commitsAnalyzed);
        Confidence tsConf = commitsAnalyzed == 0 ? Confidence.NONE
                : (commitsMissingTimestamp > 0 || commitsTruncated ? Confidence.MEDIUM : Confidence.HIGH);
        String tsNote = commitsMissingTimestamp > 0
                ? commitsMissingTimestamp + " commit(s) lacked parseable timestamps and were excluded."
                : (commitsTruncated
                        ? "Commit history is capped to protect GitHub API rate limits; timeline reflects the recent analyzed window."
                        : "All analyzed commits carry observed Git author timestamps.");
        records.add(new EvidenceRecord(
                "timeline_cadence",
                "Commit timeline history",
                "GET /repos/{owner}/{repo}/commits?per_page=100",
                datedCommits,
                commitsAnalyzed > 0 ? commitsAnalyzed : null,
                tsPct,
                windowLabel,
                tsConf,
                RelationshipType.OBSERVED,
                tsNote
        ));

        // 6. PR / Issue metrics
        boolean hasPulls = "PULLS_AND_ISSUES_ENDPOINTS".equals(prMetricsBasis);
        records.add(new EvidenceRecord(
                "pr_review_signals",
                "Issue & PR conversation signals",
                hasPulls ? "GET /pulls?state=all + GET /issues?state=all" : "GET /issues?state=all (PR fallback)",
                hasPulls ? 1 : 0,
                1,
                hasPulls ? 100.0 : 50.0,
                windowLabel,
                hasPulls ? Confidence.MEDIUM : Confidence.LOW,
                hasPulls ? RelationshipType.PARTIALLY_OBSERVED : RelationshipType.INFERRED,
                "Uses issue-level conversation comments; inline code review comments are not queried in default budget mode."
        ));

        return records;
    }
}
