package com.fieldnotes.ingestion;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Stream;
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

    @Test
    void resolvesBasicAndNamedWildcardTypeScriptAliasesIntoRealEdges() throws IOException {
        byte[] tarGz = createTarGz(Map.of(
                "app-sha/tsconfig.json",
                """
                {
                  // JSONC comment should not break parsing
                  "compilerOptions": {
                    "baseUrl": ".",
                    "paths": {
                      "@/*": ["src/*"],
                      "@components/*": ["src/components/*",],
                    },
                  }
                }
                """,
                "app-sha/src/pages/Home.tsx",
                """
                import { Button } from '@components/Button';
                import { formatTitle } from '@/utils/title';
                import { fetchData } from '../api/client';
                import React from 'react';
                import { motion } from '@acme/motion';
                export const Home = () => [Button, formatTitle, fetchData, React, motion];
                """,
                "app-sha/src/components/Button.tsx",
                "export const Button = () => null;\n",
                "app-sha/src/utils/title/index.ts",
                "export const formatTitle = (s: string) => s;\n",
                "app-sha/src/api/client.ts",
                "export const fetchData = () => ({});\n"
        ));

        TarballDependencyParser.DetailedParseResult detailed = parser.parseDetailed(tarGz);
        TarballParseResult result = detailed.result();
        TarballDependencyParser.TsAliasStats stats = detailed.tsAliasStats();

        assertThat(stats.configsLoaded()).isEqualTo(1);
        assertThat(stats.aliasImportsDiscovered()).isEqualTo(2);
        assertThat(stats.aliasImportsResolved()).isEqualTo(2);
        assertThat(stats.aliasImportsUnresolved()).isZero();
        assertThat(stats.relativeImportsResolved()).isEqualTo(1);
        assertThat(stats.externalImportsIgnored()).isEqualTo(2);
        assertThat(result.unresolvedInternalImports()).isZero();

        assertThat(result.edges()).anySatisfy(e -> {
            assertThat(e.sourceDistrict()).isEqualTo("src/pages");
            assertThat(e.targetDistrict()).isEqualTo("src/components");
            assertThat(e.evidence()).contains("src/pages/Home.tsx -> @components/Button");
        });
        assertThat(result.edges()).anySatisfy(e -> {
            assertThat(e.sourceDistrict()).isEqualTo("src/pages");
            assertThat(e.targetDistrict()).isEqualTo("src/utils");
            assertThat(e.evidence()).contains("src/pages/Home.tsx -> @/utils/title");
        });
        assertThat(result.edges()).anySatisfy(e -> {
            assertThat(e.sourceDistrict()).isEqualTo("src/pages");
            assertThat(e.targetDistrict()).isEqualTo("src/api");
        });
    }

    @Test
    void handlesMultipleTargetPathsSpecificityOrderingAndUnresolvedAliases() throws IOException {
        byte[] tarGz = createTarGz(Map.of(
                "app-sha/tsconfig.json",
                """
                {
                  "compilerOptions": {
                    "baseUrl": ".",
                    "paths": {
                      "@/*": ["src/primary/*", "src/fallback/*"],
                      "@/special/*": ["src/special/*"],
                      "@exact": ["src/exact/entry.ts"]
                    }
                  }
                }
                """,
                "app-sha/src/app/main.ts",
                """
                import { fromFallback } from '@/shared/helper';
                import { spec } from '@/special/item';
                import { exactVal } from '@exact';
                import { missing } from '@/does/not/exist';
                export const all = [fromFallback, spec, exactVal, missing];
                """,
                "app-sha/src/fallback/shared/helper.ts",
                "export const fromFallback = 1;\n",
                "app-sha/src/special/item.ts",
                "export const spec = 2;\n",
                "app-sha/src/exact/entry.ts",
                "export const exactVal = 3;\n"
        ));

        TarballDependencyParser.DetailedParseResult detailed = parser.parseDetailed(tarGz);
        assertThat(detailed.tsAliasStats().aliasImportsDiscovered()).isEqualTo(4);
        assertThat(detailed.tsAliasStats().aliasImportsResolved()).isEqualTo(3);
        assertThat(detailed.tsAliasStats().aliasImportsUnresolved()).isEqualTo(1);
        assertThat(detailed.result().unresolvedInternalImports()).isEqualTo(1);

        assertThat(detailed.result().edges()).anySatisfy(e -> {
            assertThat(e.sourceDistrict()).isEqualTo("src/app");
            assertThat(e.targetDistrict()).isEqualTo("src/fallback");
        });
        assertThat(detailed.result().edges()).anySatisfy(e -> {
            assertThat(e.sourceDistrict()).isEqualTo("src/app");
            assertThat(e.targetDistrict()).isEqualTo("src/special");
        });
        assertThat(detailed.result().edges()).anySatisfy(e -> {
            assertThat(e.sourceDistrict()).isEqualTo("src/app");
            assertThat(e.targetDistrict()).isEqualTo("src/exact");
        });
    }

    @Test
    void supportsJsconfigMissingConfigAndMalformedConfigWithoutFabricatedEdges() throws IOException {
        byte[] jsconfigTar = createTarGz(Map.of(
                "js-app/jsconfig.json",
                """
                {
                  "compilerOptions": {
                    "paths": {
                      "~/*": ["./src/*"]
                    }
                  }
                }
                """,
                "js-app/src/views/Page.jsx",
                "import { api } from '~/services/api';\nexport const Page = () => api;\n",
                "js-app/src/services/api.js",
                "export const api = {};\n"
        ));
        TarballDependencyParser.DetailedParseResult jsRes = parser.parseDetailed(jsconfigTar);
        assertThat(jsRes.tsAliasStats().configsLoaded()).isEqualTo(1);
        assertThat(jsRes.tsAliasStats().aliasImportsResolved()).isEqualTo(1);
        assertThat(jsRes.result().edges()).anySatisfy(e -> {
            assertThat(e.sourceDistrict()).isEqualTo("src/views");
            assertThat(e.targetDistrict()).isEqualTo("src/services");
        });

        // Missing config: alias-looking specifier stays ignored as external, no fabricated edge
        byte[] noConfigTar = createTarGz(Map.of(
                "no-cfg/src/views/Page.tsx",
                "import { api } from '@/services/api';\nexport const Page = () => api;\n",
                "no-cfg/src/services/api.ts",
                "export const api = {};\n"
        ));
        TarballDependencyParser.DetailedParseResult noCfgRes = parser.parseDetailed(noConfigTar);
        assertThat(noCfgRes.tsAliasStats().configsLoaded()).isZero();
        assertThat(noCfgRes.result().edges()).isEmpty();
        assertThat(noCfgRes.result().unresolvedInternalImports()).isZero();

        // Malformed config: gracefully ignored with limitation reported, no crash
        byte[] badConfigTar = createTarGz(Map.of(
                "bad-cfg/tsconfig.json",
                "{ \"compilerOptions\": { \"paths\": [ invalid json",
                "bad-cfg/src/views/Page.tsx",
                "import { api } from '@/services/api';\nexport const Page = () => api;\n",
                "bad-cfg/src/services/api.ts",
                "export const api = {};\n"
        ));
        TarballDependencyParser.DetailedParseResult badCfgRes = parser.parseDetailed(badConfigTar);
        assertThat(badCfgRes.tsAliasStats().configsLoaded()).isZero();
        assertThat(badCfgRes.tsAliasStats().configLimitations()).anyMatch(s -> s.contains("Malformed"));
        assertThat(badCfgRes.result().edges()).isEmpty();
    }

    @Test
    void supportsNestedMonorepoConfigsAndRelativeExtendsWithCycleProtection() throws IOException {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("mono/tsconfig.base.json", """
                {
                  "compilerOptions": {
                    "baseUrl": ".",
                    "paths": {
                      "@shared/*": ["packages/shared/src/*"]
                    }
                  }
                }
                """);
        files.put("mono/packages/web/tsconfig.json", """
                {
                  "extends": "../../tsconfig.base.json"
                }
                """);
        files.put("mono/packages/web/src/App.tsx",
                "import { format } from '@shared/format';\nexport const App = () => format;\n");
        files.put("mono/packages/shared/src/format.ts",
                "export const format = (s: string) => s;\n");

        // Cyclic config must not loop and must report limitation
        files.put("mono/packages/cyclic/tsconfig.json", "{ \"extends\": \"./tsconfig.a.json\" }");
        files.put("mono/packages/cyclic/tsconfig.a.json", "{ \"extends\": \"./tsconfig.json\" }");
        files.put("mono/packages/cyclic/src/index.ts", "import { x } from '@shared/format';\nexport default x;\n");

        // Non-relative package extends must report limitation honestly
        files.put("mono/packages/remote/tsconfig.json", "{ \"extends\": \"@tsconfig/next/tsconfig.json\" }");
        files.put("mono/packages/remote/src/index.ts", "import { x } from '@shared/format';\nexport default x;\n");

        // Deeply nested missing config stays strictly unresolved
        files.put("mono/packages/missing/tsconfig.json", "{ \"extends\": \"./does-not-exist.json\" }");
        files.put("mono/packages/missing/src/index.ts", "export const ok = true;\n");

        TarballDependencyParser.DetailedParseResult detailed = parser.parseDetailed(createTarGz(files));
        assertThat(detailed.result().edges()).anySatisfy(e -> {
            assertThat(e.sourceDistrict()).isEqualTo("packages/web");
            assertThat(e.targetDistrict()).isEqualTo("packages/shared");
            assertThat(e.evidence()).contains("packages/web/src/App.tsx -> @shared/format");
        });
        assertThat(detailed.tsAliasStats().configLimitations())
                .anyMatch(s -> s.contains("cyclic"))
                .anyMatch(s -> s.contains("Non-relative extends"))
                .anyMatch(s -> s.contains("Unresolved local extends"));
    }

    @Test
    void handlesComplexTsImportFormsCommentsAndAdjacentUnresolvedImports() throws IOException {
        byte[] tarGz = createTarGz(Map.of(
                "app-sha/tsconfig.json",
                """
                {
                  "compilerOptions": {
                    "paths": {
                      "@/*": ["./src/*"]
                    }
                  }
                }
                """,
                "app-sha/src/entry/index.ts",
                """
                // import { Ghost } from '@/ghost/line';
                /*
                 * import { BlockGhost } from '@/ghost/block';
                 * export { AlsoGhost } from '../ghost/rel';
                 */
                import type { SomeType } from '@/types/model';
                import {
                  alpha,
                  beta,
                } from '@/alpha/index';
                import { missingOne } from '@/missing/one';
                import { afterMissing } from '@/beta/service';
                export { gamma } from '@/gamma/util';
                export * from '@/delta/all';
                const cjs = require('@/eps/cjs');
                const lazy = () => import('@/zeta/lazy');
                export const summary = { alpha, beta, afterMissing, cjs, lazy };
                export type { SomeType };
                """,
                "app-sha/src/types/model.ts", "export interface SomeType { id: string }\n",
                "app-sha/src/alpha/index.ts", "export const alpha = 1; export const beta = 2;\n",
                "app-sha/src/beta/service.ts", "export const afterMissing = 3;\n",
                "app-sha/src/gamma/util.ts", "export const gamma = 4;\n",
                "app-sha/src/delta/all.ts", "export const delta = 5;\n",
                "app-sha/src/eps/cjs.ts", "export const cjs = 6;\n",
                "app-sha/src/zeta/lazy.ts", "export const lazy = 7;\n"
        ));

        TarballDependencyParser.DetailedParseResult detailed = parser.parseDetailed(tarGz);
        TarballDependencyParser.TsAliasStats stats = detailed.tsAliasStats();

        // Exactly 7 valid alias imports + 1 unresolved '@/missing/one'; commented imports ignored!
        assertThat(stats.aliasImportsDiscovered()).isEqualTo(8);
        assertThat(stats.aliasImportsResolved()).isEqualTo(7);
        assertThat(stats.aliasImportsUnresolved()).isEqualTo(1);
        assertThat(detailed.result().unresolvedInternalImports()).isEqualTo(1);

        assertThat(detailed.result().edges())
                .extracting(TarballParseResult.ExtractedEdge::targetDistrict)
                .containsExactlyInAnyOrder(
                        "src/types",
                        "src/alpha",
                        "src/beta",
                        "src/gamma",
                        "src/delta",
                        "src/eps",
                        "src/zeta"
                );
    }

    @Test
    void validatesAliasResolutionOnFieldnotesOwnFrontend() throws IOException {
        Path repoRoot = Path.of("..").toAbsolutePath().normalize();
        Path frontendDir = repoRoot.resolve("frontend");
        assertThat(frontendDir.resolve("tsconfig.json")).exists();

        Map<String, String> files = new LinkedHashMap<>();
        files.put("fieldnotes-sha/frontend/tsconfig.json", Files.readString(frontendDir.resolve("tsconfig.json")));
        try (Stream<Path> walk = Files.walk(frontendDir.resolve("src"))) {
            for (Path p : walk.filter(Files::isRegularFile).sorted().toList()) {
                String rel = repoRoot.relativize(p).toString().replace('\\', '/');
                files.put("fieldnotes-sha/" + rel, Files.readString(p));
            }
        }

        TarballDependencyParser.DetailedParseResult detailed = parser.parseDetailed(createTarGz(files));
        TarballDependencyParser.TsAliasStats stats = detailed.tsAliasStats();
        System.out.println("FIELDNOTES_FRONTEND_VALIDATION: " + stats
                + " | crossDistrictEdges=" + detailed.result().edges().size()
                + " | unresolvedInternalImports=" + detailed.result().unresolvedInternalImports());

        assertThat(stats.configsLoaded()).isEqualTo(1);
        assertThat(stats.aliasImportsDiscovered()).isEqualTo(76);
        assertThat(stats.aliasImportsResolved()).isEqualTo(76);
        assertThat(stats.aliasImportsUnresolved()).isZero();
        assertThat(stats.baseUrlImportsResolved()).isZero();
        assertThat(stats.relativeImportsResolved()).isEqualTo(10);
        assertThat(stats.relativeImportsUnresolved()).isZero();
        // './globals.css' in frontend/src/app/layout.tsx is recognized as a static asset import
        assertThat(stats.assetImportsIgnored()).isEqualTo(1);
        assertThat(detailed.result().unresolvedInternalImports()).isZero();
        // All frontend/src/** files currently share district key "frontend" in DistrictPathClassifier
        assertThat(detailed.result().edges()).isEmpty();
    }

    @Test
    void separatesBaseUrlStatisticsFromPathAliasStatistics() throws IOException {
        byte[] tarGz = createTarGz(Map.of(
                "app/tsconfig.json",
                """
                {
                  "compilerOptions": {
                    "baseUrl": "src",
                    "paths": {
                      "@ui/*": ["ui/*"]
                    }
                  }
                }
                """,
                "app/src/pages/Home.tsx",
                """
                import { Button } from '@ui/Button';
                import { format } from 'utils/format';
                import { missing } from '@ui/Missing';
                import React from 'react';
                export const Home = () => [Button, format, missing, React];
                """,
                "app/src/ui/Button.tsx", "export const Button = () => null;\n",
                "app/src/utils/format.ts", "export const format = (s: string) => s;\n"
        ));

        TarballDependencyParser.DetailedParseResult detailed = parser.parseDetailed(tarGz);
        TarballDependencyParser.TsAliasStats stats = detailed.tsAliasStats();

        assertThat(stats.aliasImportsDiscovered()).isEqualTo(2);
        assertThat(stats.aliasImportsResolved()).isEqualTo(1);
        assertThat(stats.aliasImportsUnresolved()).isEqualTo(1);
        assertThat(stats.aliasImportsResolved()).isLessThanOrEqualTo(stats.aliasImportsDiscovered());
        assertThat(stats.baseUrlImportsResolved()).isEqualTo(1);
        assertThat(stats.externalImportsIgnored()).isEqualTo(1);
        assertThat(detailed.result().unresolvedInternalImports()).isEqualTo(1);
        assertThat(detailed.result().edges())
                .extracting(TarballParseResult.ExtractedEdge::targetDistrict)
                .containsExactlyInAnyOrder("src/ui", "src/utils");
    }

    @Test
    void handlesBlockCommentsBetweenTokensBomConfigsAndSharedParentMemoization() throws IOException {
        Map<String, String> files = new LinkedHashMap<>();
        // UTF-8 BOM + JSONC comments + trailing commas in shared base config
        files.put("mono/tsconfig.base.json", "\uFEFF" + """
                {
                  // Shared root base config
                  "compilerOptions": {
                    "baseUrl": ".",
                    "paths": {
                      "@shared/*": ["packages/shared/src/*",],
                    },
                  },
                }
                """);
        files.put("mono/packages/web/tsconfig.json", "\uFEFF{ \"extends\": \"../../tsconfig.base.json\", }");
        files.put("mono/packages/api/tsconfig.json", "{ \"extends\": \"../../tsconfig.base.json\" }");
        files.put("mono/packages/admin/tsconfig.json", "{ \"extends\": \"../../tsconfig.base.json\" }");

        // Block comments directly between tokens (no spaces around them)
        files.put("mono/packages/web/src/App.tsx",
                "import/*c*/{ format }/*c*/from/*c*/'@shared/format';\nexport const App = () => format;\n");
        files.put("mono/packages/api/src/index.ts",
                "import { format } from '@shared/format';\nexport default format;\n");
        files.put("mono/packages/admin/src/index.ts",
                "import { format } from '@shared/format';\nexport default format;\n");
        files.put("mono/packages/shared/src/format.ts",
                "export const format = (s: string) => s;\n");

        TarballDependencyParser.DetailedParseResult detailed = parser.parseDetailed(createTarGz(files));
        TarballDependencyParser.TsAliasStats stats = detailed.tsAliasStats();

        assertThat(stats.configsLoaded()).isEqualTo(3);
        // 3 child configs + 1 shared base config parsed ONLY ONCE (memoized, not 6!)
        assertThat(stats.configFilesParsed()).isEqualTo(4);
        assertThat(stats.aliasImportsDiscovered()).isEqualTo(3);
        assertThat(stats.aliasImportsResolved()).isEqualTo(3);
        assertThat(stats.aliasImportsUnresolved()).isZero();
        assertThat(detailed.result().edges()).anySatisfy(e -> {
            assertThat(e.sourceDistrict()).isEqualTo("packages/web");
            assertThat(e.targetDistrict()).isEqualTo("packages/shared");
        });
    }

    @Test
    void marksCyclicBrokenExtendsInvalidAndDoesNotRetainInheritedBaseUrlOnInvalidChild() throws IOException {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("repo/tsconfig.base.json", """
                {
                  "compilerOptions": {
                    "baseUrl": "shared"
                  }
                }
                """);
        // Invalid/escaping child baseUrl must NOT inherit parent's 'shared' baseUrl
        files.put("repo/packages/badbase/tsconfig.json", """
                {
                  "extends": "../../tsconfig.base.json",
                  "compilerOptions": {
                    "baseUrl": "../../../outside"
                  }
                }
                """);
        files.put("repo/packages/badbase/src/index.ts",
                "import { helper } from 'helper';\nexport default helper;\n");
        files.put("repo/shared/helper.ts", "export const helper = 1;\n");

        // Cyclic extends must produce valid=false (not counted in configsLoaded)
        files.put("repo/packages/cyc/tsconfig.json", "{ \"extends\": \"./tsconfig.a.json\" }");
        files.put("repo/packages/cyc/tsconfig.a.json", "{ \"extends\": \"./tsconfig.json\" }");
        files.put("repo/packages/cyc/src/index.ts", "export const a = 1;\n");

        // Broken missing local extends must also produce valid=false
        files.put("repo/packages/broken/tsconfig.json", "{ \"extends\": \"./missing.json\" }");
        files.put("repo/packages/broken/src/index.ts", "export const b = 1;\n");

        TarballDependencyParser.DetailedParseResult detailed = parser.parseDetailed(createTarGz(files));
        TarballDependencyParser.TsAliasStats stats = detailed.tsAliasStats();

        // Only packages/badbase is structurally loaded; cyclic & broken MUST NOT be counted as valid
        assertThat(stats.configsDiscovered()).isEqualTo(3);
        assertThat(stats.configsLoaded()).isEqualTo(1);
        assertThat(stats.baseUrlImportsResolved()).isZero();
        assertThat(detailed.result().edges()).isEmpty();
        assertThat(stats.configLimitations())
                .anyMatch(s -> s.contains("inherited baseUrl was not retained"))
                .anyMatch(s -> s.contains("cyclic"))
                .anyMatch(s -> s.contains("Unresolved local extends"));
    }

    @Test
    void ignoresImportLikeSyntaxInsideStringsTemplateLiteralsRegexAndHandlesJsxApostrophes() throws IOException {
        byte[] tarGz = createTarGz(Map.of(
                "app/tsconfig.json",
                """
                {
                  "compilerOptions": {
                    "paths": {
                      "@/*": ["./src/*"]
                    }
                  }
                }
                """,
                "app/src/pages/Demo.tsx",
                """
                import type { Item } from '@/types/item';
                import { from } from '@/lib/from';
                const sample = "import { fake } from '@/fake/string'";
                const single = 'export * from "@/fake/single"';
                const doc = `
                  import { tplFake } from '@/fake/template';
                  export { alsoFake } from '../fake/rel';
                `;
                const re = /\\/\\/ import { reFake } from '@\\/fake\\/regex'/;
                const dynInTpl = `${typeof window !== 'undefined' ? '' : ''}`;
                export function Demo(props: { item: Item }) {
                  return <p>Don't panic</p>;
                }
                const load = () => import('@/lazy/panel');
                export { from };
                export const debug = [sample, single, doc, re, dynInTpl, load];
                """,
                "app/src/types/item.ts", "export interface Item { id: string }\n",
                "app/src/lib/from.ts", "export const from = 'ok';\n",
                "app/src/lazy/panel.ts", "export const Panel = () => null;\n"
        ));

        TarballDependencyParser.DetailedParseResult detailed = parser.parseDetailed(tarGz);
        TarballDependencyParser.TsAliasStats stats = detailed.tsAliasStats();

        assertThat(stats.aliasImportsDiscovered()).isEqualTo(3);
        assertThat(stats.aliasImportsResolved()).isEqualTo(3);
        assertThat(stats.aliasImportsUnresolved()).isZero();
        assertThat(detailed.result().unresolvedInternalImports()).isZero();
        assertThat(detailed.result().edges())
                .extracting(TarballParseResult.ExtractedEdge::targetDistrict)
                .containsExactlyInAnyOrder("src/types", "src/lib", "src/lazy");
    }

    @Test
    void excludesKnownStaticAssetsFromUnresolvedImportsWhileKeepingMissingCodeUnresolved() throws IOException {
        byte[] tarGz = createTarGz(Map.of(
                "app/tsconfig.json",
                """
                {
                  "compilerOptions": {
                    "paths": {
                      "@/*": ["./src/*"]
                    }
                  }
                }
                """,
                "app/src/app/layout.tsx",
                """
                import './globals.css';
                import '../styles/theme.scss';
                import logo from '@/assets/logo.svg?url';
                import hero from '../assets/hero.avif';
                import font from '@/fonts/inter.woff2';
                import { missingMod } from '@/lib/missing-module';
                import { missingRel } from '../lib/also-missing';
                export const out = [logo, hero, font, missingMod, missingRel];
                """
        ));

        TarballDependencyParser.DetailedParseResult detailed = parser.parseDetailed(tarGz);
        TarballDependencyParser.TsAliasStats stats = detailed.tsAliasStats();

        assertThat(stats.assetImportsIgnored()).isEqualTo(5);
        assertThat(stats.aliasImportsDiscovered()).isEqualTo(1);
        assertThat(stats.aliasImportsUnresolved()).isEqualTo(1);
        assertThat(stats.relativeImportsUnresolved()).isEqualTo(1);
        assertThat(detailed.result().unresolvedInternalImports()).isEqualTo(2);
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
