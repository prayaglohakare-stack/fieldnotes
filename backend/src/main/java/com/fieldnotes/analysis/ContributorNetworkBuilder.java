package com.fieldnotes.analysis;

import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Computes contributor activity, STRICTLY windowed ownership concentration
 * (never mixing analyzed commit counts with GitHub lifetime contribution counts),
 * and collaboration edges grounded in shared districts (when commit-detail files
 * exist) or shared active months (when list-only commits are available).
 */
public class ContributorNetworkBuilder {

    public record GhContributorInput(String login, String avatarUrl, String htmlUrl, int contributions) {
    }

    public record CommitAuthorRecord(
            String authorKey,
            String displayName,
            String avatarUrl,
            Instant committedAt,
            List<String> districtKeys
    ) {
    }

    public record BuiltContributor(
            String login,
            String displayName,
            String avatarUrl,
            String htmlUrl,
            int commitCount,
            int githubContributions,
            Instant firstCommitAt,
            Instant lastCommitAt,
            String primaryDistrictKey,
            Map<String, Integer> districtBreakdown,
            Map<String, Integer> monthlyActivity
    ) {
    }

    public record BuiltEdge(String sourceLogin, String targetLogin, int weight, List<String> sharedContext) {
    }

    public record OwnershipSummary(
            double topAuthorShare,
            double hhiConcentration,
            int busFactor50,
            String edgeBasis,
            String ownershipBasis,
            int commitsInWindow,
            int commitsWithDistricts
    ) {
    }

    public record NetworkResult(
            List<BuiltContributor> contributors,
            List<BuiltEdge> edges,
            OwnershipSummary ownership
    ) {
    }

    public NetworkResult build(List<GhContributorInput> ghContributors, List<CommitAuthorRecord> commits) {
        Map<String, GhContributorInput> ghByLogin = new HashMap<>();
        for (GhContributorInput c : ghContributors) {
            if (c.login() != null && !c.login().isBlank()) {
                ghByLogin.put(c.login(), c);
            }
        }

        Map<String, Integer> commitCountMap = new HashMap<>();
        Map<String, String> displayNameMap = new HashMap<>();
        Map<String, String> avatarMap = new HashMap<>();
        Map<String, Instant> firstMap = new HashMap<>();
        Map<String, Instant> lastMap = new HashMap<>();
        Map<String, Map<String, Integer>> districtMap = new HashMap<>();
        Map<String, Map<String, Integer>> monthMap = new HashMap<>();

        int commitsWithDistricts = 0;
        int validWindowCommits = 0;

        for (CommitAuthorRecord rec : commits) {
            String key = rec.authorKey();
            if (key == null || key.isBlank()) {
                continue;
            }
            validWindowCommits++;
            commitCountMap.merge(key, 1, Integer::sum);
            displayNameMap.putIfAbsent(key, rec.displayName() != null ? rec.displayName() : key);
            if (rec.avatarUrl() != null && !rec.avatarUrl().isBlank()) {
                avatarMap.putIfAbsent(key, rec.avatarUrl());
            }
            if (rec.committedAt() != null) {
                firstMap.merge(key, rec.committedAt(), (a, b) -> a.isBefore(b) ? a : b);
                lastMap.merge(key, rec.committedAt(), (a, b) -> a.isAfter(b) ? a : b);
                String ym = YearMonth.from(rec.committedAt().atZone(ZoneOffset.UTC)).toString();
                monthMap.computeIfAbsent(key, k -> new TreeMap<>()).merge(ym, 1, Integer::sum);
            }

            if (rec.districtKeys() != null && !rec.districtKeys().isEmpty()) {
                commitsWithDistricts++;
                for (String dk : new LinkedHashMap<String, Boolean>() {{
                    rec.districtKeys().forEach(d -> put(d, Boolean.TRUE));
                }}.keySet()) {
                    districtMap.computeIfAbsent(key, k -> new LinkedHashMap<>()).merge(dk, 1, Integer::sum);
                }
            }
        }

        boolean hasDistrictData = commitsWithDistricts > 0;

        Set<String> allLogins = new HashSet<>(ghByLogin.keySet());
        allLogins.addAll(commitCountMap.keySet());

        List<BuiltContributor> contributors = new ArrayList<>();
        for (String login : allLogins) {
            GhContributorInput gh = ghByLogin.get(login);
            Map<String, Integer> distBreakdown = districtMap.getOrDefault(login, Map.of());
            String primaryDistrict = distBreakdown.entrySet().stream()
                    .max(Map.Entry.<String, Integer>comparingByValue().thenComparing(Map.Entry::getKey))
                    .map(Map.Entry::getKey)
                    .orElse(null);

            contributors.add(new BuiltContributor(
                    login,
                    displayNameMap.getOrDefault(login, login),
                    gh != null ? gh.avatarUrl() : avatarMap.get(login),
                    gh != null ? gh.htmlUrl() : null,
                    commitCountMap.getOrDefault(login, 0),
                    gh != null ? gh.contributions() : 0,
                    firstMap.get(login),
                    lastMap.get(login),
                    primaryDistrict,
                    distBreakdown,
                    monthMap.getOrDefault(login, Map.of())
            ));
        }

        contributors.sort(Comparator
                .comparingInt(BuiltContributor::commitCount).reversed()
                .thenComparing(Comparator.comparingInt(BuiltContributor::githubContributions).reversed())
                .thenComparing(BuiltContributor::login));

        String edgeBasis = hasDistrictData ? "SHARED_DISTRICT" : "SHARED_ACTIVE_MONTH";
        List<BuiltEdge> edges = new ArrayList<>();
        for (int i = 0; i < contributors.size(); i++) {
            BuiltContributor a = contributors.get(i);
            for (int j = i + 1; j < contributors.size(); j++) {
                BuiltContributor b = contributors.get(j);
                List<String> shared;
                if (hasDistrictData) {
                    shared = a.districtBreakdown().keySet().stream()
                            .filter(b.districtBreakdown()::containsKey)
                            .sorted()
                            .toList();
                } else {
                    shared = a.monthlyActivity().keySet().stream()
                            .filter(b.monthlyActivity()::containsKey)
                            .sorted()
                            .toList();
                }
                if (!shared.isEmpty()) {
                    edges.add(new BuiltEdge(a.login(), b.login(), shared.size(), shared));
                }
            }
        }
        edges.sort(Comparator.comparingInt(BuiltEdge::weight).reversed());

        // STRICTLY use analyzed windowed commitCount (NEVER fall back to lifetime githubContributions)
        List<Integer> windowCounts = contributors.stream()
                .map(BuiltContributor::commitCount)
                .filter(v -> v > 0)
                .sorted(Comparator.reverseOrder())
                .toList();

        int total = windowCounts.stream().mapToInt(Integer::intValue).sum();
        double topShare = total == 0 ? 0.0 : (double) windowCounts.getFirst() / total;
        double hhi = 0.0;
        int busFactor = 0;
        int running = 0;
        for (int c : windowCounts) {
            double share = (double) c / total;
            hhi += share * share;
            if (running < total * 0.5) {
                running += c;
                busFactor++;
            }
        }

        String ownershipBasis = total > 0 ? "ANALYZED_COMMIT_WINDOW" : "NO_WINDOW_COMMITS";
        return new NetworkResult(
                contributors,
                edges,
                new OwnershipSummary(
                        round3(topShare),
                        round3(hhi),
                        busFactor,
                        edgeBasis,
                        ownershipBasis,
                        validWindowCommits,
                        commitsWithDistricts
                )
        );
    }

    private double round3(double v) {
        return Math.round(v * 1000.0) / 1000.0;
    }
}
