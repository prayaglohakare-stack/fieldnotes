package com.fieldnotes.v2;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fieldnotes.analysis.EvidenceModel;
import com.fieldnotes.analysis.SnapshotDiffEngine;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPOutputStream;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class V2EvidenceAndTimeMachineTest {

    private static HttpServer mockGitHub;
    private static String mockBaseUrl;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @BeforeAll
    static void startMockGitHub() throws IOException {
        mockGitHub = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        mockBaseUrl = "http://127.0.0.1:" + mockGitHub.getAddress().getPort();

        byte[] tarV1 = buildTar(Map.of(
                "repo-v1/src/core/Legacy.java", "package core;\nclass Legacy {}\n"
        ));
        byte[] tarV2 = buildTar(Map.of(
                "repo-v2/src/core/Modern.java", "package core;\nclass Modern {}\n",
                "repo-v2/src/api/Handler.java", "package api;\nimport core.Modern;\nclass Handler {}\n"
        ));

        mockGitHub.createContext("/repos/acme/atlas-demo", exchange -> {
            String path = exchange.getRequestURI().getPath();
            String query = exchange.getRequestURI().getRawQuery();
            exchange.getResponseHeaders().add("X-RateLimit-Limit", "60");
            exchange.getResponseHeaders().add("X-RateLimit-Remaining", "48");
            exchange.getResponseHeaders().add("X-RateLimit-Reset", "1900000000");

            if (path.endsWith("/tarball/1111111111111111111111111111111111111111")) {
                exchange.getResponseHeaders().add("Content-Type", "application/gzip");
                exchange.sendResponseHeaders(200, tarV1.length);
                exchange.getResponseBody().write(tarV1);
            } else if (path.endsWith("/tarball/2222222222222222222222222222222222222222")) {
                exchange.getResponseHeaders().add("Content-Type", "application/gzip");
                exchange.sendResponseHeaders(200, tarV2.length);
                exchange.getResponseBody().write(tarV2);
            } else if (path.endsWith("/tags")) {
                writeJson(exchange, """
                        [
                          {"name":"v1.0.0","commit":{"sha":"1111111111111111111111111111111111111111"}},
                          {"name":"v2.0.0","commit":{"sha":"2222222222222222222222222222222222222222"}}
                        ]
                        """);
            } else if (path.endsWith("/commits/v1.0.0") || path.endsWith("/commits/1111111111111111111111111111111111111111")) {
                writeJson(exchange, "{\"sha\":\"1111111111111111111111111111111111111111\",\"commit\":{\"author\":{\"date\":\"2026-01-01T00:00:00Z\"}}}");
            } else if (path.endsWith("/commits/v2.0.0") || path.endsWith("/commits/2222222222222222222222222222222222222222")) {
                writeJson(exchange, "{\"sha\":\"2222222222222222222222222222222222222222\",\"commit\":{\"author\":{\"date\":\"2026-06-01T00:00:00Z\"}}}");
            } else if (path.endsWith("/commits/missing-ref")) {
                exchange.sendResponseHeaders(404, 2);
                exchange.getResponseBody().write("{}".getBytes(StandardCharsets.UTF_8));
            } else if (path.contains("/git/trees/1111111111111111111111111111111111111111")) {
                writeJson(exchange, """
                        {
                          "sha": "1111111111111111111111111111111111111111",
                          "truncated": false,
                          "tree": [
                            {"path":"src/core/Legacy.java","type":"blob","size":100,"sha":"blob-same"},
                            {"path":"src/old/Readme.md","type":"blob","size":80,"sha":"blob-old"}
                          ]
                        }
                        """);
            } else if (path.contains("/git/trees/2222222222222222222222222222222222222222") || path.contains("/git/trees/main")) {
                writeJson(exchange, """
                        {
                          "sha": "2222222222222222222222222222222222222222",
                          "truncated": false,
                          "tree": [
                            {"path":"src/core/Modern.java","type":"blob","size":100,"sha":"blob-same"},
                            {"path":"src/api/Handler.java","type":"blob","size":220,"sha":"blob-new"}
                          ]
                        }
                        """);
            } else if (path.contains("/compare/")) {
                writeJson(exchange, """
                        {
                          "total_commits": 4,
                          "commits": [
                            {"author":{"login":"alice"},"commit":{"author":{"name":"Alice"}}},
                            {"author":{"login":"bob"},"commit":{"author":{"name":"Bob"}}},
                            {"author":{"login":"alice"},"commit":{"author":{"name":"Alice"}}}
                          ]
                        }
                        """);
            } else if (path.endsWith("/languages")) {
                writeJson(exchange, "{\"Java\":320}");
            } else if (path.endsWith("/contributors")) {
                writeJson(exchange, "[{\"login\":\"alice\",\"contributions\":3}]");
            } else if (path.endsWith("/commits")) {
                if (query != null && query.contains("page=2")) {
                    writeJson(exchange, "[]");
                } else {
                    writeJson(exchange, "[{\"sha\":\"2222222222222222222222222222222222222222\",\"author\":{\"login\":\"alice\"},\"commit\":{\"author\":{\"name\":\"Alice\",\"date\":\"2026-06-01T00:00:00Z\"},\"message\":\"v2\"}}]");
                }
            } else if (path.endsWith("/issues") || path.endsWith("/pulls") || path.endsWith("/releases")) {
                writeJson(exchange, "[]");
            } else {
                writeJson(exchange, """
                        {"owner":{"login":"acme"},"name":"atlas-demo","full_name":"acme/atlas-demo","html_url":"https://github.com/acme/atlas-demo","default_branch":"main","language":"Java","stargazers_count":3,"forks_count":1,"open_issues_count":0,"size":10}
                        """);
            }
            exchange.close();
        });
        mockGitHub.start();
    }

    @AfterAll
    static void stopMockGitHub() {
        mockGitHub.stop(0);
    }

    @DynamicPropertySource
    static void registerProps(DynamicPropertyRegistry registry) {
        registry.add("fieldnotes.github.api-base-url", () -> mockBaseUrl);
    }

    @Test
    void evidenceModelFlagsLowCoverageHonestly() {
        List<EvidenceModel.EvidenceRecord> recs = EvidenceModel.buildForSnapshot(
                187, true, 109, 4, 190, false, 12, 0,
                "SHARED_DISTRICT", "PULLS_AND_ISSUES_ENDPOINTS", "2023-09-08 to 2026-12-26"
        );
        EvidenceModel.EvidenceRecord ownership = recs.stream()
                .filter(r -> r.metricKey().equals("district_ownership"))
                .findFirst().orElseThrow();
        assertThat(ownership.sampleSize()).isEqualTo(12);
        assertThat(ownership.populationSize()).isEqualTo(190);
        assertThat(ownership.coveragePct()).isEqualTo(6.3);
        assertThat(ownership.confidence()).isEqualTo(EvidenceModel.Confidence.LOW);
        assertThat(ownership.relationshipType()).isEqualTo(EvidenceModel.RelationshipType.PARTIALLY_OBSERVED);
        assertThat(ownership.note()).contains("12 of 190");
    }

    @Test
    void snapshotDiffDetectsExactRenamesAndLanguageDeltas() {
        SnapshotDiffEngine engine = new SnapshotDiffEngine();
        SnapshotDiffEngine.SnapshotInput v1 = new SnapshotDiffEngine.SnapshotInput(
                "aaa", false, 0.0, 0,
                List.of(new SnapshotDiffEngine.SnapshotDistrict("src/core", "SOURCE", 1, 100, "Java", "LEAF")),
                List.of(),
                List.of(
                        new SnapshotDiffEngine.SnapshotFile("src/core/Legacy.java", "src/core", 100, "sha-same"),
                        new SnapshotDiffEngine.SnapshotFile("docs/old.md", "docs", 50, "sha-gone")
                )
        );
        SnapshotDiffEngine.SnapshotInput v2 = new SnapshotDiffEngine.SnapshotInput(
                "bbb", true, 0.0, 0,
                List.of(
                        new SnapshotDiffEngine.SnapshotDistrict("src/core", "SOURCE", 1, 100, "Java", "FOUNDATION"),
                        new SnapshotDiffEngine.SnapshotDistrict("src/api", "SOURCE", 1, 220, "Java", "ADAPTER")
                ),
                List.of(new SnapshotDiffEngine.SnapshotEdge("src/api", "src/core", 1)),
                List.of(
                        new SnapshotDiffEngine.SnapshotFile("src/core/Modern.java", "src/core", 100, "sha-same"),
                        new SnapshotDiffEngine.SnapshotFile("src/api/Handler.java", "src/api", 220, "sha-new")
                )
        );

        SnapshotDiffEngine.DiffResult res = engine.diff(v1, v2);
        assertThat(res.importDiffValid()).isFalse();
        assertThat(res.renameDetectionBasis()).isEqualTo("UNIQUE_GIT_BLOB_SHA");
        assertThat(res.summary().filesRenamed()).isEqualTo(1);
        assertThat(res.summary().filesAdded()).isEqualTo(1);
        assertThat(res.summary().filesRemoved()).isEqualTo(1);
        assertThat(res.fileChanges()).anySatisfy(fc -> {
            assertThat(fc.status()).isEqualTo("RENAMED");
            assertThat(fc.previousPath()).isEqualTo("src/core/Legacy.java");
            assertThat(fc.path()).isEqualTo("src/core/Modern.java");
        });
        assertThat(res.languageDeltas()).anySatisfy(ld -> {
            assertThat(ld.language()).isEqualTo("Java");
            assertThat(ld.bytesDelta()).isEqualTo(220);
        });
        assertThatThrownBy(() -> engine.diff(
                new SnapshotDiffEngine.SnapshotInput("", false, 0, 0, List.of(), List.of()),
                v2
        )).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void timeMachineEndToEndCapturesRevisionsComparesAndHandlesMissingRefs() throws Exception {
        MvcResult enq = mockMvc.perform(post("/api/v1/repositories/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"https://github.com/acme/atlas-demo\"}"))
                .andExpect(status().isAccepted())
                .andReturn();
        String snapId = objectMapper.readTree(enq.getResponse().getContentAsString()).get("snapshotId").asText();
        for (int i = 0; i < 40; i++) {
            JsonNode poll = objectMapper.readTree(mockMvc.perform(get("/api/v1/analyses/" + snapId)).andReturn().getResponse().getContentAsString());
            String st = poll.get("status").asText();
            if ("COMPLETED".equals(st) || "PARTIAL".equals(st) || "FAILED".equals(st)) break;
            Thread.sleep(100);
        }

        // Evidence is present on Atlas, Humans, Intelligence
        mockMvc.perform(get("/api/v1/repositories/acme/atlas-demo/atlas"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.evidence.length()").value(6));

        // Revisions list returns real GitHub tags
        mockMvc.perform(get("/api/v1/repositories/acme/atlas-demo/revisions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tags.length()").value(2));

        // Missing revision returns clean 404 REVISION_NOT_FOUND
        mockMvc.perform(post("/api/v1/repositories/acme/atlas-demo/revisions/snapshot")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ref\":\"missing-ref\",\"includeImports\":false}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("REVISION_NOT_FOUND"));

        // Compare v1.0.0 vs v2.0.0 with exact import diff & blob rename detection
        mockMvc.perform(post("/api/v1/repositories/acme/atlas-demo/compare")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"baseRef\":\"v1.0.0\",\"targetRef\":\"v2.0.0\",\"includeImports\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.commitsBetween").value(4))
                .andExpect(jsonPath("$.diff.importDiffValid").value(true))
                .andExpect(jsonPath("$.diff.summary.filesRenamed").value(1))
                .andExpect(jsonPath("$.diff.summary.modulesAdded").value(1))
                .andExpect(jsonPath("$.diff.summary.edgesAdded").value(1));

        // Historical Atlas loads by pinned SHA
        mockMvc.perform(get("/api/v1/repositories/acme/atlas-demo/atlas")
                        .param("sha", "1111111111111111111111111111111111111111"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.snapshot.commitSha").value("1111111111111111111111111111111111111111"));
    }

    private static void writeJson(com.sun.net.httpserver.HttpExchange ex, String body) throws IOException {
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", "application/json");
        ex.sendResponseHeaders(200, b.length);
        ex.getResponseBody().write(b);
    }

    private static byte[] buildTar(Map<String, String> files) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (GZIPOutputStream gzos = new GZIPOutputStream(baos);
             TarArchiveOutputStream taos = new TarArchiveOutputStream(gzos)) {
            taos.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX);
            for (Map.Entry<String, String> e : files.entrySet()) {
                byte[] b = e.getValue().getBytes(StandardCharsets.UTF_8);
                TarArchiveEntry te = new TarArchiveEntry(e.getKey());
                te.setSize(b.length);
                taos.putArchiveEntry(te);
                taos.write(b);
                taos.closeArchiveEntry();
            }
            taos.finish();
        }
        return baos.toByteArray();
    }
}
