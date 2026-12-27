package com.fieldnotes.analysis;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class DistrictAndLayoutTest {

    @Test
    void groupsHarborPluginPathsIntoSemanticDistricts() {
        DistrictGrouper grouper = new DistrictGrouper();
        List<DistrictGrouper.GroupedDistrict> grouped = grouper.group(List.of(
                new DistrictGrouper.TreeBlob("src/main/java/io/jenkins/plugins/harbor/client/HarborClient.java", 4000),
                new DistrictGrouper.TreeBlob("src/main/java/io/jenkins/plugins/harbor/client/HarborClientImpl.java", 8000),
                new DistrictGrouper.TreeBlob("src/main/java/io/jenkins/plugins/harbor/service/ScanService.java", 5000),
                new DistrictGrouper.TreeBlob("src/test/java/io/jenkins/plugins/harbor/ScanServiceTest.java", 2000),
                new DistrictGrouper.TreeBlob("docs/ARCHITECTURE.md", 1200)
        ));

        assertThat(grouped).extracting(DistrictGrouper.GroupedDistrict::key)
                .containsExactlyInAnyOrder("harbor/client", "harbor/service", "src/test", "docs");

        DistrictGrouper.GroupedDistrict client = grouped.stream()
                .filter(d -> d.key().equals("harbor/client")).findFirst().orElseThrow();
        assertThat(client.fileCount()).isEqualTo(2);
        assertThat(client.totalBytes()).isEqualTo(12_000L);
        assertThat(client.primaryLanguage()).isEqualTo("Java");
        assertThat(client.kind()).isEqualTo(DistrictPathClassifier.DistrictKind.SOURCE);
    }

    @Test
    void producesDeterministicNonOverlappingCartographicCoordinates() {
        DistrictGrouper grouper = new DistrictGrouper();
        List<DistrictGrouper.GroupedDistrict> districts = grouper.group(List.of(
                new DistrictGrouper.TreeBlob("src/main/java/io/jenkins/plugins/harbor/client/A.java", 10_000),
                new DistrictGrouper.TreeBlob("src/main/java/io/jenkins/plugins/harbor/service/B.java", 8_000),
                new DistrictGrouper.TreeBlob("src/main/java/io/jenkins/plugins/harbor/action/C.java", 6_000),
                new DistrictGrouper.TreeBlob("src/test/java/io/jenkins/plugins/harbor/T.java", 4_000),
                new DistrictGrouper.TreeBlob("docs/README.md", 2_000)
        ));

        CartographicLayoutEngine engine = new CartographicLayoutEngine();
        List<CartographicLayoutEngine.EdgeWeight> edges = List.of(
                new CartographicLayoutEngine.EdgeWeight("harbor/service", "harbor/client", 5),
                new CartographicLayoutEngine.EdgeWeight("harbor/action", "harbor/service", 3)
        );

        List<CartographicLayoutEngine.PositionedDistrict> run1 = engine.layout(districts, edges, Map.of());
        List<CartographicLayoutEngine.PositionedDistrict> run2 = engine.layout(districts, edges, Map.of());

        assertThat(run1).isEqualTo(run2);
        for (int i = 0; i < run1.size(); i++) {
            for (int j = i + 1; j < run1.size(); j++) {
                CartographicLayoutEngine.PositionedDistrict a = run1.get(i);
                CartographicLayoutEngine.PositionedDistrict b = run1.get(j);
                double dist = Math.hypot(a.x() - b.x(), a.z() - b.z());
                assertThat(dist).isGreaterThan(a.radius() + b.radius());
            }
        }
    }
}
