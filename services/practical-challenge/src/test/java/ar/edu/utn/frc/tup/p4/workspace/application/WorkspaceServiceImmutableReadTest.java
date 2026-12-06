package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.assessment.access.application.TeachingCourseAccessPolicy;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.events.kafka.EventPublisher;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.port.CourseGitConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.application.port.OrganizationGitRepositoryConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefMap;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.ResolvedGitRef;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ChallengeProvisioningException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.InvalidWorkspacePathException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.GitProviderFactory;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Immutable template reads: every pinned commit is read through the provider
 * retry policy, an explicit reference is resolved once and never merged with
 * the current private tests, and no read re-resolves a mutable branch name.
 */
class WorkspaceServiceImmutableReadTest {

    private static final String CHALLENGE_ID = "challenge-1";
    private static final String PROFESSOR_ID = "professor-1";
    private static final String MAIN_REF = "refs/heads/main";
    private static final String TESTS_REF = "refs/heads/tests";
    private static final String LEGACY_TESTS_REF = "refs/heads/test";
    private static final String MAIN_SHA = "a".repeat(40);
    private static final String TESTS_SHA = "b".repeat(40);
    private static final String LEGACY_SHA = "c".repeat(40);
    private static final String FEATURE_SHA = "d".repeat(40);
    private static final String HISTORICAL_SHA = "e".repeat(40);
    private static final String HIDDEN_TEST = "tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java";
    private static final java.util.UUID ORGANIZATION =
            java.util.UUID.fromString("33333333-3333-3333-3333-333333333333");

    private final GitProviderFactory providerFactory = mock(GitProviderFactory.class);
    private final CourseGitConfigPort courseGitConfigPort = mock(CourseGitConfigPort.class);
    private final OrganizationGitRepositoryConfigPort organizationGitRepositoryConfigPort =
            mock(OrganizationGitRepositoryConfigPort.class);
    private final PracticalChallengeJpaRepository challengeRepository = mock(PracticalChallengeJpaRepository.class);
    private final GitProviderPort provider = mock(GitProviderPort.class);
    private final WorkspaceGitProperties properties = new WorkspaceGitProperties();

    private WorkspaceService service;

    @BeforeEach
    void setUp() {
        properties.setEditorRoot("");
        properties.setCommitAuthorEmailDomain("students.local");
        service = new WorkspaceService(providerFactory, courseGitConfigPort,
                new WorkspaceAttemptGuard(properties), properties,
                new WorkspaceRetryPolicy(2, millis -> { }, () -> 0L),
                mock(AttemptJpaRepository.class), challengeRepository, mock(EventPublisher.class),
                new TransactionTemplate(mock(PlatformTransactionManager.class)),
                mock(TeachingCourseAccessPolicy.class),
                new ar.edu.utn.frc.tup.p4.services.ChallengeAccessPolicy(new ar.edu.utn.frc.tup.p4.services.RequestTeachingMemberships(
                        mock(ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort.class))),
                new ToolchainRegistry(List.of(new JavaToolchainModule())),
                mock(ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteCoordinator.class),
                mock(ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefReader.class),
                mock(ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewSaveGuard.class),
                mock(ar.edu.utn.frc.tup.p4.workspace.application.port.ProfessorIdentityProvider.class));
        service.setOrganizationGitRepositoryConfigPort(organizationGitRepositoryConfigPort);
        when(organizationGitRepositoryConfigPort.resolve(any())).thenReturn(
                new ar.edu.utn.frc.tup.p4.workspace.domain.OrganizationGitRepositoryConfig(GitProviderType.GITHUB,
                        "org", java.net.URI.create("https://api.github.com"), 42L));

        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder()
                .id(CHALLENGE_ID)
                .organizationId(ORGANIZATION)
                .courseId("course-1")
                .userCreatorId(PROFESSOR_ID)
                .repositoryUrl("https://git.test/org/challenge-1-template")
                .provisioningStatus(ProvisioningStatus.READY)
                .build();
        when(challengeRepository.findByIdWithCatalog(CHALLENGE_ID)).thenReturn(Optional.of(challenge));
        when(courseGitConfigPort.findByCourseId("course-1")).thenReturn(Optional.of(
                new GitCourseConfig(GitProviderType.GITHUB, "org", "https://api.github.com")));
        when(providerFactory.getProvider(GitProviderType.GITHUB)).thenReturn(provider);
    }

    @Test
    void certificationReadsTheFullImmutableTreeRatherThanTheEditorProjection() {
        when(provider.getRepositoryFiles(any(), any(), eq(MAIN_SHA)))
                .thenReturn(List.of(new WorkspaceFile("src/main/java/Main.java", "class Main {}")));

        service.verifySanitizedTemplateMain(courseConfig(), "org/template", MAIN_SHA);

        verify(provider).getRepositoryFiles(courseConfig(), "org/template", MAIN_SHA);
        verify(provider, never()).getFiles(any(), any(), any(), any(Boolean.class));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"tests/grading.yml", "grading.yml",
            "template/grading.yml", "tests/src/test/java/HiddenTest.java",
            "template/tests/private/HiddenTest.java", "src/test/java/ar/edu/utn/hidden/HiddenTest.java"})
    void certificationRejectsProtectedFilesEvenOutsideTheEditorProjection(String protectedPath) {
        when(provider.getRepositoryFiles(any(), any(), eq(MAIN_SHA)))
                .thenReturn(List.of(new WorkspaceFile("README.md", "public"),
                        new WorkspaceFile(protectedPath, "private")));

        assertThatThrownBy(() -> service.verifySanitizedTemplateMain(courseConfig(), "org/template", MAIN_SHA))
                .isInstanceOf(WorkspaceNotConfiguredException.class);
    }

    @Test
    void certificationDoesNotAcceptAnEmptyReadback() {
        when(provider.getRepositoryFiles(any(), any(), eq(MAIN_SHA))).thenReturn(List.of());

        assertThatThrownBy(() -> service.verifySanitizedTemplateMain(courseConfig(), "org/template", MAIN_SHA))
                .isInstanceOf(WorkspaceNotConfiguredException.class);
    }

    @Test
    void certificationPropagatesProviderFailureForTheProvisioningRetryPolicy() {
        when(provider.getRepositoryFiles(any(), any(), eq(MAIN_SHA)))
                .thenThrow(new ProviderTransientException("timeout"));

        assertThatThrownBy(() -> service.verifySanitizedTemplateMain(courseConfig(), "org/template", MAIN_SHA))
                .isInstanceOf(ProviderTransientException.class);
    }

    private GitCourseConfig courseConfig() {
        return new GitCourseConfig(GitProviderType.GITHUB, "org", "https://api.github.com");
    }

    @Test
    void aTransientMainReadIsRetriedOnTheSameObservedCommit() {
        when(provider.getFiles(any(), any(), eq(MAIN_SHA), eq(true)))
                .thenThrow(new ProviderTransientException("timeout"))
                .thenReturn(List.of(new WorkspaceFile("README.md", "# Add two numbers")));

        List<WorkspaceFile> files = service.getTemplateFilesAtCommits(CHALLENGE_ID, PROFESSOR_ID, MAIN_SHA, null);

        assertThat(files).extracting(WorkspaceFile::path).containsExactly("README.md");
        verify(provider, times(2)).getFiles(any(), any(), eq(MAIN_SHA), eq(true));
    }

    @Test
    void aTransientHiddenReadIsRetriedOnTheSameObservedCommit() {
        when(provider.getFiles(any(), any(), eq(MAIN_SHA), eq(true)))
                .thenReturn(List.of(new WorkspaceFile("README.md", "# Add two numbers")));
        when(provider.getRepositoryFiles(any(), any(), eq(TESTS_SHA)))
                .thenThrow(new ProviderTransientException("timeout"))
                .thenReturn(List.of(new WorkspaceFile(HIDDEN_TEST, "class HiddenTest {}")));

        List<WorkspaceFile> files = service.getTemplateFilesAtCommits(CHALLENGE_ID, PROFESSOR_ID, MAIN_SHA,
                TESTS_SHA);

        assertThat(files).extracting(WorkspaceFile::path).containsExactly("README.md", HIDDEN_TEST);
        verify(provider, times(2)).getRepositoryFiles(any(), any(), eq(TESTS_SHA));
    }

    @Test
    void theDefaultReadMergesTheObservedMainAndTestsCommits() {
        givenPinnedPublic(MAIN_SHA, "README.md", "# main");
        givenPinnedHidden(TESTS_SHA, HIDDEN_TEST, "class HiddenTest {}", "grading.yml", "suite: sumas");
        TemplateRefMap observed = new TemplateRefMap(Map.of(MAIN_REF, MAIN_SHA, TESTS_REF, TESTS_SHA));

        List<WorkspaceFile> files = service.getTemplateFilesAtObservedRefs(CHALLENGE_ID, PROFESSOR_ID, null,
                observed);

        assertThat(files).extracting(WorkspaceFile::path)
                .containsExactly("README.md", HIDDEN_TEST, "tests/grading.yml");
        verify(provider, never()).resolveRef(any(), any(), any());
        verify(provider, never()).getRepositoryFiles(any(), any(), eq("tests"));
        verify(provider, never()).getRepositoryFiles(any(), any(), eq("test"));
    }

    @Test
    void aBlankRefIsTheDefaultRead() {
        givenPinnedPublic(MAIN_SHA, "README.md", "# main");
        givenPinnedHidden(TESTS_SHA, HIDDEN_TEST, "class HiddenTest {}");
        TemplateRefMap observed = new TemplateRefMap(Map.of(MAIN_REF, MAIN_SHA, TESTS_REF, TESTS_SHA));

        List<WorkspaceFile> files = service.getTemplateFilesAtObservedRefs(CHALLENGE_ID, PROFESSOR_ID, "   ",
                observed);

        assertThat(files).extracting(WorkspaceFile::path).containsExactly("README.md", HIDDEN_TEST);
        verify(provider, never()).resolveRef(any(), any(), any());
    }

    @Test
    void theDefaultReadFallsBackToTheObservedLegacyTestCommitOnlyWhenCanonicalIsAbsent() {
        givenPinnedPublic(MAIN_SHA, "README.md", "# main");
        givenPinnedHidden(LEGACY_SHA, HIDDEN_TEST, "class HiddenTest {}");
        TemplateRefMap observed = new TemplateRefMap(Map.of(MAIN_REF, MAIN_SHA, LEGACY_TESTS_REF, LEGACY_SHA));

        List<WorkspaceFile> files = service.getTemplateFilesAtObservedRefs(CHALLENGE_ID, PROFESSOR_ID, null,
                observed);

        assertThat(files).extracting(WorkspaceFile::path).containsExactly("README.md", HIDDEN_TEST);
        verify(provider).getRepositoryFiles(any(), any(), eq(LEGACY_SHA));
        verify(provider, never()).getRepositoryFiles(any(), any(), eq("tests"));
        verify(provider, never()).getRepositoryFiles(any(), any(), eq("test"));
    }

    @Test
    void theCanonicalTestsCommitWinsWhenBothBranchesWereObserved() {
        givenPinnedPublic(MAIN_SHA, "README.md", "# main");
        givenPinnedHidden(TESTS_SHA, HIDDEN_TEST, "class HiddenTest {}");
        TemplateRefMap observed = new TemplateRefMap(Map.of(MAIN_REF, MAIN_SHA, TESTS_REF, TESTS_SHA,
                LEGACY_TESTS_REF, LEGACY_SHA));

        List<WorkspaceFile> files = service.getTemplateFilesAtObservedRefs(CHALLENGE_ID, PROFESSOR_ID, "main",
                observed);

        assertThat(files).extracting(WorkspaceFile::path).containsExactly("README.md", HIDDEN_TEST);
        verify(provider).getRepositoryFiles(any(), any(), eq(TESTS_SHA));
        verify(provider, never()).getRepositoryFiles(any(), any(), eq(LEGACY_SHA));
    }

    @Test
    void anExplicitBranchInTheObservedMapIsReadAtItsCapturedCommitWithoutResolving() {
        givenPinnedPublic(FEATURE_SHA, "FEATURE.md", "# feature");
        TemplateRefMap observed = new TemplateRefMap(Map.of(MAIN_REF, MAIN_SHA,
                "refs/heads/feature/example", FEATURE_SHA));

        List<WorkspaceFile> files = service.getTemplateFilesAtObservedRefs(CHALLENGE_ID, PROFESSOR_ID,
                "feature/example", observed);

        assertThat(files).extracting(WorkspaceFile::path).containsExactly("FEATURE.md");
        verify(provider).getFiles(any(), any(), eq(FEATURE_SHA), eq(true));
        verify(provider, never()).resolveRef(any(), any(), any());
        verify(provider, never()).getRepositoryFiles(any(), any(), any());
    }

    @Test
    void anExplicitBranchAbsentFromTheObservedMapIsResolvedThenReadAtThePinnedCommit() {
        givenPinnedPublic(FEATURE_SHA, "FEATURE.md", "# feature");
        when(provider.resolveRef(any(), any(), eq("feature/example")))
                .thenReturn(new ResolvedGitRef(FEATURE_SHA, "feature-tree"));
        TemplateRefMap observed = new TemplateRefMap(Map.of(MAIN_REF, MAIN_SHA));

        List<WorkspaceFile> files = service.getTemplateFilesAtObservedRefs(CHALLENGE_ID, PROFESSOR_ID,
                "feature/example", observed);

        assertThat(files).extracting(WorkspaceFile::path).containsExactly("FEATURE.md");
        verify(provider).resolveRef(any(), any(), eq("feature/example"));
        verify(provider).getFiles(any(), any(), eq(FEATURE_SHA), eq(true));
        verify(provider, never()).getFiles(any(), any(), eq(MAIN_SHA), eq(true));
        verify(provider, never()).getRepositoryFiles(any(), any(), any());
    }

    @Test
    void anExplicitHistoricalCommitIsReadAtThatImmutableCommitOnly() {
        givenPinnedPublic(HISTORICAL_SHA, "HISTORY.md", "# old");
        when(provider.resolveRef(any(), any(), eq(HISTORICAL_SHA)))
                .thenReturn(new ResolvedGitRef(HISTORICAL_SHA, "history-tree"));
        TemplateRefMap observed = new TemplateRefMap(Map.of(MAIN_REF, MAIN_SHA, TESTS_REF, TESTS_SHA));

        List<WorkspaceFile> files = service.getTemplateFilesAtObservedRefs(CHALLENGE_ID, PROFESSOR_ID,
                HISTORICAL_SHA, observed);

        assertThat(files).extracting(WorkspaceFile::path).containsExactly("HISTORY.md");
        verify(provider).getFiles(any(), any(), eq(HISTORICAL_SHA), eq(true));
        verify(provider, never()).getRepositoryFiles(any(), any(), any());
    }

    @Test
    void aTransientExplicitReadIsRetriedAfterResolutionOnThePinnedCommit() {
        when(provider.resolveRef(any(), any(), eq("feature/example")))
                .thenReturn(new ResolvedGitRef(FEATURE_SHA, "feature-tree"));
        when(provider.getFiles(any(), any(), eq(FEATURE_SHA), eq(true)))
                .thenThrow(new ProviderTransientException("timeout"))
                .thenReturn(List.of(new WorkspaceFile("FEATURE.md", "# feature")));
        TemplateRefMap observed = new TemplateRefMap(Map.of(MAIN_REF, MAIN_SHA));

        List<WorkspaceFile> files = service.getTemplateFilesAtObservedRefs(CHALLENGE_ID, PROFESSOR_ID,
                "feature/example", observed);

        assertThat(files).extracting(WorkspaceFile::path).containsExactly("FEATURE.md");
        verify(provider, times(1)).resolveRef(any(), any(), eq("feature/example"));
        verify(provider, times(2)).getFiles(any(), any(), eq(FEATURE_SHA), eq(true));
    }

    @Test
    void aFullMainRefIsExplicitAndNeverAliasedToTheDefaultRead() {
        givenPinnedPublic(FEATURE_SHA, "FEATURE.md", "# explicit");
        when(provider.resolveRef(any(), any(), eq(MAIN_REF)))
                .thenReturn(new ResolvedGitRef(FEATURE_SHA, "explicit-tree"));
        TemplateRefMap observed = new TemplateRefMap(Map.of(MAIN_REF, MAIN_SHA, TESTS_REF, TESTS_SHA));

        List<WorkspaceFile> files = service.getTemplateFilesAtObservedRefs(CHALLENGE_ID, PROFESSOR_ID, MAIN_REF,
                observed);

        assertThat(files).extracting(WorkspaceFile::path).containsExactly("FEATURE.md");
        verify(provider).resolveRef(any(), any(), eq(MAIN_REF));
        verify(provider, never()).getRepositoryFiles(any(), any(), any());
    }

    @Test
    void anInvalidExplicitRefIsNeverReplacedByAFallback() {
        TemplateRefMap observed = new TemplateRefMap(Map.of(MAIN_REF, MAIN_SHA, TESTS_REF, TESTS_SHA));

        assertThatThrownBy(() -> service.getTemplateFilesAtObservedRefs(CHALLENGE_ID, PROFESSOR_ID,
                "main?per_page=1", observed))
                .isInstanceOf(InvalidWorkspacePathException.class);
        verifyNoInteractions(provider);
    }

    @Test
    void aForeignProfessorCannotReadTheObservedRefs() {
        TemplateRefMap observed = new TemplateRefMap(Map.of(MAIN_REF, MAIN_SHA));

        assertThatThrownBy(() -> service.getTemplateFilesAtObservedRefs(CHALLENGE_ID, "professor-2", null,
                observed))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException.class);
        verifyNoInteractions(provider);
    }

    @Test
    void aChallengeThatIsNotReadyIsRefusedBeforeAnyRead() {
        PracticalChallengeEntity pending = PracticalChallengeEntity.builder()
                .id(CHALLENGE_ID)
                .organizationId(ORGANIZATION)
                .courseId("course-1")
                .userCreatorId(PROFESSOR_ID)
                .repositoryUrl("https://git.test/org/challenge-1-template")
                .provisioningStatus(ProvisioningStatus.PROVISIONING)
                .build();
        when(challengeRepository.findByIdWithCatalog(CHALLENGE_ID)).thenReturn(Optional.of(pending));
        TemplateRefMap observed = new TemplateRefMap(Map.of(MAIN_REF, MAIN_SHA));

        assertThatThrownBy(() -> service.getTemplateFilesAtObservedRefs(CHALLENGE_ID, PROFESSOR_ID, null,
                observed))
                .isInstanceOf(ChallengeProvisioningException.class);
        verifyNoInteractions(provider);
    }

    private void givenPinnedPublic(String commitSha, String path, String content) {
        when(provider.getFiles(any(), any(), eq(commitSha), eq(true)))
                .thenReturn(List.of(new WorkspaceFile(path, content)));
    }

    private void givenPinnedHidden(String commitSha, String... pathsAndContents) {
        List<WorkspaceFile> files = new ArrayList<>();
        for (int index = 0; index < pathsAndContents.length; index += 2) {
            files.add(new WorkspaceFile(pathsAndContents[index], pathsAndContents[index + 1]));
        }
        when(provider.getRepositoryFiles(any(), any(), eq(commitSha))).thenReturn(files);
    }
}
