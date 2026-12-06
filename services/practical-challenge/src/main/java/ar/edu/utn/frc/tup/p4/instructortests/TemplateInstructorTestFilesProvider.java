package ar.edu.utn.frc.tup.p4.instructortests;

import ar.edu.utn.frc.tup.p4.sandbox.FileContent;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaScriptProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ProjectLayout;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Supplies the instructor's test files of a challenge from its exercise
 * template repository, which is their single store. Local evaluation receives
 * Java test sources, while Sandbox dispatch receives the complete {@code tests/}
 * wrapper, including its grading configuration, unchanged.
 */
@Component
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class TemplateInstructorTestFilesProvider implements InstructorTestFilesProvider {

    /**
     * Extension of a JUnit test source.
     */
    private static final String JAVA_SOURCE_SUFFIX = ".java";

    /**
     * Segment that separates editor-root legacy paths from authored tests.
     */
    private static final String TESTS_SEGMENT = "/tests/";

    /**
     * Root of the non-root wrapper Sandbox overlays onto the student project.
     */
    private static final String TESTS_WRAPPER_ROOT = "tests/";

    /** Package path where private evaluation test sources are stored. */
    private static final String HIDDEN_TEST_SOURCE_ROOT = "src/test/java/ar/edu/utn/hidden/";

    /** Hidden refactoring policy, which the platform applies and the runner never executes. */
    private static final String REFACTORING_POLICY = "refactoring.yml";

    /**
     * Reads the template content of a challenge.
     */
    private final WorkspaceService workspaceService;

    /**
     * {@inheritDoc}
     */
    @Override
    public List<FileContent> fetchTestFiles(String practicalChallengeId) {
        return workspaceService.getTemplateTestFiles(practicalChallengeId).stream()
                .filter(TemplateInstructorTestFilesProvider::isJavaTestSource)
                .map(file -> FileContent.builder()
                        .path(localRunnerPath(file.path()))
                        .content(file.content())
                        .build())
                .toList();
    }

    /** {@inheritDoc} */
    @Override
    public List<FileContent> fetchPinnedTestFiles(String challengeId, String templateSha, String testsSha) {
        if (testsSha == null || testsSha.isBlank()) {
            throw new IllegalArgumentException("An immutable tests commit is required");
        }
        return workspaceService.readInlineTemplate(challengeId, templateSha, testsSha).hiddenFiles().stream()
                .filter(TemplateInstructorTestFilesProvider::isJavaTestSource)
                .map(file -> FileContent.builder().path(localRunnerPath(file.path())).content(file.content()).build())
                .toList();
    }

    /** {@inheritDoc} */
    @Override
    public List<FileContent> fetchPinnedTestFiles(String challengeId, String templateSha, String testsSha,
            ProgrammingLanguage language, ProjectLayout layout) {
        if (language == ProgrammingLanguage.JAVA) {
            return fetchPinnedTestFiles(challengeId, templateSha, testsSha);
        }
        if (testsSha == null || testsSha.isBlank()) {
            throw new IllegalArgumentException("An immutable tests commit is required");
        }
        return workspaceService.readInlineTemplate(challengeId, templateSha, testsSha).hiddenFiles().stream()
                .filter(file -> file.path() != null && layout.isTestSourceName(file.path()))
                .map(file -> FileContent.builder()
                        .path(nodePinnedPath(file.path()))
                        .content(file.content())
                        .build())
                .toList();
    }

    /** {@inheritDoc} */
    @Override
    public List<FileContent> fetchLocalTestFiles(String practicalChallengeId, ProgrammingLanguage language) {
        if (language != ProgrammingLanguage.JAVASCRIPT) {
            return fetchTestFiles(practicalChallengeId);
        }
        return workspaceService.getLocalTemplateTestFiles(practicalChallengeId, language).stream()
                .filter(TemplateInstructorTestFilesProvider::isNodeTestFile)
                .map(file -> FileContent.builder().path(nodePath(file.path())).content(file.content()).build())
                .toList();
    }

    /** {@inheritDoc} */
    @Override
    public List<FileContent> fetchSandboxTestFiles(String practicalChallengeId) {
        return workspaceService.getTemplateTestFiles(practicalChallengeId).stream()
                .filter(TemplateInstructorTestFilesProvider::isSandboxTestFile)
                .map(file -> FileContent.builder().path(sandboxPath(file.path())).content(file.content()).build())
                .toList();
    }

    /**
     * Whether a file belongs to the wrapped suite or is a legacy JUnit test source.
     * @param file the repository file
     * @return {@code true} for Sandbox wrapper files and legacy Java tests
     */
    private static boolean isJavaTestSource(WorkspaceFile file) {
        if (file.path() == null) {
            return false;
        }
        String normalized = file.path().replace('\\', '/');
        return normalized.endsWith(JAVA_SOURCE_SUFFIX)
                && (normalized.startsWith(TESTS_WRAPPER_ROOT)
                || normalized.contains(TESTS_SEGMENT)
                || normalized.contains("/" + HIDDEN_TEST_SOURCE_ROOT)
                || normalized.startsWith(HIDDEN_TEST_SOURCE_ROOT));
    }

    private static boolean isNodeTestFile(WorkspaceFile file) {
        if (file.path() == null) {
            return false;
        }
        String path = nodePath(file.path());
        return path.startsWith(JavaScriptProjectLayout.INSTANCE.hiddenTestsRoot() + "/")
                || path.startsWith(JavaScriptProjectLayout.INSTANCE.visibleTestsDirectory() + "/");
    }

    private static String nodePinnedPath(String path) {
        String normalized = path.replace('\\', '/');
        return normalized.startsWith(TESTS_WRAPPER_ROOT) ? normalized : TESTS_WRAPPER_ROOT + normalized;
    }

    private static String nodePath(String path) {
        String normalized = path.replace('\\', '/');
        for (String root : List.of(JavaScriptProjectLayout.INSTANCE.hiddenTestsRoot(),
                JavaScriptProjectLayout.INSTANCE.visibleTestsDirectory())) {
            int index = normalized.indexOf("/" + root + "/");
            if (index >= 0) {
                return normalized.substring(index + 1);
            }
        }
        return normalized;
    }

    private static boolean isSandboxTestFile(WorkspaceFile file) {
        if (file.path() == null) {
            return false;
        }
        String normalized = file.path().replace('\\', '/');
        if (REFACTORING_POLICY.equals(normalized)
                || (TESTS_WRAPPER_ROOT + REFACTORING_POLICY).equals(normalized)) {
            return false;
        }
        return normalized.startsWith(TESTS_WRAPPER_ROOT) || normalized.contains(TESTS_SEGMENT);
    }

    private static String sandboxPath(String path) {
        String normalized = path.replace('\\', '/');
        if (normalized.startsWith(TESTS_WRAPPER_ROOT)) {
            return normalized;
        }
        int testsIndex = normalized.indexOf(TESTS_SEGMENT);
        if (testsIndex >= 0) {
            String relativeTestsPath = normalized.substring(testsIndex + TESTS_SEGMENT.length());
            String legacyPrivate = "private/";
            if (relativeTestsPath.startsWith(legacyPrivate)) {
                return TESTS_WRAPPER_ROOT + HIDDEN_TEST_SOURCE_ROOT + relativeTestsPath.substring(legacyPrivate.length());
            }
            String legacyPublic = "public/";
            if (relativeTestsPath.startsWith(legacyPublic)
                    && relativeTestsPath.substring(legacyPublic.length()).endsWith(JAVA_SOURCE_SUFFIX)) {
                return TESTS_WRAPPER_ROOT + "src/test/java/ar/edu/utn/visible/"
                        + relativeTestsPath.substring(legacyPublic.length());
            }
        }
        return TESTS_WRAPPER_ROOT + normalized;
    }

    /**
     * Maps a repository path under the tests tree to the path the test source
     * takes in the runnable project, keeping its folders below the tests tree.
     * @param path the repository path of the test source
     * @return the runnable path
     */
    private static String localRunnerPath(String path) {
        String normalized = path.replace('\\', '/');
        if (normalized.startsWith(TESTS_WRAPPER_ROOT)) {
            return normalized.substring(TESTS_WRAPPER_ROOT.length());
        }
        if (normalized.startsWith(HIDDEN_TEST_SOURCE_ROOT)) {
            return normalized;
        }
        String directHiddenMarker = "/" + HIDDEN_TEST_SOURCE_ROOT;
        int directHiddenIndex = normalized.indexOf(directHiddenMarker);
        if (directHiddenIndex >= 0) {
            return normalized.substring(directHiddenIndex + 1);
        }
        if (normalized.startsWith(TESTS_WRAPPER_ROOT)) {
            return normalized.substring(TESTS_WRAPPER_ROOT.length());
        }
        String testSourceMarker = "/src/test/java/";
        int testSourceIndex = normalized.indexOf(testSourceMarker);
        if (testSourceIndex >= 0) {
            return "src/test/java/" + normalized.substring(testSourceIndex + testSourceMarker.length());
        }
        int marker = normalized.lastIndexOf(TESTS_SEGMENT);
        return "src/test/java/" + normalized.substring(marker + TESTS_SEGMENT.length());
    }
}
