package com.fieldnotes.analysis;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Produces transparent, explainable heuristics from real repository telemetry.
 * Every signal cites its exact threshold rule and measured evidence numbers.
 */
public class UnfinishedBusinessEvaluator {

    public record WorkItemInput(
            int number,
            String type,
            String state,
            String title,
            String htmlUrl,
            String authorLogin,
            List<String> labels,
            int commentsCount,
            boolean draft,
            Instant createdAt,
            Instant updatedAt,
            int ageDays,
            int idleDays
    ) {
    }

    public record SignalOutput(
            String category,
            String severity,
            String title,
            String explanation,
            String heuristicRule,
            Map<String, Object> evidence,
            String targetUrl
    ) {
    }

    private static final Set<String> GOOD_FIRST_LABELS = Set.of(
            "good first issue", "help wanted", "documentation", "docs", "beginner", "easy", "starter", "hacktoberfest"
    );

    public List<SignalOutput> evaluate(
            String repoHtmlUrl,
            List<WorkItemInput> workItems,
            List<DistrictGrouper.GroupedDistrict> districts,
            List<CartographicLayoutEngine.EdgeWeight> importEdges,
            ContributorNetworkBuilder.NetworkResult network,
            int totalCommitsAnalyzed
    ) {
        List<SignalOutput> signals = new ArrayList<>();

        // 1. Stale open PRs
        List<WorkItemInput> openPrs = workItems.stream()
                .filter(w -> "PR".equals(w.type()) && "OPEN".equals(w.state()))
                .toList();
        for (WorkItemInput pr : openPrs) {
            if (pr.idleDays() >= 30) {
                boolean severe = pr.idleDays() >= 90;
                signals.add(new SignalOutput(
                        "STALE_PR",
                        severe ? "ATTENTION" : "WATCH",
                        "Pull request #" + pr.number() + " awaiting activity for " + pr.idleDays() + " days",
                        "\"" + pr.title() + "\" has not been updated since " + pr.updatedAt() + ".",
                        severe
                                ? "itemType == PR && state == OPEN && idleDays >= 90 -> ATTENTION"
                                : "itemType == PR && state == OPEN && idleDays >= 30 -> WATCH",
                        evidenceOf("prNumber", pr.number(), "idleDays", pr.idleDays(), "ageDays", pr.ageDays(), "comments", pr.commentsCount(), "draft", pr.draft()),
                        pr.htmlUrl()
                ));
            }
        }

        // 2. Stale open Issues
        List<WorkItemInput> openIssues = workItems.stream()
                .filter(w -> "ISSUE".equals(w.type()) && "OPEN".equals(w.state()))
                .toList();
        for (WorkItemInput issue : openIssues) {
            if (issue.idleDays() >= 60) {
                boolean severe = issue.idleDays() >= 180;
                signals.add(new SignalOutput(
                        "STALE_ISSUE",
                        severe ? "ATTENTION" : "WATCH",
                        "Issue #" + issue.number() + " quiet for " + issue.idleDays() + " days",
                        "\"" + issue.title() + "\" has had no recorded updates for " + issue.idleDays() + " days.",
                        severe
                                ? "itemType == ISSUE && state == OPEN && idleDays >= 180 -> ATTENTION"
                                : "itemType == ISSUE && state == OPEN && idleDays >= 60 -> WATCH",
                        evidenceOf("issueNumber", issue.number(), "idleDays", issue.idleDays(), "ageDays", issue.ageDays(), "comments", issue.commentsCount()),
                        issue.htmlUrl()
                ));
            }
        }

        // 3. Entry-point contribution opportunities
        for (WorkItemInput issue : openIssues) {
            List<String> matched = issue.labels().stream()
                    .filter(l -> GOOD_FIRST_LABELS.contains(l.toLowerCase(Locale.ROOT)))
                    .toList();
            if (!matched.isEmpty()) {
                signals.add(new SignalOutput(
                        "GOOD_FIRST_OPPORTUNITY",
                        "INFO",
                        "Contributor entry point: Issue #" + issue.number(),
                        "\"" + issue.title() + "\" carries welcoming labels (" + String.join(", ", matched) + ").",
                        "itemType == ISSUE && state == OPEN && intersects(labels, GOOD_FIRST_LABELS) -> INFO",
                        evidenceOf("issueNumber", issue.number(), "matchedLabels", matched, "comments", issue.commentsCount(), "ageDays", issue.ageDays()),
                        issue.htmlUrl()
                ));
            }
        }

        // 4. Unanswered open PR conversation queue (explicitly conversation comments, NOT inline code reviews)
        List<WorkItemInput> silentPrs = openPrs.stream()
                .filter(pr -> !pr.draft() && pr.commentsCount() == 0 && pr.ageDays() >= 7)
                .toList();
        if (silentPrs.size() >= 2) {
            signals.add(new SignalOutput(
                    "REVIEW_BOTTLENECK",
                    silentPrs.size() >= 4 ? "ATTENTION" : "WATCH",
                    silentPrs.size() + " open pull requests have zero recorded conversation comments",
                    "Non-draft pull requests older than 7 days with no issue-level conversation comments may need reviewer attention. Inline code review comments are counted separately when fetched.",
                    "count(PR where !draft && state==OPEN && conversationComments==0 && ageDays>=7) >= 2 -> WATCH (>=4 ATTENTION)",
                    evidenceOf("silentPrNumbers", silentPrs.stream().map(WorkItemInput::number).toList(), "count", silentPrs.size(), "commentMetric", "ISSUE_CONVERSATION_COMMENTS"),
                    repoHtmlUrl + "/pulls"
            ));
        }

        // 5. Ownership concentration / bus factor
        if (totalCommitsAnalyzed >= 5 && !network.contributors().isEmpty()) {
            double topShare = network.ownership().topAuthorShare();
            String topAuthor = network.contributors().getFirst().login();
            if (topShare >= 0.60) {
                boolean severe = topShare >= 0.80;
                int pct = (int) Math.round(topShare * 100);
                signals.add(new SignalOutput(
                        "BUS_FACTOR",
                        severe ? "ATTENTION" : "WATCH",
                        "High commit concentration: " + topAuthor + " (" + pct + "%)",
                        "In the analyzed window of " + totalCommitsAnalyzed + " commits, " + topAuthor
                                + " authored " + pct + "% (bus factor to reach 50%: " + network.ownership().busFactor50() + ").",
                        "commitsAnalyzed >= 5 && topAuthorShare >= 0.60 -> WATCH (>=0.80 ATTENTION)",
                        evidenceOf("topAuthor", topAuthor, "topAuthorShare", topShare, "hhi", network.ownership().hhiConcentration(), "busFactor50", network.ownership().busFactor50(), "commitsAnalyzed", totalCommitsAnalyzed),
                        repoHtmlUrl + "/graphs/contributors"
                ));
            }
        }

        // 6. Documentation surface ratio
        int sourceFiles = districts.stream()
                .filter(d -> d.kind() == DistrictPathClassifier.DistrictKind.SOURCE)
                .mapToInt(DistrictGrouper.GroupedDistrict::fileCount).sum();
        int docFiles = districts.stream()
                .filter(d -> d.kind() == DistrictPathClassifier.DistrictKind.DOCS)
                .mapToInt(DistrictGrouper.GroupedDistrict::fileCount).sum();
        int testFiles = districts.stream()
                .filter(d -> d.kind() == DistrictPathClassifier.DistrictKind.TEST)
                .mapToInt(DistrictGrouper.GroupedDistrict::fileCount).sum();

        if (sourceFiles >= 15 && docFiles == 0) {
            signals.add(new SignalOutput(
                    "DOCS_GAP",
                    "WATCH",
                    "No dedicated docs directory detected",
                    "Repository has " + sourceFiles + " source files and no files under docs/doc/documentation directories.",
                    "sourceFiles >= 15 && docFiles == 0 -> WATCH",
                    evidenceOf("sourceFiles", sourceFiles, "docFiles", docFiles, "testFiles", testFiles),
                    repoHtmlUrl
            ));
        }

        // 7. Architectural coupling hub (from REAL parsed import edges, focusing on SOURCE modules)
        if (!importEdges.isEmpty()) {
            java.util.Set<String> sourceKeys = districts.stream()
                    .filter(d -> d.kind() == DistrictPathClassifier.DistrictKind.SOURCE)
                    .map(DistrictGrouper.GroupedDistrict::key)
                    .collect(java.util.stream.Collectors.toSet());
            Map<String, Integer> coupling = new LinkedHashMap<>();
            for (CartographicLayoutEngine.EdgeWeight e : importEdges) {
                if (sourceKeys.contains(e.source())) {
                    coupling.merge(e.source(), e.weight(), Integer::sum);
                }
                if (sourceKeys.contains(e.target())) {
                    coupling.merge(e.target(), e.weight(), Integer::sum);
                }
            }
            coupling.entrySet().stream()
                    .max(Map.Entry.comparingByValue())
                    .filter(e -> e.getValue() >= 4)
                    .ifPresent(top -> signals.add(new SignalOutput(
                            "CHURN_HOTSPOT",
                            "INFO",
                            "Central architectural hub: " + top.getKey(),
                            "Source district \"" + top.getKey() + "\" participates in " + top.getValue()
                                    + " parsed import relationships, making changes there ripple broadly.",
                            "max(sourceDistrict inbound + outbound import refs) >= 4 -> INFO",
                            evidenceOf("districtKey", top.getKey(), "totalImportWeight", top.getValue()),
                            repoHtmlUrl
                    )));
        }

        signals.sort(Comparator.comparingInt(s -> severityRank(s.severity())));
        return signals;
    }

    private Map<String, Object> evidenceOf(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put(String.valueOf(kv[i]), kv[i + 1]);
        }
        return m;
    }

    private int severityRank(String severity) {
        return switch (severity) {
            case "ATTENTION" -> 0;
            case "WATCH" -> 1;
            default -> 2;
        };
    }
}
