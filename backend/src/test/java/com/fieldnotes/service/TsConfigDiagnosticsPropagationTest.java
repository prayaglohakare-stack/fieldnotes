package com.fieldnotes.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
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
class TsConfigDiagnosticsPropagationTest {

    private static final String WARN_SHA = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
    private static final String WARN_HIST_SHA = "cccccccccccccccccccccccccccccccccccccccc";
    private static final String CLEAN_SHA = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb";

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

        Map<String, String> warnFiles = new LinkedHashMap<>();
        warnFiles.put("warn-sha/tsconfig.json", """
                {
                  "extends": "@tsconfig/next/tsconfig.json",
                  "compilerOptions": {
                    "paths": {
                      "@/*": ["./src/*"]
                    }
                  }
                }
                """);
        warnFiles.put("warn-sha/packages/cyc/tsconfig.json", "{ \"extends\": \"./tsconfig.a.json\" }");
        warnFiles.put("warn-sha/packages/cyc/tsconfig.a.json", "{ \"extends\": \"./tsconfig.json\" }");
        warnFiles.put("warn-sha/src/app/page.tsx",
                "import { helper } from '@/lib/helper';\nimport { missing } from '@/lib/missing';\nexport const p = [helper, missing];\n");
        warnFiles.put("warn-sha/src/lib/helper.ts", "export const helper = 1;\n");
        byte[] warnTar = buildTar(warnFiles);

        Map<String, String> cleanFiles = new LinkedHashMap<>();
        cleanFiles.put("clean-sha/tsconfig.json", """
                {
                  "compilerOptions": {
                    "paths": {
                      "@/*": ["./src/*"]
                    }
                  }
                }
                """);
        cleanFiles.put("clean-sha/src/app/page.tsx",
                "import './globals.css';\nimport { helper } from '@/lib/helper';\nexport const p = helper;\n");
        cleanFiles.put("clean-sha/src/lib/helper.ts", "export const helper = 1;\n");
        byte[] cleanTar = buildTar(cleanFiles);

        registerRepo(mockGitHub, "ts-warn", WARN_SHA, warnTar, """
                [
                  {"path":"tsconfig.json","type":"blob","size":120,"sha":"w1"},
                  {"path":"packages/cyc/tsconfig.json","type":"blob","size":40,"sha":"w2"},
                  {"path":"packages/cyc/tsconfig.a.json","type":"blob","size":40,"sha":"w3"},
                  {"path":"src/app/page.tsx","type":"blob","size":100,"sha":"w4"},
                  {"path":"src/lib/helper.ts","type":"blob","size":30,"sha":"w5"}
                ]
                """);
        registerRepo(mockGitHub, "ts-clean", CLEAN_SHA, cleanTar, """
                [
                  {"path":"tsconfig.json","type":"blob","size":90,"sha":"c1"},
                  {"path":"src/app/page.tsx","type":"blob","size":80,"sha":"c2"},
                  {"path":"src/lib/helper.ts","type":"blob","size":30,"sha":"c3"}
                ]
                """);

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
    void analysisJobAndTimeMachineSurfaceConfigLimitationsAndPreserveEvidence() throws Exception {
        JsonNode headAtlas = analyzeAndFetchAtlas("ts-warn");
        List<String> headWarnings = readStrings(headAtlas.path("snapshot").path("provenance").path("warnings"));

        assertThat(headWarnings)
                .anyMatch(w -> w.contains("Non-relative extends not supported") && w.contains("@tsconfig/next/tsconfig.json"))
                .anyMatch(w -> w.contains("Detected cyclic extends"))
                .anyMatch(w -> w.contains("1 internal import reference(s) could not be resolved statically."));
        // Ensure no duplicate warnings were appended
        assertThat(headWarnings).doesNotHaveDuplicates();

        JsonNode headDepEvidence = findEvidence(headAtlas, "dependency_graph");
        assertThat(headDepEvidence.path("confidence").asText()).isEqualTo("MEDIUM");
        assertThat(headDepEvidence.path("relationshipType").asText()).isEqualTo("PARTIALLY_OBSERVED");

        // Trigger Time Machine historical snapshot on a DISTINCT commit SHA so TimeMachineService
        // executes parseDetailed() itself rather than reusing the HEAD snapshot cache.
        mockMvc.perform(post("/api/v1/repositories/acme/ts-warn/revisions/snapshot")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ref\":\"v0.9.0\",\"includeImports\":true}"))
                .andExpect(status().isOk());

        JsonNode histAtlas = fetchAtlas("ts-warn", WARN_HIST_SHA);
        List<String> histWarnings = readStrings(histAtlas.path("snapshot").path("provenance").path("warnings"));
        assertThat(histWarnings)
                .anyMatch(w -> w.contains("Non-relative extends not supported") && w.contains("@tsconfig/next/tsconfig.json"))
                .anyMatch(w -> w.contains("Detected cyclic extends"));
        assertThat(histWarnings).doesNotHaveDuplicates();

        JsonNode histDepEvidence = findEvidence(histAtlas, "dependency_graph");
        assertThat(histDepEvidence.path("confidence").asText()).isEqualTo("MEDIUM");
        assertThat(histDepEvidence.path("relationshipType").asText()).isEqualTo("PARTIALLY_OBSERVED");
    }

    @Test
    void validTsConfigAndStaticAssetsProduceNoUnnecessaryWarnings() throws Exception {
        JsonNode cleanAtlas = analyzeAndFetchAtlas("ts-clean");
        List<String> warnings = readStrings(cleanAtlas.path("snapshot").path("provenance").path("warnings"));

        assertThat(warnings)
                .noneMatch(w -> w.contains("extends") || w.contains("tsconfig") || w.contains("could not be resolved"));

        JsonNode depEvidence = findEvidence(cleanAtlas, "dependency_graph");
        assertThat(depEvidence.path("confidence").asText()).isEqualTo("HIGH");
        assertThat(depEvidence.path("relationshipType").asText()).isEqualTo("OBSERVED");
    }

    private JsonNode analyzeAndFetchAtlas(String repo) throws Exception {
        MvcResult enq = mockMvc.perform(post("/api/v1/repositories/analyze")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"url\":\"https://github.com/acme/" + repo + "\"}"))
                .andExpect(status().isAccepted())
                .andReturn();
        String snapId = objectMapper.readTree(enq.getResponse().getContentAsString()).get("snapshotId").asText();
        for (int i = 0; i < 40; i++) {
            JsonNode poll = objectMapper.readTree(mockMvc.perform(get("/api/v1/analyses/" + snapId))
                    .andReturn().getResponse().getContentAsString());
            String st = poll.get("status").asText();
            if ("COMPLETED".equals(st) || "PARTIAL".equals(st) || "FAILED".equals(st)) {
                break;
            }
            Thread.sleep(100);
        }
        return fetchAtlas(repo, null);
    }

    private JsonNode fetchAtlas(String repo, String sha) throws Exception {
        var req = get("/api/v1/repositories/acme/" + repo + "/atlas");
        if (sha != null) {
            req = req.param("sha", sha);
        }
        MvcResult res = mockMvc.perform(req).andExpect(status().isOk()).andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString());
    }

    private static List<String> readStrings(JsonNode arr) {
        List<String> out = new ArrayList<>();
        if (arr != null && arr.isArray()) {
            arr.forEach(n -> out.add(n.asText()));
        }
        return out;
    }

    private static JsonNode findEvidence(JsonNode atlas, String key) {
        for (JsonNode n : atlas.path("evidence")) {
            if (key.equals(n.path("metricKey").asText())) {
                return n;
            }
        }
        throw new AssertionError("Missing evidence record: " + key);
    }

    private static void registerRepo(HttpServer server, String repo, String sha, byte[] tarball, String treeJson) {
        server.createContext("/repos/acme/" + repo, exchange -> {
            String path = exchange.getRequestURI().getPath();
            String query = exchange.getRequestURI().getRawQuery();
            exchange.getResponseHeaders().add("X-RateLimit-Limit", "60");
            exchange.getResponseHeaders().add("X-RateLimit-Remaining", "55");
            exchange.getResponseHeaders().add("X-RateLimit-Reset", "1900000000");

            if (path.endsWith("/tarball/main") || path.endsWith("/tarball/" + sha) || path.endsWith("/tarball/" + WARN_HIST_SHA)) {
                exchange.getResponseHeaders().add("Content-Type", "application/gzip");
                exchange.sendResponseHeaders(200, tarball.length);
                exchange.getResponseBody().write(tarball);
            } else if (path.endsWith("/tags")) {
                writeJson(exchange, "[{\"name\":\"v1.0.0\",\"commit\":{\"sha\":\"" + sha + "\"}},"
                        + "{\"name\":\"v0.9.0\",\"commit\":{\"sha\":\"" + WARN_HIST_SHA + "\"}}]");
            } else if (path.endsWith("/commits/v1.0.0") || path.endsWith("/commits/" + sha)) {
                writeJson(exchange, "{\"sha\":\"" + sha + "\",\"commit\":{\"author\":{\"date\":\"2026-06-01T00:00:00Z\"}}}");
            } else if (path.endsWith("/commits/v0.9.0") || path.endsWith("/commits/" + WARN_HIST_SHA)) {
                writeJson(exchange, "{\"sha\":\"" + WARN_HIST_SHA + "\",\"commit\":{\"author\":{\"date\":\"2026-05-01T00:00:00Z\"}}}");
            } else if (path.contains("/git/trees/" + WARN_HIST_SHA)) {
                writeJson(exchange, "{\"sha\":\"" + WARN_HIST_SHA + "\",\"truncated\":false,\"tree\":" + treeJson + "}");
            } else if (path.contains("/git/trees/")) {
                writeJson(exchange, "{\"sha\":\"" + sha + "\",\"truncated\":false,\"tree\":" + treeJson + "}");
            } else if (path.endsWith("/languages")) {
                writeJson(exchange, "{\"TypeScript\":200}");
            } else if (path.endsWith("/contributors")) {
                writeJson(exchange, "[{\"login\":\"alice\",\"contributions\":1}]");
            } else if (path.endsWith("/commits")) {
                if (query != null && query.contains("page=2")) {
                    writeJson(exchange, "[]");
                } else {
                    writeJson(exchange, "[{\"sha\":\"" + sha + "\",\"author\":{\"login\":\"alice\"},\"commit\":{\"author\":{\"name\":\"Alice\",\"date\":\"2026-06-01T00:00:00Z\"},\"message\":\"init\"}}]");
                }
            } else if (path.endsWith("/issues") || path.endsWith("/pulls") || path.endsWith("/releases")) {
                writeJson(exchange, "[]");
            } else {
                writeJson(exchange, "{\"owner\":{\"login\":\"acme\"},\"name\":\"" + repo
                        + "\",\"full_name\":\"acme/" + repo
                        + "\",\"html_url\":\"https://github.com/acme/" + repo
                        + "\",\"default_branch\":\"main\",\"language\":\"TypeScript\",\"stargazers_count\":1,\"forks_count\":0,\"open_issues_count\":0,\"size\":5}");
            }
            exchange.close();
        });
    }

    private static void writeJson(HttpExchange ex, String body) throws IOException {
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
