package com.fieldnotes.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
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
class FieldnotesApiIntegrationTest {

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

        byte[] tarball = buildSampleTarball();

        mockGitHub.createContext("/repos/jenkinsci/harbor-plugin", exchange -> {
            String path = exchange.getRequestURI().getPath();
            String query = exchange.getRequestURI().getRawQuery();
            exchange.getResponseHeaders().add("X-RateLimit-Limit", "60");
            exchange.getResponseHeaders().add("X-RateLimit-Remaining", "52");
            exchange.getResponseHeaders().add("X-RateLimit-Reset", "1900000000");

            if (path.endsWith("/tarball/master")) {
                exchange.getResponseHeaders().add("Content-Type", "application/gzip");
                exchange.sendResponseHeaders(200, tarball.length);
                exchange.getResponseBody().write(tarball);
            } else if (path.endsWith("/languages")) {
                writeJson(exchange, "{\"Java\":120000,\"HTML\":8000}");
            } else if (path.contains("/git/trees/")) {
                writeJson(exchange, """
                        {
                          "sha": "tree-sha-1",
                          "truncated": false,
                          "tree": [
                            {"path":"src/main/java/io/jenkins/plugins/harbor/client/HarborClient.java","type":"blob","size":3000},
                            {"path":"src/main/java/io/jenkins/plugins/harbor/service/ScanService.java","type":"blob","size":5200},
                            {"path":"src/test/java/io/jenkins/plugins/harbor/ScanServiceTest.java","type":"blob","size":2100},
                            {"path":"docs/ARCHITECTURE.md","type":"blob","size":1400}
                          ]
                        }
                        """);
            } else if (path.endsWith("/contributors")) {
                writeJson(exchange, """
                        [
                          {"login":"alice","avatar_url":"https://avatars.githubusercontent.com/u/1","html_url":"https://github.com/alice","contributions":12},
                          {"login":"bob","avatar_url":"https://avatars.githubusercontent.com/u/2","html_url":"https://github.com/bob","contributions":4}
                        ]
                        """);
            } else if (path.endsWith("/commits")) {
                if (query != null && query.contains("page=2")) {
                    writeJson(exchange, "[]");
                } else {
                    writeJson(exchange, """
                            [
                              {"sha":"1111111aaa","html_url":"https://github.com/jenkinsci/harbor-plugin/commit/1111111aaa","author":{"login":"alice","avatar_url":"https://avatars.githubusercontent.com/u/1"},"commit":{"author":{"name":"Alice","date":"2026-10-01T10:00:00Z"},"message":"feat: initial harbor client"}},
                              {"sha":"2222222bbb","html_url":"https://github.com/jenkinsci/harbor-plugin/commit/2222222bbb","author":{"login":"bob","avatar_url":"https://avatars.githubusercontent.com/u/2"},"commit":{"author":{"name":"Bob","date":"2026-10-15T12:00:00Z"},"message":"test: add scan service unit tests"}},
                              {"sha":"3333333ccc","html_url":"https://github.com/jenkinsci/harbor-plugin/commit/3333333ccc","author":{"login":"alice","avatar_url":"https://avatars.githubusercontent.com/u/1"},"commit":{"author":{"name":"Alice","date":"2026-11-20T08:00:00Z"},"message":"fix: handle empty vulnerability report"}}
                            ]
                            """);
                }
            } else if (path.endsWith("/issues")) {
                if (query != null && query.contains("page=2")) {
                    writeJson(exchange, "[]");
                } else {
                    writeJson(exchange, """
                            [
                              {"number":7,"state":"open","title":"Add retry for Trivy scan timeout","html_url":"https://github.com/jenkinsci/harbor-plugin/pull/7","user":{"login":"bob"},"labels":[],"comments":0,"draft":false,"created_at":"2026-08-01T00:00:00Z","updated_at":"2026-08-02T00:00:00Z","pull_request":{"merged_at":null}},
                              {"number":8,"state":"open","title":"Improve setup documentation","html_url":"https://github.com/jenkinsci/harbor-plugin/issues/8","user":{"login":"carol"},"labels":[{"name":"good first issue"}],"comments":1,"draft":false,"created_at":"2026-11-01T00:00:00Z","updated_at":"2026-11-10T00:00:00Z"}
                            ]
                            """);
                }
            } else if (path.endsWith("/releases")) {
                writeJson(exchange, """
                        [
                          {"tag_name":"v1.0.0","name":"Release 1.0.0","prerelease":false,"published_at":"2026-11-01T00:00:00Z","html_url":"https://github.com/jenkinsci/harbor-plugin/releases/tag/v1.0.0"}
                        ]
                        """);
            } else {
                writeJson(exchange, """
                        {
                          "owner":{"login":"jenkinsci"},
                          "name":"harbor-plugin",
                          "full_name":"jenkinsci/harbor-plugin",
                          "html_url":"https://github.com/jenkinsci/harbor-plugin",
                          "description":"Harbor Plugin for Jenkins",
                          "default_branch":"master",
                          "language":"Java",
                          "license":{"spdx_id":"MIT"},
                          "topics":["harbor","trivy"],
                          "stargazers_count":7,
                          "forks_count":8,
                          "open_issues_count":6,
                          "size":1083,
                          "created_at":"2023-11-11T14:54:53Z",
                          "updated_at":"2026-12-01T10:00:00Z",
                          "pushed_at":"2026-12-26T14:41:10Z"
                        }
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
    void healthAndInvalidUrlEnvelopeWork() throws Exception {
        mockMvc.perform(get("/api/v1/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ok"))
                .andExpect(jsonPath("$.cacheBackend").value("in-memory"));

        mockMvc.perform(post("/api/v1/repositories/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"https://gitlab.com/not/github\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("INVALID_REPOSITORY_URL"));
    }

    @Test
    void endToEndAnalyzeAndQueryAllObservatoryViews() throws Exception {
        MvcResult enqueueResult = mockMvc.perform(post("/api/v1/repositories/analyze")
                        .header("Idempotency-Key", "demo-harbor-key-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"https://github.com/jenkinsci/harbor-plugin\"}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.fullName").value("jenkinsci/harbor-plugin"))
                .andReturn();

        JsonNode enqueued = objectMapper.readTree(enqueueResult.getResponse().getContentAsString());
        String snapshotId = enqueued.get("snapshotId").asText();

        // Poll until analysis finishes
        String statusVal = "QUEUED";
        for (int i = 0; i < 40; i++) {
            MvcResult poll = mockMvc.perform(get("/api/v1/analyses/" + snapshotId))
                    .andExpect(status().isOk())
                    .andReturn();
            JsonNode pollNode = objectMapper.readTree(poll.getResponse().getContentAsString());
            statusVal = pollNode.get("status").asText();
            if ("COMPLETED".equals(statusVal) || "PARTIAL".equals(statusVal) || "FAILED".equals(statusVal)) {
                break;
            }
            Thread.sleep(100);
        }
        assertThat(statusVal).isIn("COMPLETED", "PARTIAL");

        // Reusing Idempotency-Key for a different repo fails loudly
        mockMvc.perform(post("/api/v1/repositories/analyze")
                        .header("Idempotency-Key", "demo-harbor-key-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"https://github.com/spring-projects/spring-boot\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("IDEMPOTENCY_KEY_REUSED"));

        // Atlas view includes real parsed Java import edge harbor/service -> harbor/client
        mockMvc.perform(get("/api/v1/repositories/jenkinsci/harbor-plugin/atlas"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.districts.length()").value(4))
                .andExpect(jsonPath("$.edges[0].source").value("harbor/service"))
                .andExpect(jsonPath("$.edges[0].target").value("harbor/client"))
                .andExpect(jsonPath("$.edges[0].kind").value("IMPORT"));

        // District detail
        mockMvc.perform(get("/api/v1/repositories/jenkinsci/harbor-plugin/atlas/districts")
                        .param("key", "harbor/service"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outboundEdges.length()").value(1));

        // Timeline view
        mockMvc.perform(get("/api/v1/repositories/jenkinsci/harbor-plugin/timeline")
                        .param("granularity", "month"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.buckets.length()").value(2))
                .andExpect(jsonPath("$.milestones[0].tagName").value("v1.0.0"));

        // Human map view
        mockMvc.perform(get("/api/v1/repositories/jenkinsci/harbor-plugin/humans"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.contributors.length()").value(2))
                .andExpect(jsonPath("$.edgeBasis").value("SHARED_ACTIVE_MONTH"));

        // Unfinished business view
        mockMvc.perform(get("/api/v1/repositories/jenkinsci/harbor-plugin/unfinished"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.openIssues").value(1))
                .andExpect(jsonPath("$.summary.openPrs").value(1))
                .andExpect(jsonPath("$.signals.length()").value(org.hamcrest.Matchers.greaterThanOrEqualTo(2)));

        // Field Report (JSON + Markdown)
        mockMvc.perform(get("/api/v1/repositories/jenkinsci/harbor-plugin/report"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.repository.fullName").value("jenkinsci/harbor-plugin"));

        MvcResult mdRes = mockMvc.perform(get("/api/v1/repositories/jenkinsci/harbor-plugin/report")
                        .param("format", "markdown"))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(mdRes.getResponse().getContentAsString())
                .contains("# FIELD REPORT: jenkinsci/harbor-plugin")
                .contains("harbor/client");
    }

    private static void writeJson(com.sun.net.httpserver.HttpExchange exchange, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, bytes.length);
        exchange.getResponseBody().write(bytes);
    }

    private static byte[] buildSampleTarball() throws IOException {
        Map<String, String> files = Map.of(
                "harbor-plugin-sha/src/main/java/io/jenkins/plugins/harbor/client/HarborClient.java",
                "package io.jenkins.plugins.harbor.client;\npublic interface HarborClient {}\n",
                "harbor-plugin-sha/src/main/java/io/jenkins/plugins/harbor/service/ScanService.java",
                "package io.jenkins.plugins.harbor.service;\nimport io.jenkins.plugins.harbor.client.HarborClient;\npublic class ScanService {}\n"
        );
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (GZIPOutputStream gzos = new GZIPOutputStream(baos);
             TarArchiveOutputStream taos = new TarArchiveOutputStream(gzos)) {
            taos.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX);
            for (Map.Entry<String, String> e : files.entrySet()) {
                byte[] b = e.getValue().getBytes(StandardCharsets.UTF_8);
                TarArchiveEntry entry = new TarArchiveEntry(e.getKey());
                entry.setSize(b.length);
                taos.putArchiveEntry(entry);
                taos.write(b);
                taos.closeArchiveEntry();
            }
            taos.finish();
        }
        return baos.toByteArray();
    }
}
