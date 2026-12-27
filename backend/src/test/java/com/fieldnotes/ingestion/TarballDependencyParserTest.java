package com.fieldnotes.ingestion;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.zip.GZIPOutputStream;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.junit.jupiter.api.Test;

class TarballDependencyParserTest {

    private final TarballDependencyParser parser = new TarballDependencyParser(200, 262_144);

    @Test
    void extractsRealJavaInterDistrictImportEdgesAndEvidence() throws IOException {
        byte[] tarGz = createTarGz(Map.of(
                "harbor-plugin-abc/src/main/java/io/jenkins/plugins/harbor/client/HarborClient.java",
                "package io.jenkins.plugins.harbor.client;\npublic interface HarborClient {}\n",
                "harbor-plugin-abc/src/main/java/io/jenkins/plugins/harbor/domain/ScanResult.java",
                "package io.jenkins.plugins.harbor.domain;\npublic class ScanResult {}\n",
                "harbor-plugin-abc/src/main/java/io/jenkins/plugins/harbor/service/ScanService.java",
                """
                package io.jenkins.plugins.harbor.service;
                import io.jenkins.plugins.harbor.client.HarborClient;
                import io.jenkins.plugins.harbor.domain.ScanResult;
                import java.util.List;
                public class ScanService {}
                """,
                "harbor-plugin-abc/src/main/java/io/jenkins/plugins/harbor/action/ScanAction.java",
                """
                package io.jenkins.plugins.harbor.action;
                import io.jenkins.plugins.harbor.service.ScanService;
                import io.jenkins.plugins.harbor.client.*;
                public class ScanAction {}
                """
        ));

        TarballParseResult result = parser.parse(tarGz);

        assertThat(result.parsedSourceFiles()).isEqualTo(4);
        assertThat(result.skippedUnsafeEntries()).isZero();
        assertThat(result.edges()).anySatisfy(e -> {
            assertThat(e.sourceDistrict()).isEqualTo("harbor/service");
            assertThat(e.targetDistrict()).isEqualTo("harbor/client");
            assertThat(e.weight()).isEqualTo(1);
            assertThat(e.evidence()).isNotEmpty();
        });
        assertThat(result.edges()).anySatisfy(e -> {
            assertThat(e.sourceDistrict()).isEqualTo("harbor/service");
            assertThat(e.targetDistrict()).isEqualTo("harbor/domain");
            assertThat(e.weight()).isEqualTo(1);
        });
        assertThat(result.edges()).anySatisfy(e -> {
            assertThat(e.sourceDistrict()).isEqualTo("harbor/action");
            assertThat(e.targetDistrict()).isEqualTo("harbor/service");
            assertThat(e.weight()).isEqualTo(1);
        });
    }

    @Test
    void extractsRelativeTypeScriptImportsBetweenDistricts() throws IOException {
        byte[] tarGz = createTarGz(Map.of(
                "app-sha/src/ui/Dashboard.tsx",
                "import { fetchAtlas } from '../api/client';\nexport const Dashboard = () => fetchAtlas();\n",
                "app-sha/src/api/client.ts",
                "export const fetchAtlas = () => ({});\n"
        ));

        TarballParseResult result = parser.parse(tarGz);

        assertThat(result.edges()).anySatisfy(e -> {
            assertThat(e.sourceDistrict()).isEqualTo("src/ui");
            assertThat(e.targetDistrict()).isEqualTo("src/api");
            assertThat(e.weight()).isEqualTo(1);
        });
    }

    @Test
    void skipsPathTraversalAndSymlinkEntriesSafely() throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (GZIPOutputStream gzos = new GZIPOutputStream(baos);
             TarArchiveOutputStream taos = new TarArchiveOutputStream(gzos)) {
            taos.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX);

            TarArchiveEntry evil = new TarArchiveEntry("repo-sha/../../etc/passwd");
            byte[] evilData = "root:x:0:0".getBytes(StandardCharsets.UTF_8);
            evil.setSize(evilData.length);
            taos.putArchiveEntry(evil);
            taos.write(evilData);
            taos.closeArchiveEntry();

            TarArchiveEntry symlink = new TarArchiveEntry("repo-sha/src/link.java", TarArchiveEntry.LF_SYMLINK);
            symlink.setLinkName("/etc/hosts");
            taos.putArchiveEntry(symlink);
            taos.closeArchiveEntry();

            TarArchiveEntry safe = new TarArchiveEntry("repo-sha/src/core/App.java");
            byte[] safeData = "package core;\nclass App {}\n".getBytes(StandardCharsets.UTF_8);
            safe.setSize(safeData.length);
            taos.putArchiveEntry(safe);
            taos.write(safeData);
            taos.closeArchiveEntry();
            taos.finish();
        }

        TarballParseResult result = parser.parse(baos.toByteArray());
        assertThat(result.parsedSourceFiles()).isEqualTo(1);
        assertThat(result.skippedUnsafeEntries()).isEqualTo(2);
    }

    private byte[] createTarGz(Map<String, String> files) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (GZIPOutputStream gzos = new GZIPOutputStream(baos);
             TarArchiveOutputStream taos = new TarArchiveOutputStream(gzos)) {
            taos.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX);
            for (Map.Entry<String, String> entry : files.entrySet()) {
                byte[] bytes = entry.getValue().getBytes(StandardCharsets.UTF_8);
                TarArchiveEntry tarEntry = new TarArchiveEntry(entry.getKey());
                tarEntry.setSize(bytes.length);
                taos.putArchiveEntry(tarEntry);
                taos.write(bytes);
                taos.closeArchiveEntry();
            }
            taos.finish();
        }
        return baos.toByteArray();
    }
}
