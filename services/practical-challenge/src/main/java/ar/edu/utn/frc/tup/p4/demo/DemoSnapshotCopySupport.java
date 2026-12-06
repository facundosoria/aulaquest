package ar.edu.utn.frc.tup.p4.demo;

import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ChallengeTemplateNotReadyException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Snapshot, scaffold and sanitizing support for the demo Git provider.
 */
final class DemoSnapshotCopySupport {

    /**
     * Local JavaScript base supplied by demo mode.
     */
    private static final String JAVASCRIPT_BASE_TEMPLATE = "demo://git/base-template-javascript";

    /**
     * Path segment that marks the files only the challenge creator sees.
     */
    private static final String TESTS_DIRECTORY = "tests";

    private DemoSnapshotCopySupport() {
    }

    /**
     * Supplies the local JavaScript base without contacting a Git host.
     * @param repository requested base
     * @return starter files, or the existing empty Java fallback
     */
    static Map<String, String> baseFiles(String repository) {
        if (JAVASCRIPT_BASE_TEMPLATE.equals(repository)) {
            Map<String, String> files = new LinkedHashMap<>();
            for (String file : List.of("package.json", "package-lock.json", "README.md", "index.html",
                    "src/index.js", "src/style.css", "vitest.config.js", "visible/index.test.js",
                    "tests/hidden/index.spec.js")) {
                files.put(file, readDemoFile(file));
            }
            return files;
        }
        return Map.of();
    }

    /**
     * Starter files of a generated template, with scaffolding for empty bases.
     * @param repository requested base
     * @return the base files, or the README scaffolding for an empty base
     */
    static Map<String, String> templateFiles(String repository) {
        Map<String, String> files = baseFiles(repository);
        return files.isEmpty() ? Map.of("README.md", "# Exercise template\n") : files;
    }

    /**
     * Reads a complete immutable template snapshot or fails closed.
     * @param repository the source repository, or null when unknown
     * @param commitSha the immutable template commit
     * @return the complete snapshot
     */
    static Map<String, String> requireSnapshot(DemoGitProviderAdapter.DemoRepository repository,
            String commitSha) {
        Map<String, String> snapshot = repository == null ? null : repository.commitSnapshot(commitSha);
        if (snapshot == null) {
            throw new ChallengeTemplateNotReadyException("The demo template snapshot is unavailable");
        }
        return snapshot;
    }

    /**
     * Requires an exact ownership marker before reusing a repository.
     * @param marker marker stored with the repository
     * @param prefix required marker prefix
     */
    static void requireMarker(String marker, String prefix) {
        if (marker == null || marker.isBlank() || !marker.startsWith(prefix)) {
            throw new WorkspaceNotConfiguredException("The demo repository ownership marker is required");
        }
    }

    static List<WorkspaceFile> visibleFiles(DemoGitProviderAdapter.DemoRepository repository, String ref,
            String editorRoot, boolean includeTestArtifacts) {
        return filesAt(repository, ref).entrySet().stream()
                .filter(entry -> isVisible(entry.getKey(), editorRoot, includeTestArtifacts))
                .map(entry -> new WorkspaceFile(entry.getKey(), entry.getValue()))
                .toList();
    }

    /**
     * Projects every file of a reference without sanitizing.
     * @param repository the demo repository, or null when unknown
     * @param ref commit sha or branch
     * @return all files
     */
    static List<WorkspaceFile> allFiles(DemoGitProviderAdapter.DemoRepository repository, String ref) {
        return filesAt(repository, ref).entrySet().stream()
                .map(entry -> new WorkspaceFile(entry.getKey(), entry.getValue()))
                .toList();
    }

    private static Map<String, String> filesAt(DemoGitProviderAdapter.DemoRepository repository, String ref) {
        return Optional.ofNullable(repository)
                .flatMap(known -> known.filesAt(ref))
                .orElse(Map.of());
    }

    private static String readDemoFile(String file) {
        try {
            return new ClassPathResource("demo/javascript/" + file).getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException failure) {
            throw new UncheckedIOException("Cannot read the demo JavaScript template", failure);
        }
    }

    private static boolean isVisible(String path, String editorRoot, boolean includeTestArtifacts) {
        String normalized = path.replace('\\', '/');
        boolean insideEditorRoot = editorRoot == null || editorRoot.isBlank()
                || normalized.equals(editorRoot) || normalized.startsWith(editorRoot + "/");
        return insideEditorRoot && (includeTestArtifacts
                || !hasTestsSegment(normalized)
                && !normalized.startsWith("src/test/java/ar/edu/utn/hidden/"));
    }

    private static boolean hasTestsSegment(String path) {
        return Arrays.stream(path.split("/")).anyMatch(TESTS_DIRECTORY::equalsIgnoreCase);
    }
}
