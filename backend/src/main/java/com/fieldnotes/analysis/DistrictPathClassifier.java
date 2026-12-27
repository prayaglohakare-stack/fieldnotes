package com.fieldnotes.analysis;

import java.util.Arrays;
import java.util.Set;

/**
 * Maps repository-relative file paths to meaningful architectural district keys.
 * Unwraps deeply nested JVM package wrappers (e.g. src/main/java/io/jenkins/plugins/harbor/client)
 * so districts reflect actual modules rather than boilerplate prefixes.
 */
public final class DistrictPathClassifier {

    public enum DistrictKind {
        SOURCE, TEST, RESOURCES, DOCS, INFRA, ROOT
    }

    public record ClassifiedDistrict(
            String key,
            String displayName,
            String pathPrefix,
            DistrictKind kind
    ) {
    }

    private static final Set<String> DOC_DIRS = Set.of("docs", "doc", "documentation", "guides", "adr", "rfcs");
    private static final Set<String> INFRA_DIRS = Set.of(".github", ".mvn", ".circleci", "docker", "k8s", "deploy", "infra", "scripts", "ci");
    private static final Set<String> TEST_DIRS = Set.of("test", "tests", "__tests__", "spec", "e2e", "it");
    private static final Set<String> GENERIC_WRAPPER_SEGMENTS = Set.of("src", "main", "java", "kotlin", "scala", "groovy", "lib", "app", "pkg", "internal", "cmd");
    private static final Set<String> MONOREPO_ROOT_SEGMENTS = Set.of("packages", "apps", "services", "modules", "crates", "libs", "plugins", "workspaces");

    private DistrictPathClassifier() {
    }

    public static ClassifiedDistrict classify(String rawPath) {
        if (rawPath == null || rawPath.isBlank()) {
            return new ClassifiedDistrict("root", "Root", "", DistrictKind.ROOT);
        }
        String path = rawPath.replace('\\', '/').replaceAll("^/+", "");
        String[] parts = path.split("/");
        if (parts.length == 1) {
            return new ClassifiedDistrict("root", "Root", "", DistrictKind.ROOT);
        }

        String lowerFirst = parts[0].toLowerCase();
        if (DOC_DIRS.contains(lowerFirst)) {
            return new ClassifiedDistrict(parts[0], title(parts[0]), parts[0], DistrictKind.DOCS);
        }
        if (INFRA_DIRS.contains(lowerFirst)) {
            return new ClassifiedDistrict(parts[0], parts[0].startsWith(".") ? parts[0] : title(parts[0]), parts[0], DistrictKind.INFRA);
        }
        if (TEST_DIRS.contains(lowerFirst)) {
            return new ClassifiedDistrict(parts[0], title(parts[0]), parts[0], DistrictKind.TEST);
        }

        // Maven / Gradle standard layout: src/test/...
        if (parts.length >= 2 && "src".equalsIgnoreCase(parts[0])) {
            String second = parts[1].toLowerCase();
            if ("test".equals(second)) {
                return new ClassifiedDistrict("src/test", "Tests", "src/test", DistrictKind.TEST);
            }
            if ("main".equals(second) && parts.length >= 3) {
                String third = parts[2].toLowerCase();
                if ("resources".equals(third)) {
                    return new ClassifiedDistrict("src/main/resources", "Resources", "src/main/resources", DistrictKind.RESOURCES);
                }
                if ("webapp".equals(third)) {
                    return new ClassifiedDistrict("src/main/webapp", "Web Assets", "src/main/webapp", DistrictKind.RESOURCES);
                }
                if ("java".equals(third) || "kotlin".equals(third) || "scala".equals(third) || "groovy".equals(third)) {
                    return classifyJvmPackage(parts, 3);
                }
            }
            if (parts.length >= 3) {
                String sub = parts[1];
                return new ClassifiedDistrict("src/" + sub, title(sub), "src/" + sub, DistrictKind.SOURCE);
            }
            return new ClassifiedDistrict("src", "Source", "src", DistrictKind.SOURCE);
        }

        // Multi-module, monorepo workspace, or general source layout: <dir>/<subdir>
        if (parts.length >= 3 && (GENERIC_WRAPPER_SEGMENTS.contains(lowerFirst) || MONOREPO_ROOT_SEGMENTS.contains(lowerFirst))) {
            return new ClassifiedDistrict(parts[0] + "/" + parts[1], title(parts[1]), parts[0] + "/" + parts[1], DistrictKind.SOURCE);
        }

        // Top-level directory district (handles multi-package repos, frontend/backend, etc.)
        return new ClassifiedDistrict(parts[0], title(parts[0]), parts[0], DistrictKind.SOURCE);
    }

    private static ClassifiedDistrict classifyJvmPackage(String[] parts, int startIdx) {
        // Skip common reverse-DNS prefixes like io/jenkins/plugins/<project> or com/example/<app>
        int dirEnd = parts.length - 1; // exclude filename
        if (dirEnd <= startIdx) {
            return new ClassifiedDistrict("src/main/java", "Core", "src/main/java", DistrictKind.SOURCE);
        }
        int depth = dirEnd - startIdx;
        if (depth >= 4 && isReverseDnsRoot(parts[startIdx])) {
            // Find the module root (4th segment, e.g. harbor) and group by its immediate child package
            int moduleRootIdx = startIdx + 3;
            if (dirEnd == moduleRootIdx + 1) {
                String root = parts[moduleRootIdx];
                String prefix = String.join("/", Arrays.copyOfRange(parts, 0, moduleRootIdx + 1));
                return new ClassifiedDistrict(root + "/core", title(root) + " Core", prefix, DistrictKind.SOURCE);
            }
            String root = parts[moduleRootIdx];
            String child = parts[moduleRootIdx + 1];
            String prefix = String.join("/", Arrays.copyOfRange(parts, 0, moduleRootIdx + 2));
            return new ClassifiedDistrict(root + "/" + child, title(child), prefix, DistrictKind.SOURCE);
        }
        if (depth >= 3 && isReverseDnsRoot(parts[startIdx])) {
            String root = parts[startIdx + 2];
            String prefix = String.join("/", Arrays.copyOfRange(parts, 0, startIdx + 3));
            return new ClassifiedDistrict(root, title(root), prefix, DistrictKind.SOURCE);
        }
        String pkg = parts[startIdx];
        String prefix = String.join("/", Arrays.copyOfRange(parts, 0, startIdx + 1));
        return new ClassifiedDistrict(pkg, title(pkg), prefix, DistrictKind.SOURCE);
    }

    private static boolean isReverseDnsRoot(String segment) {
        String s = segment.toLowerCase();
        return s.equals("com") || s.equals("org") || s.equals("io") || s.equals("net")
                || s.equals("dev") || s.equals("me") || s.equals("app") || s.equals("edu") || s.equals("gov");
    }

    private static String title(String segment) {
        if (segment == null || segment.isBlank()) {
            return "Root";
        }
        String clean = segment.replace('-', ' ').replace('_', ' ');
        return Character.toUpperCase(clean.charAt(0)) + clean.substring(1);
    }
}
