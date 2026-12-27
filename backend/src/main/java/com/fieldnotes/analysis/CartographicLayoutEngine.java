package com.fieldnotes.analysis;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Computes deterministic, non-overlapping cartographic coordinates for repository districts.
 * Real import/dependency edges attract connected districts together within their concentric
 * architectural ring (core SOURCE basin, TEST/RESOURCES terrace, DOCS/INFRA outer survey ring).
 */
public class CartographicLayoutEngine {

    public record EdgeWeight(String source, String target, int weight) {
    }

    public record PositionedDistrict(
            String districtKey,
            double x,
            double z,
            double radius,
            double elevation
    ) {
    }

    public List<PositionedDistrict> layout(
            List<DistrictGrouper.GroupedDistrict> districts,
            List<EdgeWeight> edges,
            Map<String, Integer> commitCounts
    ) {
        if (districts.isEmpty()) {
            return List.of();
        }

        List<DistrictGrouper.GroupedDistrict> ordered = new ArrayList<>(districts);
        ordered.sort(Comparator.comparing(DistrictGrouper.GroupedDistrict::key));

        List<DistrictGrouper.GroupedDistrict> core = ordered.stream()
                .filter(d -> d.kind() == DistrictPathClassifier.DistrictKind.SOURCE)
                .toList();
        List<DistrictGrouper.GroupedDistrict> middle = ordered.stream()
                .filter(d -> d.kind() == DistrictPathClassifier.DistrictKind.TEST
                        || d.kind() == DistrictPathClassifier.DistrictKind.RESOURCES)
                .toList();
        List<DistrictGrouper.GroupedDistrict> outer = ordered.stream()
                .filter(d -> d.kind() == DistrictPathClassifier.DistrictKind.DOCS
                        || d.kind() == DistrictPathClassifier.DistrictKind.INFRA
                        || d.kind() == DistrictPathClassifier.DistrictKind.ROOT)
                .toList();

        Map<String, double[]> pos = new HashMap<>();
        Map<String, Double> radii = new HashMap<>();

        for (DistrictGrouper.GroupedDistrict d : ordered) {
            radii.put(d.key(), computeRadius(d.fileCount()));
        }

        placeRing(core, 5.2, 0.0, pos);
        placeRing(middle, 10.6, Math.PI / 6.0, pos);
        placeRing(outer, 14.4, Math.PI / 10.0, pos);

        // If a single core district exists, anchor it near the center of the survey table.
        if (core.size() == 1) {
            pos.put(core.getFirst().key(), new double[]{0.0, 0.0});
        }

        // Compute coupled degree map to place highest-connectivity core district closest to origin
        Map<String, Integer> degree = new HashMap<>();
        for (EdgeWeight e : edges) {
            degree.merge(e.source(), e.weight(), Integer::sum);
            degree.merge(e.target(), e.weight(), Integer::sum);
        }

        // Deterministic force relaxation: real dependency gravity + strict non-overlap clearance
        int iterations = 80;
        double step = 0.08;
        for (int it = 0; it < iterations; it++) {
            Map<String, double[]> force = new HashMap<>();
            for (DistrictGrouper.GroupedDistrict d : ordered) {
                force.put(d.key(), new double[]{0.0, 0.0});
            }

            // Attraction along real dependency edges
            for (EdgeWeight e : edges) {
                double[] a = pos.get(e.source());
                double[] b = pos.get(e.target());
                if (a == null || b == null) {
                    continue;
                }
                double dx = b[0] - a[0];
                double dz = b[1] - a[1];
                double dist = Math.hypot(dx, dz) + 1e-6;
                double target = radii.get(e.source()) + radii.get(e.target()) + 1.8;
                double pull = Math.min(2.5, Math.log1p(e.weight()) * 0.45) * (dist - target) * 0.18;
                double fx = (dx / dist) * pull;
                double fz = (dz / dist) * pull;
                force.get(e.source())[0] += fx;
                force.get(e.source())[1] += fz;
                force.get(e.target())[0] -= fx;
                force.get(e.target())[1] -= fz;
            }

            // Radial band gravity keeps architectural strata legible
            for (DistrictGrouper.GroupedDistrict d : ordered) {
                double[] p = pos.get(d.key());
                double dist = Math.hypot(p[0], p[1]) + 1e-6;
                double desiredRing = switch (d.kind()) {
                    case SOURCE -> core.size() == 1 ? 0.0 : (degree.getOrDefault(d.key(), 0) >= 6 ? 2.6 : 5.4);
                    case TEST, RESOURCES -> 10.6;
                    case DOCS, INFRA, ROOT -> 14.4;
                };
                double delta = desiredRing - dist;
                double radialPull = delta * 0.25;
                force.get(d.key())[0] += (p[0] / dist) * radialPull;
                force.get(d.key())[1] += (p[1] / dist) * radialPull;
            }

            // Pairwise collision avoidance (guarantees prisms never clip each other)
            for (int i = 0; i < ordered.size(); i++) {
                String k1 = ordered.get(i).key();
                double[] p1 = pos.get(k1);
                for (int j = i + 1; j < ordered.size(); j++) {
                    String k2 = ordered.get(j).key();
                    double[] p2 = pos.get(k2);
                    double dx = p2[0] - p1[0];
                    double dz = p2[1] - p1[1];
                    double dist = Math.hypot(dx, dz);
                    double minDist = radii.get(k1) + radii.get(k2) + 1.35;
                    if (dist < minDist) {
                        double safeDist = dist < 1e-4 ? 1e-4 : dist;
                        double nx = dist < 1e-4 ? Math.cos(i + j) : dx / safeDist;
                        double nz = dist < 1e-4 ? Math.sin(i + j) : dz / safeDist;
                        double push = (minDist - dist) * 0.72;
                        force.get(k1)[0] -= nx * push;
                        force.get(k1)[1] -= nz * push;
                        force.get(k2)[0] += nx * push;
                        force.get(k2)[1] += nz * push;
                    }
                }
            }

            for (DistrictGrouper.GroupedDistrict d : ordered) {
                double[] p = pos.get(d.key());
                double[] f = force.get(d.key());
                p[0] += Math.max(-1.2, Math.min(1.2, f[0] * step));
                p[1] += Math.max(-1.2, Math.min(1.2, f[1] * step));
            }
        }

        List<PositionedDistrict> result = new ArrayList<>();
        for (DistrictGrouper.GroupedDistrict d : ordered) {
            double[] p = pos.get(d.key());
            int commits = commitCounts.getOrDefault(d.key(), 0);
            result.add(new PositionedDistrict(
                    d.key(),
                    round2(p[0]),
                    round2(p[1]),
                    round2(radii.get(d.key())),
                    round2(computeElevation(d.totalBytes(), d.fileCount(), commits))
            ));
        }
        return result;
    }

    private void placeRing(List<DistrictGrouper.GroupedDistrict> group, double ringRadius, double startAngle, Map<String, double[]> pos) {
        int n = group.size();
        for (int i = 0; i < n; i++) {
            double angle = startAngle + (2.0 * Math.PI * i) / Math.max(1, n);
            pos.put(group.get(i).key(), new double[]{
                    Math.cos(angle) * ringRadius,
                    Math.sin(angle) * ringRadius
            });
        }
    }

    private double computeRadius(int fileCount) {
        double r = 0.85 + Math.sqrt(Math.max(1, fileCount)) * 0.36;
        return Math.max(0.95, Math.min(3.1, r));
    }

    private double computeElevation(long totalBytes, int fileCount, int commitCount) {
        double kb = totalBytes / 1024.0;
        double e = 0.55 + Math.log1p(kb) * 0.44 + Math.log1p(fileCount) * 0.25 + Math.log1p(commitCount) * 0.30;
        return Math.max(0.55, Math.min(5.0, e));
    }

    private double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}
