package com.fieldnotes.analysis;

import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.temporal.WeekFields;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

public class TimelineAggregator {

    public record CommitPoint(String sha, String authorKey, Instant committedAt, String messageSummary) {
    }

    public record TimelineBucket(
            String bucketKey,
            Instant startAt,
            int commitCount,
            int uniqueAuthors,
            int cumulativeCommits,
            List<String> sampleShas
    ) {
    }

    public List<TimelineBucket> aggregate(List<CommitPoint> commits, String granularity) {
        if (commits == null || commits.isEmpty()) {
            return List.of();
        }
        boolean weekly = "week".equalsIgnoreCase(granularity);
        List<CommitPoint> sorted = commits.stream()
                .sorted(Comparator.comparing(CommitPoint::committedAt))
                .toList();

        Map<String, List<CommitPoint>> grouped = new TreeMap<>();
        Map<String, Instant> bucketStart = new HashMap<>();

        if (weekly) {
            WeekFields wf = WeekFields.ISO;
            LocalDate first = sorted.getFirst().committedAt().atZone(ZoneOffset.UTC).toLocalDate()
                    .with(wf.dayOfWeek(), 1);
            LocalDate last = sorted.getLast().committedAt().atZone(ZoneOffset.UTC).toLocalDate()
                    .with(wf.dayOfWeek(), 1);
            for (LocalDate d = first; !d.isAfter(last); d = d.plusWeeks(1)) {
                String key = String.format(Locale.ROOT, "%d-W%02d", d.get(wf.weekBasedYear()), d.get(wf.weekOfWeekBasedYear()));
                grouped.putIfAbsent(key, new ArrayList<>());
                bucketStart.putIfAbsent(key, d.atStartOfDay(ZoneOffset.UTC).toInstant());
            }
            for (CommitPoint c : sorted) {
                LocalDate d = c.committedAt().atZone(ZoneOffset.UTC).toLocalDate().with(wf.dayOfWeek(), 1);
                String key = String.format(Locale.ROOT, "%d-W%02d", d.get(wf.weekBasedYear()), d.get(wf.weekOfWeekBasedYear()));
                grouped.computeIfAbsent(key, k -> new ArrayList<>()).add(c);
                bucketStart.putIfAbsent(key, d.atStartOfDay(ZoneOffset.UTC).toInstant());
            }
        } else {
            YearMonth first = YearMonth.from(sorted.getFirst().committedAt().atZone(ZoneOffset.UTC));
            YearMonth last = YearMonth.from(sorted.getLast().committedAt().atZone(ZoneOffset.UTC));
            for (YearMonth ym = first; !ym.isAfter(last); ym = ym.plusMonths(1)) {
                String key = ym.toString();
                grouped.putIfAbsent(key, new ArrayList<>());
                bucketStart.putIfAbsent(key, ym.atDay(1).atStartOfDay(ZoneOffset.UTC).toInstant());
            }
            for (CommitPoint c : sorted) {
                YearMonth ym = YearMonth.from(c.committedAt().atZone(ZoneOffset.UTC));
                String key = ym.toString();
                grouped.computeIfAbsent(key, k -> new ArrayList<>()).add(c);
                bucketStart.putIfAbsent(key, ym.atDay(1).atStartOfDay(ZoneOffset.UTC).toInstant());
            }
        }

        List<TimelineBucket> result = new ArrayList<>();
        int cumulative = 0;
        for (Map.Entry<String, List<CommitPoint>> e : grouped.entrySet()) {
            List<CommitPoint> list = e.getValue();
            cumulative += list.size();
            Set<String> authors = new HashSet<>();
            for (CommitPoint c : list) {
                if (c.authorKey() != null && !c.authorKey().isBlank()) {
                    authors.add(c.authorKey());
                }
            }
            List<String> shas = list.stream().limit(5).map(CommitPoint::sha).toList();
            result.add(new TimelineBucket(
                    e.getKey(),
                    bucketStart.get(e.getKey()),
                    list.size(),
                    authors.size(),
                    cumulative,
                    shas
            ));
        }
        return result;
    }
}
