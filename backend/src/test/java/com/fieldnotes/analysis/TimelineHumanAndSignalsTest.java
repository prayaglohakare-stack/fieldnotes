package com.fieldnotes.analysis;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class TimelineHumanAndSignalsTest {

    @Test
    void timelineFillsQuietMonthsAndTracksCumulativeCommits() {
        TimelineAggregator aggregator = new TimelineAggregator();
        List<TimelineAggregator.TimelineBucket> buckets = aggregator.aggregate(List.of(
                new TimelineAggregator.CommitPoint("sha1", "alice", Instant.parse("2026-01-10T10:00:00Z"), "init"),
                new TimelineAggregator.CommitPoint("sha2", "bob", Instant.parse("2026-01-20T10:00:00Z"), "feat"),
                new TimelineAggregator.CommitPoint("sha3", "alice", Instant.parse("2026-03-05T10:00:00Z"), "fix")
        ), "month");

        assertThat(buckets).extracting(TimelineAggregator.TimelineBucket::bucketKey)
                .containsExactly("2026-01", "2026-02", "2026-03");
        assertThat(buckets.get(0).commitCount()).isEqualTo(2);
        assertThat(buckets.get(0).uniqueAuthors()).isEqualTo(2);
        assertThat(buckets.get(1).commitCount()).isZero();
        assertThat(buckets.get(1).cumulativeCommits()).isEqualTo(2);
        assertThat(buckets.get(2).cumulativeCommits()).isEqualTo(3);
    }

    @Test
    void humanNetworkComputesBusFactorAndSharedMonthEdges() {
        ContributorNetworkBuilder builder = new ContributorNetworkBuilder();
        ContributorNetworkBuilder.NetworkResult result = builder.build(
                List.of(
                        new ContributorNetworkBuilder.GhContributorInput("alice", "https://avatar/a", "https://gh/a", 8),
                        new ContributorNetworkBuilder.GhContributorInput("bob", "https://avatar/b", "https://gh/b", 2)
                ),
                List.of(
                        new ContributorNetworkBuilder.CommitAuthorRecord("alice", "Alice", null, Instant.parse("2026-01-05T00:00:00Z"), List.of()),
                        new ContributorNetworkBuilder.CommitAuthorRecord("alice", "Alice", null, Instant.parse("2026-01-12T00:00:00Z"), List.of()),
                        new ContributorNetworkBuilder.CommitAuthorRecord("alice", "Alice", null, Instant.parse("2026-02-01T00:00:00Z"), List.of()),
                        new ContributorNetworkBuilder.CommitAuthorRecord("bob", "Bob", null, Instant.parse("2026-02-14T00:00:00Z"), List.of())
                )
        );

        assertThat(result.ownership().edgeBasis()).isEqualTo("SHARED_ACTIVE_MONTH");
        assertThat(result.ownership().topAuthorShare()).isEqualTo(0.75);
        assertThat(result.ownership().busFactor50()).isEqualTo(1);
        assertThat(result.edges()).hasSize(1);
        assertThat(result.edges().getFirst().sharedContext()).containsExactly("2026-02");
    }

    @Test
    void unfinishedBusinessEvaluatorEmitsExplainableRuleAndEvidence() {
        UnfinishedBusinessEvaluator evaluator = new UnfinishedBusinessEvaluator();
        List<UnfinishedBusinessEvaluator.SignalOutput> signals = evaluator.evaluate(
                "https://github.com/jenkinsci/harbor-plugin",
                List.of(
                        new UnfinishedBusinessEvaluator.WorkItemInput(12, "PR", "OPEN", "Add Trivy retry", "https://gh/pr/12", "dev", List.of(), 0, false, Instant.parse("2025-10-01T00:00:00Z"), Instant.parse("2025-10-02T00:00:00Z"), 120, 119),
                        new UnfinishedBusinessEvaluator.WorkItemInput(15, "ISSUE", "OPEN", "Document webhook", "https://gh/i/15", "user", List.of("good first issue"), 1, false, Instant.parse("2026-11-01T00:00:00Z"), Instant.parse("2026-11-10T00:00:00Z"), 30, 20)
                ),
                List.of(
                        new DistrictGrouper.GroupedDistrict("harbor/client", "Client", "src/main", DistrictPathClassifier.DistrictKind.SOURCE, 19, 40_000, "Java", Map.of("Java", 19), List.of(), "verdigris")
                ),
                List.of(new CartographicLayoutEngine.EdgeWeight("harbor/service", "harbor/client", 7)),
                new ContributorNetworkBuilder.NetworkResult(
                        List.of(new ContributorNetworkBuilder.BuiltContributor("alice", "Alice", null, null, 8, 8, null, null, null, Map.of(), Map.of())),
                        List.of(),
                        new ContributorNetworkBuilder.OwnershipSummary(0.85, 0.72, 1, "SHARED_ACTIVE_MONTH", "ANALYZED_COMMIT_WINDOW", 10, 0)
                ),
                10
        );

        assertThat(signals).extracting(UnfinishedBusinessEvaluator.SignalOutput::category)
                .contains("STALE_PR", "GOOD_FIRST_OPPORTUNITY", "BUS_FACTOR", "DOCS_GAP", "CHURN_HOTSPOT");
        assertThat(signals).allSatisfy(s -> {
            assertThat(s.heuristicRule()).isNotBlank();
            assertThat(s.evidence()).isNotEmpty();
        });
    }
}
