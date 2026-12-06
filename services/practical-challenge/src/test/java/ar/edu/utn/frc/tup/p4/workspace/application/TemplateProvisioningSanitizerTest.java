package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.workspace.domain.CommitCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitResult;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.PreparedCommit;
import ar.edu.utn.frc.tup.p4.workspace.domain.ResolvedGitRef;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TemplateProvisioningSanitizerTest {

    private static final String REPO = "org/challenge-template";
    private static final String MAIN = "main-original";
    private static final String TESTS = "tests-original";
    private final GitProviderPort provider = mock(GitProviderPort.class);
    private final GitCourseConfig config = new GitCourseConfig(GitProviderType.GITHUB, "org", "https://api.github.com");
    private final WorkspaceGitProperties properties = new WorkspaceGitProperties();
    private final TemplateProvisioningSanitizer sanitizer = new TemplateProvisioningSanitizer(properties);
    private final Map<String, String> heads = new LinkedHashMap<>();
    private final Map<String, List<WorkspaceFile>> commits = new LinkedHashMap<>();
    private final List<String> moves = new ArrayList<>();
    private static final WorkspaceFile SOURCE = new WorkspaceFile("src/index.js", "export const add = (a,b) => a+b;");
    private static final WorkspaceFile HIDDEN = new WorkspaceFile("tests/hidden/index.spec.js",
            "import { add } from '../../src/index.js'; // private assertions");
    private static final WorkspaceFile README = new WorkspaceFile("README.md", "Public instructions");

    @BeforeEach
    void setUp() {
        properties.setEditorRoot("");
        heads.put("main", MAIN);
        heads.put("tests", TESTS);
        commits.put(MAIN, List.of(SOURCE, HIDDEN, README));
        commits.put(TESTS, List.of(README));
        when(provider.supportsPreparedRefUpdate()).thenReturn(true);
        when(provider.resolveRef(eq(config), eq(REPO), anyString())).thenAnswer(invocation -> {
            String ref = invocation.getArgument(2);
            return new ResolvedGitRef(heads.getOrDefault(ref, ref), "tree");
        });
        when(provider.getRepositoryFiles(eq(config), eq(REPO), anyString())).thenAnswer(invocation ->
                commits.get(invocation.<String>getArgument(2)));
        when(provider.prepareCommit(eq(config), eq(REPO), anyString(), any())).thenAnswer(invocation -> {
            String base = invocation.getArgument(2);
            CommitCommand command = invocation.getArgument(3);
            Map<String, WorkspaceFile> files = new LinkedHashMap<>();
            commits.get(base).forEach(file -> files.put(file.path(), file));
            command.deletedPaths().forEach(files::remove);
            command.files().forEach(file -> files.put(file.path(), file));
            String sha = "prepared-" + commits.size();
            commits.put(sha, List.copyOf(files.values()));
            return new PreparedCommit(sha, base);
        });
        when(provider.updateRefCas(eq(config), eq(REPO), anyString(), anyString(), anyString()))
                .thenAnswer(invocation -> {
                    String branch = invocation.getArgument(2);
                    if (!heads.get(branch).equals(invocation.getArgument(3))) {
                        throw new RepositoryConflictException("CAS conflict");
                    }
                    String sha = invocation.getArgument(4);
                    heads.put(branch, sha);
                    moves.add(branch);
                    return new CommitResult(sha, "main", java.time.Instant.EPOCH);
                });
    }

    @Test
    void javascriptPreservesExactPathsAndImportsBeforeRemovingPrivateFiles() {
        WorkspaceFile publicTest = new WorkspaceFile("visible/index.test.js", "public assertions");
        WorkspaceFile grading = new WorkspaceFile("grading.yml", "private grading configuration");
        commits.put(MAIN, List.of(SOURCE, README, publicTest, HIDDEN, grading));

        var result = sanitizer.sanitize(provider, config, REPO, () -> true);

        assertThat(moves).containsExactly("tests", "main");
        assertThat(commits.get(result.mainSha())).containsExactly(SOURCE, README, publicTest);
        assertThat(commits.get(result.testsSha())).contains(HIDDEN,
                new WorkspaceFile("tests/grading.yml", grading.content()));
        assertThat(result.mainSha()).isNotEqualTo(MAIN).isEqualTo(heads.get("main"));
        assertThat(commits.get(MAIN)).contains(HIDDEN, grading);
    }

    @Test
    void inheritedTestsAreVerifiedWithoutWritingThemAgain() {
        commits.put(TESTS, commits.get(MAIN));
        sanitizer.sanitize(provider, config, REPO, () -> true);
        assertThat(moves).containsExactly("main");
        assertThat(commits.get(heads.get("tests"))).contains(HIDDEN);
    }

    @Test
    void failedPreservationNeverDeletesMain() {
        when(provider.updateRefCas(eq(config), eq(REPO), eq("tests"), anyString(), anyString()))
                .thenThrow(new ProviderTransientException("tests write failed"));
        assertThatThrownBy(() -> sanitizer.sanitize(provider, config, REPO, () -> true))
                .isInstanceOf(ProviderTransientException.class);
        assertThat(heads.get("main")).isEqualTo(MAIN);
        verify(provider, never()).updateRefCas(eq(config), eq(REPO), eq("main"), anyString(), anyString());
    }

    @Test
    void incorrectPreservationReadbackNeverDeletesMain() {
        doAnswer(invocation -> {
            commits.put("lost-files", List.of(README));
            heads.put("tests", "lost-files");
            return new CommitResult("lost-files", "tests", java.time.Instant.EPOCH);
        }).when(provider).updateRefCas(eq(config), eq(REPO), eq("tests"), anyString(), anyString());
        assertThatThrownBy(() -> sanitizer.sanitize(provider, config, REPO, () -> true))
                .isInstanceOf(WorkspaceNotConfiguredException.class);
        assertThat(heads.get("main")).isEqualTo(MAIN);
    }

    @Test
    void conflictingTestsAreNotOverwritten() {
        commits.put(TESTS, List.of(new WorkspaceFile(HIDDEN.path(), "different teacher content")));
        assertThatThrownBy(() -> sanitizer.sanitize(provider, config, REPO, () -> true))
                .isInstanceOf(WorkspaceNotConfiguredException.class);
        assertThat(moves).isEmpty();
        assertThat(commits.get(MAIN)).contains(HIDDEN);
    }

    @Test
    void retryAfterTestsWerePreservedFinishesWithoutDuplicatingWrites() {
        when(provider.updateRefCas(eq(config), eq(REPO), eq("main"), anyString(), anyString()))
                .thenThrow(new ProviderTransientException("main update failed"));
        assertThatThrownBy(() -> sanitizer.sanitize(provider, config, REPO, () -> true))
                .isInstanceOf(ProviderTransientException.class);
        assertThat(moves).containsExactly("tests");
        String preservedSha = heads.get("tests");
        doAnswer(invocation -> {
                    String sha = invocation.getArgument(4);
                    heads.put("main", sha);
                    moves.add("main");
                    return new CommitResult(sha, "main", java.time.Instant.EPOCH);
                }).when(provider).updateRefCas(eq(config), eq(REPO), eq("main"), eq(MAIN), anyString());

        var result = sanitizer.sanitize(provider, config, REPO, () -> true);
        var retried = sanitizer.sanitize(provider, config, REPO, () -> true);

        assertThat(result).isEqualTo(retried);
        assertThat(result.testsSha()).isEqualTo(preservedSha);
        assertThat(moves).containsExactly("tests", "main");
        assertThat(commits.get(result.mainSha())).doesNotContain(HIDDEN);
    }

    @Test
    void losingTheLeaseAfterPreparationMovesNeitherBranch() {
        java.util.concurrent.atomic.AtomicInteger renewals = new java.util.concurrent.atomic.AtomicInteger();
        assertThat(sanitizer.sanitize(provider, config, REPO, () -> renewals.incrementAndGet() == 1)).isNull();
        assertThat(moves).isEmpty();
        assertThat(commits.get(MAIN)).contains(HIDDEN);
    }

    @Test
    void concurrentMainUpdateIsNotOverwrittenBySanitization() {
        java.util.concurrent.atomic.AtomicInteger renewals = new java.util.concurrent.atomic.AtomicInteger();
        assertThatThrownBy(() -> sanitizer.sanitize(provider, config, REPO, () -> {
            if (renewals.incrementAndGet() == 4) {
                heads.put("main", "concurrent-main");
            }
            return true;
        })).isInstanceOf(RepositoryConflictException.class);
        assertThat(heads.get("main")).isEqualTo("concurrent-main");
        assertThat(commits.get(heads.get("tests"))).contains(HIDDEN);
        assertThat(moves).containsExactly("tests");
    }

    @Test
    void providerWithoutCasCannotDeleteProtectedFiles() {
        when(provider.supportsPreparedRefUpdate()).thenReturn(false);
        assertThatThrownBy(() -> sanitizer.sanitize(provider, config, REPO, () -> true))
                .isInstanceOf(WorkspaceNotConfiguredException.class);
        assertThat(moves).isEmpty();
        assertThat(commits.get(MAIN)).contains(HIDDEN);
    }

    @Test
    void cleanJavaTemplateRetainsItsHeadAndExistingTests() {
        WorkspaceFile javaSource = new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}");
        WorkspaceFile javaTests = new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java", "class HiddenTest {}");
        commits.put(MAIN, List.of(javaSource, README));
        commits.put(TESTS, List.of(javaTests));

        var result = sanitizer.sanitize(provider, config, REPO, () -> true);

        assertThat(result.mainSha()).isEqualTo(MAIN);
        assertThat(result.testsSha()).isEqualTo(TESTS);
        assertThat(moves).isEmpty();
        assertThat(commits.get(TESTS)).containsExactly(javaTests);
    }

    @Test
    void legacyJavaPrivatePathsUseTheExistingCanonicalWrapper() {
        WorkspaceFile legacy = new WorkspaceFile("template/tests/private/HiddenTest.java", "class HiddenTest {}");
        commits.put(MAIN, List.of(README, legacy));
        var result = sanitizer.sanitize(provider, config, REPO, () -> true);
        assertThat(commits.get(result.testsSha())).contains(new WorkspaceFile(
                "tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java", legacy.content()));
        assertThat(commits.get(result.mainSha())).containsExactly(README);
    }

    @Test
    void javaPublicTestsOutsideTheExamplePackageStayOnMain() {
        WorkspaceFile javaSource = new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}");
        WorkspaceFile visible = new WorkspaceFile("src/test/java/ar/edu/utn/visible/VisibleTest.java", "public");
        WorkspaceFile outside = new WorkspaceFile("src/test/java/com/acme/OtherTest.java", "public");
        WorkspaceFile helper = new WorkspaceFile("src/test/java/com/acme/Support.java", "public helper");
        WorkspaceFile hidden = new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java", "private");
        WorkspaceFile grading = new WorkspaceFile("grading.yml", "private grading configuration");
        commits.put(MAIN, List.of(javaSource, README, visible, outside, helper, hidden, grading));
        commits.put(TESTS, List.of(README));

        var result = sanitizer.sanitize(provider, config, REPO, () -> true);

        assertThat(moves).containsExactly("tests", "main");
        assertThat(commits.get(result.mainSha())).containsExactly(javaSource, README, visible, outside, helper);
        assertThat(commits.get(result.testsSha())).contains(hidden,
                new WorkspaceFile("tests/grading.yml", grading.content()));
    }

    @Test
    void legacyJavaPublicTestsStayOnMainWhileLegacyPrivateTestsArePreserved() {
        WorkspaceFile legacyPrivate = new WorkspaceFile("template/tests/private/HiddenTest.java", "private");
        WorkspaceFile legacyPublic = new WorkspaceFile("template/tests/public/PublicTest.java", "public");
        commits.put(MAIN, List.of(README, legacyPrivate, legacyPublic));
        commits.put(TESTS, List.of(README));

        var result = sanitizer.sanitize(provider, config, REPO, () -> true);

        assertThat(moves).containsExactly("tests", "main");
        assertThat(commits.get(result.mainSha())).containsExactly(README, legacyPublic);
        assertThat(commits.get(result.testsSha())).contains(new WorkspaceFile(
                "tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java", legacyPrivate.content()));
    }

    /**
     * Synthetic paths copied from the incident tree, not remote content: the
     * branch split treats the whole {@code tests/} tree as private, so it
     * preserves {@code tests/visible/} to the tests branch and removes it from
     * main instead of exposing it. The public {@code visible/} test stays.
     */
    @Test
    void csharpIncidentTreePreservesEveryTestsPathBeforeDeletingItFromMain() {
        WorkspaceFile mainSource = new WorkspaceFile("src/Exercise/Solution.cs", "class Solution {}");
        WorkspaceFile mainProject = new WorkspaceFile("src/Exercise/Exercise.csproj", "<Project/>");
        WorkspaceFile publicTest = new WorkspaceFile("visible/StudentServiceTests.cs", "public assertions");
        WorkspaceFile hiddenTest = new WorkspaceFile("tests/hidden/StudentQueryTests.cs", "private assertions");
        WorkspaceFile hiddenProject = new WorkspaceFile("tests/hidden/HiddenTests.csproj", "<Project/>");
        WorkspaceFile hiddenLock = new WorkspaceFile("tests/hidden/packages.lock.json", "{}");
        WorkspaceFile misplacedVisibleTest = new WorkspaceFile("tests/visible/StudentServiceTests.cs",
                "public assertions");
        WorkspaceFile misplacedVisibleProject = new WorkspaceFile("tests/visible/Exercise.VisibleTests.csproj",
                "<Project/>");
        WorkspaceFile reference = new WorkspaceFile("tests/reference/src/Exercise/Students/StudentService.cs",
                "reference");
        WorkspaceFile grading = new WorkspaceFile("tests/grading.yml", "schemaVersion: 1");
        commits.put(MAIN, List.of(mainSource, mainProject, publicTest, hiddenTest, hiddenProject, hiddenLock,
                misplacedVisibleTest, misplacedVisibleProject, reference, grading));
        commits.put(TESTS, List.of(grading));

        var result = sanitizer.sanitize(provider, config, REPO, () -> true);

        assertThat(moves).containsExactly("tests", "main");
        assertThat(commits.get(result.mainSha())).containsExactly(mainSource, mainProject, publicTest);
        assertThat(commits.get(result.testsSha())).contains(hiddenTest, hiddenProject, hiddenLock,
                misplacedVisibleTest, misplacedVisibleProject, reference, grading);
    }
}
