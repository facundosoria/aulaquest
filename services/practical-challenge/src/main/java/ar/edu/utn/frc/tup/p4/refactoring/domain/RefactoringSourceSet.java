package ar.edu.utn.frc.tup.p4.refactoring.domain;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ProjectLayout;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collection;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * The two views of a refactoring template or submission that the flow needs: the files whose
 * maintainability is measured, and the files that identify the starter for baseline reuse.
 *
 * <p>Tests, the statement and the readme never identify a baseline: a statement-only or readme-only
 * commit must reuse the existing run. Every other non-test file of the main branch does identify it,
 * so a change to the project descriptor or the build configuration requests a new baseline.
 */
@SuppressWarnings("PMD.CommentSize")
public final class RefactoringSourceSet {

    /** Statement file, relative to the editor root. */
    static final String STATEMENT_FILE = "consigna.md";

    /** Tests wrapper root, whose files belong to the tests branch. */
    private static final String TESTS_ROOT = "tests/";

    /** Java test source segment, kept as a safety net for legacy layouts. */
    private static final String JAVA_TEST_SEGMENT = "/src/test/";

    private RefactoringSourceSet() {
    }

    /**
     * The files whose source is parsed for complexity and style.
     * @param layout the challenge language layout
     * @param files the template or submission files
     * @return the analysis files, sorted by path
     */
    public static List<WorkspaceFile> analysisFiles(ProjectLayout layout, List<WorkspaceFile> files) {
        return safe(files).stream()
                .filter(file -> file.path() != null && file.content() != null)
                .filter(file -> layout.isSourceFile(file.path()))
                .filter(file -> !isTestPath(layout, file.path()))
                .sorted(Comparator.comparing(WorkspaceFile::path))
                .toList();
    }

    /**
     * The source files whose text is parsed, from a list of engine source files.
     * @param layout the challenge language layout
     * @param files the engine source files
     * @return the analysis files, in the input order
     */
    public static List<SourceFile> analysisSourceFiles(ProjectLayout layout, List<SourceFile> files) {
        return safeSources(files).stream()
                .filter(file -> file.getPath() != null)
                .filter(file -> layout.isSourceFile(file.getPath()))
                .filter(file -> !isTestPath(layout, file.getPath()))
                .toList();
    }

    /**
     * The files that identify the starter for baseline reuse.
     * @param layout the challenge language layout
     * @param files the template files
     * @return the identity files, sorted by path
     */
    public static List<WorkspaceFile> identityFiles(ProjectLayout layout, List<WorkspaceFile> files) {
        return safe(files).stream()
                .filter(file -> file.path() != null)
                .filter(file -> !isTestPath(layout, file.path()))
                .filter(file -> !isStatement(file.path()))
                .filter(file -> !isReadme(layout, file.path()))
                .sorted(Comparator.comparing(WorkspaceFile::path))
                .toList();
    }

    /**
     * Whether any of the changed paths belongs to the starter identity.
     * @param layout the challenge language layout
     * @param paths changed repository paths
     * @return true when the starter source hash could change
     */
    public static boolean changesIdentity(ProjectLayout layout, Collection<String> paths) {
        return paths != null && paths.stream()
                .filter(Objects::nonNull)
                .anyMatch(path -> !isTestPath(layout, path)
                        && !isStatement(path)
                        && !isReadme(layout, path));
    }

    /**
     * Whether the starter identity changes between two versions of the template files.
     * @param layout the challenge language layout
     * @param before the current template files
     * @param after the files the save will leave in the template
     * @return true when the identity hash differs
     */
    public static boolean identityChanged(ProjectLayout layout, List<WorkspaceFile> before,
            List<WorkspaceFile> after) {
        return !sourceHash(layout, before).equals(sourceHash(layout, after));
    }

    /**
     * Deterministic hash of the identity files.
     * @param layout the challenge language layout
     * @param files the template files
     * @return the SHA-256 of the sorted paths and contents
     */
    public static String sourceHash(ProjectLayout layout, List<WorkspaceFile> files) {
        MessageDigest digest = sha256();
        for (WorkspaceFile file : identityFiles(layout, files)) {
            digest.update(file.path().getBytes(StandardCharsets.UTF_8));
            digest.update((byte) 0);
            String content = file.content() == null ? "" : file.content();
            digest.update(content.getBytes(StandardCharsets.UTF_8));
            digest.update((byte) 0);
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    /**
     * Whether a path belongs to a test tree of the layout.
     * @param layout the challenge language layout
     * @param path the repository path
     * @return true for a hidden or visible test source
     */
    public static boolean isTestPath(ProjectLayout layout, String path) {
        if (path == null) {
            return false;
        }
        String normalized = normalize(path);
        String rooted = "/" + normalized;
        String lower = rooted.toLowerCase(Locale.ROOT);
        return lower.startsWith("/" + TESTS_ROOT)
                || lower.contains("/" + TESTS_ROOT)
                || lower.contains(JAVA_TEST_SEGMENT)
                || rooted.startsWith("/" + normalize(layout.hiddenTestsRoot()) + "/")
                || rooted.startsWith("/" + normalize(layout.visibleTestsDirectory()) + "/")
                || layout.isTestSourceName(normalized);
    }

    private static boolean isStatement(String path) {
        String normalized = normalize(path);
        return STATEMENT_FILE.equals(normalized) || normalized.endsWith("/" + STATEMENT_FILE);
    }

    private static boolean isReadme(ProjectLayout layout, String path) {
        String normalized = normalize(path);
        String readme = normalize(layout.readme());
        return !readme.isBlank() && (readme.equals(normalized) || normalized.endsWith("/" + readme));
    }

    private static String normalize(String path) {
        return path.replace('\\', '/');
    }

    private static List<WorkspaceFile> safe(List<WorkspaceFile> files) {
        return files == null ? List.of() : files;
    }

    private static List<SourceFile> safeSources(List<SourceFile> files) {
        return files == null ? List.of() : files;
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException missing) {
            throw new IllegalStateException("SHA-256 is not available", missing);
        }
    }
}
