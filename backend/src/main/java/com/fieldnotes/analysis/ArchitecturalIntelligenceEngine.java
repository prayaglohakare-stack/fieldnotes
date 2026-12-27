package com.fieldnotes.analysis;

import java.time.Instant;
import java.util.*;

/**
 * Computes transparent, formula-backed architectural intelligence metrics from real
 * parsed import edges and commit-to-district attributions. Never invents data when
 * underlying commit-file details or tarball edges are absent.
 */
public class ArchitecturalIntelligenceEngine {

    public record CommitDistrictTouch(String authorKey, Instant committedAt, Set<String> districts) {
    }

    public record DistrictIntelligence(
            String districtKey,
            int inboundWeight,
            int outboundWeight,
            double centralityScore,
            int commitCount,
            int contributorCount,
            String dominantAuthor,
            double ownershipShare,
            int busFactor50,
            double hhiConcentration,
            double changeHotspotScore,
            String boundaryRole,
            Instant lastModifiedAt
    ) {
    }

    public record IntelligenceReport(
            Map<String, DistrictIntelligence> byDistrict,
            Map<String, String> formulas,
            List<Map<String, Object>> topHotspots,
            List<Map<String, Object>> crossModuleCoupling,
            Map<String, List<String>> boundaryGroups
    ) {
    }

    public IntelligenceReport analyze(
            List<DistrictGrouper.GroupedDistrict> districts,
            List<CartographicLayoutEngine.EdgeWeight> importEdges,
            List<CommitDistrictTouch> commitTouches
    ) {
        Map<String, Integer> inbound = new HashMap<>();
        Map<String, Integer> outbound = new HashMap<>();
        for (CartographicLayoutEngine.EdgeWeight e : importEdges) {
            outbound.merge(e.source(), e.weight(), Integer::sum);
            inbound.merge(e.target(), e.weight(), Integer::sum);
        }

        int maxSourceDegree = districts.stream()
                .filter(d -> d.kind() == DistrictPathClassifier.DistrictKind.SOURCE)
                .mapToInt(d -> inbound.getOrDefault(d.key(), 0) + outbound.getOrDefault(d.key(), 0))
                .max()
                .orElse(0);

        Map<String, Map<String, Integer>> authorsByDistrict = new HashMap<>();
        Map<String, Integer> commitsByDistrict = new HashMap<>();
        Map<String, Instant> lastModByDistrict = new HashMap<>();

        for (CommitDistrictTouch touch : commitTouches) {
            if (touch.districts() == null || touch.districts().isEmpty()) {
                continue;
            }
            for (String dk : touch.districts()) {
                commitsByDistrict.merge(dk, 1, Integer::sum);
                if (touch.authorKey() != null && !touch.authorKey().isBlank()) {
                    authorsByDistrict.computeIfAbsent(dk, k -> new LinkedHashMap<>())
                            .merge(touch.authorKey(), 1, Integer::sum);
                }
                if (touch.committedAt() != null) {
                    lastModByDistrict.merge(dk, touch.committedAt(), (a, b) -> a.isAfter(b) ? a : b);
                }
            }
        }

        Map<String, DistrictIntelligence> byDistrict = new LinkedHashMap<>();
        Map<String, List<String>> boundaryGroups = new LinkedHashMap<>();

        for (DistrictGrouper.GroupedDistrict d : districts) {
            int inW = inbound.getOrDefault(d.key(), 0);
            int outW = outbound.getOrDefault(d.key(), 0);
            double centrality = (d.kind() == DistrictPathClassifier.DistrictKind.SOURCE && maxSourceDegree > 0)
                    ? round3((double) (inW + outW) / maxSourceDegree)
                    : 0.0;

            int commits = commitsByDistrict.getOrDefault(d.key(), 0);
            Map<String, Integer> authorCounts = authorsByDistrict.getOrDefault(d.key(), Map.of());
            int contribCount = authorCounts.size();
            String dominantAuthor = null;
            double ownershipShare = 0.0;
            int busFactor = 0;
            double hhi = 0.0;

            if (commits > 0 && !authorCounts.isEmpty()) {
                List<Map.Entry<String, Integer>> sorted = authorCounts.entrySet().stream()
                        .sorted(Map.Entry.<String, Integer>comparingByValue().reversed().thenComparing(Map.Entry::getKey))
                        .toList();
                dominantAuthor = sorted.getFirst().getKey();
                int total = sorted.stream().mapToInt(Map.Entry::getValue).sum();
                ownershipShare = round3((double) sorted.getFirst().getValue() / total);
                int running = 0;
                for (Map.Entry<String, Integer> e : sorted) {
                    double s = (double) e.getValue() / total;
                    hhi += s * s;
                    if (running < total * 0.5) {
                        running += e.getValue();
                        busFactor++;
                    }
                }
                hhi = round3(hhi);
            }

            double hotspotScore = round3(Math.log1p(commits) * (1.0 + centrality));
            String role = classifyBoundaryRole(d.kind(), inW, outW, centrality);

            byDistrict.put(d.key(), new DistrictIntelligence(
                    d.key(), inW, outW, centrality, commits, contribCount,
                    dominantAuthor, ownershipShare, busFactor, hhi, hotspotScore,
                    role, lastModByDistrict.get(d.key())
            ));
            boundaryGroups.computeIfAbsent(role, k -> new ArrayList<>()).add(d.key());
        }

        List<Map<String, Object>> topHotspots = byDistrict.values().stream()
                .filter(d -> d.changeHotspotScore() > 0.0 || d.centralityScore() > 0.0)
                .sorted(Comparator.comparingDouble(DistrictIntelligence::changeHotspotScore).reversed()
                        .thenComparing(Comparator.comparingDouble(DistrictIntelligence::centralityScore).reversed()))
                .limit(8)
                .map(d -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("districtKey", d.districtKey());
                    m.put("boundaryRole", d.boundaryRole());
                    m.put("commitCount", d.commitCount());
                    m.put("centralityScore", d.centralityScore());
                    m.put("changeHotspotScore", d.changeHotspotScore());
                    m.put("dominantAuthor", d.dominantAuthor());
                    m.put("busFactor50", d.busFactor50());
                    return m;
                })
                .toList();

        List<Map<String, Object>> coupling = importEdges.stream()
                .sorted(Comparator.comparingInt(CartographicLayoutEngine.EdgeWeight::weight).reversed())
                .limit(12)
                .map(e -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("source", e.source());
                    m.put("target", e.target());
                    m.put("weight", e.weight());
                    m.put("sourceRole", byDistrict.containsKey(e.source()) ? byDistrict.get(e.source()).boundaryRole() : "UNKNOWN");
                    m.put("targetRole", byDistrict.containsKey(e.target()) ? byDistrict.get(e.target()).boundaryRole() : "UNKNOWN");
                    return m;
                })
                .toList();

        Map<String, String> formulas = new LinkedHashMap<>();
        formulas.put("centralityScore", "(inboundWeight + outboundWeight) / maxSourceDegree  [SOURCE districts only, range 0..1]");
        formulas.put("ownershipShare", "dominantAuthorCommitsInDistrict / totalAttributedCommitsInDistrict");
        formulas.put("hhiConcentration", "sum((authorDistrictCommits / totalDistrictCommits)^2)  [1.0 = single author]");
        formulas.put("busFactor50", "minimum authors needed to reach >= 50% of attributed commits touching district");
        formulas.put("changeHotspotScore", "ln(1 + districtCommitCount) * (1 + centralityScore)");
        formulas.put("boundaryRole", "FOUNDATION (in>=1 && in>=1.5*out), ADAPTER (out>=1 && out>=1.5*in), HUB (in>=2 && out>=2 && centrality>=0.6), ISOLATED (in=out=0), LEAF (other SOURCE), TEST_HARNESS, NON_CODE");

        return new IntelligenceReport(byDistrict, formulas, topHotspots, coupling, boundaryGroups);
    }

    private String classifyBoundaryRole(DistrictPathClassifier.DistrictKind kind, int inW, int outW, double centrality) {
        if (kind == DistrictPathClassifier.DistrictKind.TEST) {
            return "TEST_HARNESS";
        }
        if (kind != DistrictPathClassifier.DistrictKind.SOURCE) {
            return "NON_CODE";
        }
        if (inW == 0 && outW == 0) {
            return "ISOLATED";
        }
        if (inW >= 2 && outW >= 2 && centrality >= 0.6) {
            return "HUB";
        }
        if (inW >= 1 && inW >= outW * 1.5) {
            return "FOUNDATION";
        }
        if (outW >= 1 && outW >= inW * 1.5) {
            return "ADAPTER";
        }
        return "LEAF";
    }

    private double round3(double v) {
        return Math.round(v * 1000.0) / 1000.0;
    }
}
