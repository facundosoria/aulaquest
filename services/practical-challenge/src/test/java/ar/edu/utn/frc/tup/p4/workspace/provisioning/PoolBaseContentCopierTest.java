package ar.edu.utn.frc.tup.p4.workspace.provisioning;

import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitResult;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.OrganizationGitRepositoryConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.ResolvedGitRef;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PoolBaseContentCopierTest {

    private static final String BASE_ID = "base-1";
    private static final String VARIANT_ID = "variant-1";
    private static final String REPOSITORY_URL = "https://git.test/org/variant-template";
    private static final String BASE_URL = "https://git.test/org/base-template";
    private static final String BASE_MAIN = "base-main-sha";
    private static final String BASE_TESTS = "base-tests-sha";
    private static final String VARIANT_MAIN_HEAD = "variant-main-head";
    private static final String VARIANT_TESTS_HEAD = "variant-tests-head";
    private static final Instant NOW = Instant.parse("2026-10-17T12:00:00Z");
    private static final List<WorkspaceFile> BASE_MAIN_FILES = List.of(
            new WorkspaceFile("README.md", "# Base"),
            new WorkspaceFile("same.txt", "same"),
            new WorkspaceFile("src/Main.java", "class Main {}"));
    private static final List<WorkspaceFile> BASE_TESTS_FILES = List.of(
            new WorkspaceFile("tests/MainTest.java", "class MainTest {}"));
    private static final List<WorkspaceFile> VARIANT_MAIN_FILES = List.of(
            new WorkspaceFile("README.md", "# Variant"),
            new WorkspaceFile("same.txt", "same"),
            new WorkspaceFile("src/Old.java", "class Old {}"));
    private static final List<WorkspaceFile> VARIANT_TESTS_FILES = List.of(
            new WorkspaceFile("tests/Old.java", "class Old {}"));

    private final PracticalChallengeJpaRepository repository = mock(PracticalChallengeJpaRepository.class);
    private final WorkspaceService workspaceService = mock(WorkspaceService.class);
    private final GitProviderPort provider = mock(GitProviderPort.class);
    private final PoolBaseContentCopier copier = new PoolBaseContentCopier(repository, workspaceService);
    private final GitCourseConfig course = new OrganizationGitRepositoryConfig(GitProviderType.GITHUB, "org",
            URI.create("https://api.github.com"), 42L).asCourseConfig();
    private final BooleanSupplier renewed = () -> true;

    private PracticalChallengeEntity variant;

    @BeforeEach
    void setUp() {
        variant = PracticalChallengeEntity.builder()
                .id(VARIANT_ID)
                .challengeId(BASE_ID)
                .challengeType(ChallengeTypeEntity.builder().id("java-algorithms-auto-tests-v1").build())
                .repositoryUrl("org/variant-template")
                .courseId("course-1")
                .provisioningStatus(ProvisioningStatus.PROVISIONING)
                .provisioningAttempts(1)
                .creationDatetime(NOW)
                .build();
        when(repository.findByIdWithCatalog(BASE_ID)).thenReturn(Optional.of(poolBase(ProvisioningStatus.READY)));
        when(provider.resolveRef(course, REPOSITORY_URL, WorkspaceService.MAIN_BRANCH))
                .thenReturn(new ResolvedGitRef(VARIANT_MAIN_HEAD, "variant-main-tree"));
        when(provider.resolveRef(course, REPOSITORY_URL, WorkspaceService.TESTS_BRANCH))
                .thenReturn(new ResolvedGitRef(VARIANT_TESTS_HEAD, "variant-tests-tree"));
        // A commit of the base exists only in the repository of the base; the variant repository rejects it.
        when(provider.getRepositoryFiles(course, BASE_URL, BASE_MAIN)).thenReturn(BASE_MAIN_FILES);
        when(provider.getRepositoryFiles(course, BASE_URL, BASE_TESTS)).thenReturn(BASE_TESTS_FILES);
        when(provider.getRepositoryFiles(course, REPOSITORY_URL, BASE_MAIN))
                .thenThrow(new ProviderTransientException("422 No commit found for the provided SHA"));
        when(provider.getRepositoryFiles(course, REPOSITORY_URL, BASE_TESTS))
                .thenThrow(new ProviderTransientException("422 No commit found for the provided SHA"));
        when(provider.getRepositoryFiles(course, REPOSITORY_URL, VARIANT_MAIN_HEAD)).thenReturn(VARIANT_MAIN_FILES);
        when(provider.getRepositoryFiles(course, REPOSITORY_URL, VARIANT_TESTS_HEAD)).thenReturn(VARIANT_TESTS_FILES);
        when(provider.commitCode(eq(course), eq(REPOSITORY_URL), any(CommitCommand.class))).thenAnswer(invocation -> {
            CommitCommand commit = invocation.getArgument(2);
            String sha = WorkspaceService.MAIN_BRANCH.equals(commit.branch()) ? "copied-main" : "copied-tests";
            return new CommitResult(sha, commit.branch(), NOW);
        });
    }

    @Test
    void copiesTheBaseMainAndTestsAndDeletesTheFilesTheBaseDoesNotHave() {
        PoolBaseContentCopier.CopiedRefs refs = copier.copy(variant, provider, course, REPOSITORY_URL, renewed);

        ArgumentCaptor<CommitCommand> commands = ArgumentCaptor.forClass(CommitCommand.class);
        verify(provider, times(2)).commitCode(eq(course), eq(REPOSITORY_URL), commands.capture());
        CommitCommand main = commandOn(commands.getAllValues(), WorkspaceService.MAIN_BRANCH);
        assertThat(main.files()).containsExactly(new WorkspaceFile("README.md", "# Base"),
                new WorkspaceFile("src/Main.java", "class Main {}"));
        assertThat(main.deletedPaths()).containsExactly("src/Old.java");
        assertThat(main.message()).isEqualTo("Copy the content of the pool base " + BASE_ID);
        assertThat(main.authorName()).isEqualTo("Platform");
        assertThat(main.authorEmail()).isEqualTo("platform@localhost");
        CommitCommand tests = commandOn(commands.getAllValues(), WorkspaceService.TESTS_BRANCH);
        assertThat(tests.files()).containsExactly(new WorkspaceFile("tests/MainTest.java", "class MainTest {}"));
        assertThat(tests.deletedPaths()).containsExactly("tests/Old.java");
        verify(workspaceService).verifySanitizedTemplateMain(course, REPOSITORY_URL, "copied-main");
        assertThat(refs).isEqualTo(new PoolBaseContentCopier.CopiedRefs("copied-main", "copied-tests", false));
    }

    @Test
    void aRetryWithoutDifferencesCommitsNothingAndKeepsTheCurrentHeads() {
        when(provider.getRepositoryFiles(course, REPOSITORY_URL, VARIANT_MAIN_HEAD)).thenReturn(BASE_MAIN_FILES);
        when(provider.getRepositoryFiles(course, REPOSITORY_URL, VARIANT_TESTS_HEAD)).thenReturn(BASE_TESTS_FILES);

        PoolBaseContentCopier.CopiedRefs refs = copier.copy(variant, provider, course, REPOSITORY_URL, renewed);

        verify(provider, never()).commitCode(any(), any(), any());
        assertThat(refs).isEqualTo(
                new PoolBaseContentCopier.CopiedRefs(VARIANT_MAIN_HEAD, VARIANT_TESTS_HEAD, false));
    }

    @Test
    void theBaseContentIsReadFromTheBaseRepositoryAndNeverFromTheVariantOne() {
        copier.copy(variant, provider, course, REPOSITORY_URL, renewed);

        verify(provider).getRepositoryFiles(course, BASE_URL, BASE_MAIN);
        verify(provider).getRepositoryFiles(course, BASE_URL, BASE_TESTS);
        verify(provider, never()).getRepositoryFiles(course, REPOSITORY_URL, BASE_MAIN);
        verify(provider, never()).getRepositoryFiles(course, REPOSITORY_URL, BASE_TESTS);
    }

    @Test
    void aBaseWithoutRepositoryUrlIsATransientFailureThatCopiesNothing() {
        PracticalChallengeEntity base = poolBase(ProvisioningStatus.READY);
        ReflectionTestUtils.setField(base, "repositoryUrl", " ");
        when(repository.findByIdWithCatalog(BASE_ID)).thenReturn(Optional.of(base));

        assertThatThrownBy(() -> copier.copy(variant, provider, course, REPOSITORY_URL, renewed))
                .isInstanceOf(ProviderTransientException.class);
        verify(provider, never()).commitCode(any(), any(), any());
    }

    @Test
    void aBaseThatIsNotReadyIsATransientFailureThatCopiesNothing() {
        when(repository.findByIdWithCatalog(BASE_ID)).thenReturn(Optional.of(poolBase(ProvisioningStatus.PROVISIONING)));

        assertThatThrownBy(
                () -> copier.copy(variant, provider, course, REPOSITORY_URL, renewed))
                .isInstanceOf(ProviderTransientException.class);
        verify(provider, never()).commitCode(any(), any(), any());
    }

    @Test
    void aBaseOfAnotherOrganizationIsTreatedAsNotReadyAndCopiesNothing() {
        org.springframework.test.util.ReflectionTestUtils.setField(variant, "organizationId",
                java.util.UUID.fromString("7e570000-0000-4000-8000-000000000001"));
        PracticalChallengeEntity foreignBase = poolBase(ProvisioningStatus.READY);
        org.springframework.test.util.ReflectionTestUtils.setField(foreignBase, "organizationId",
                java.util.UUID.fromString("7e570000-0000-4000-8000-0000000000ff"));
        when(repository.findByIdWithCatalog(BASE_ID)).thenReturn(Optional.of(foreignBase));

        assertThatThrownBy(
                () -> copier.copy(variant, provider, course, REPOSITORY_URL, renewed))
                .isInstanceOf(ProviderTransientException.class);
        verify(provider, never()).commitCode(any(), any(), any());
    }

    @Test
    void aMissingBaseIsATransientFailure() {
        when(repository.findByIdWithCatalog(BASE_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(
                () -> copier.copy(variant, provider, course, REPOSITORY_URL, renewed))
                .isInstanceOf(ProviderTransientException.class);
    }

    @Test
    void aLostLeaseBeforeTheCommitReturnsNullAndWritesNothing() {
        BooleanSupplier lost = () -> false;

        PoolBaseContentCopier.CopiedRefs refs = copier.copy(variant, provider, course, REPOSITORY_URL, lost);

        assertThat(refs).isNull();
        verify(provider, never()).commitCode(any(), any(), any());
        verify(workspaceService, never()).verifySanitizedTemplateMain(any(), any(), any());
    }

    @Test
    void aBaseProvisionedWithTheComponentsLayoutHandsItToItsVariant() {
        PracticalChallengeEntity base = poolBase(ProvisioningStatus.READY);
        ReflectionTestUtils.setField(base, "componentsLayout", true);
        when(repository.findByIdWithCatalog(BASE_ID)).thenReturn(Optional.of(base));

        PoolBaseContentCopier.CopiedRefs refs = copier.copy(variant, provider, course, REPOSITORY_URL, renewed);

        // The variant receives the tree of its base under components/api, so its flag must say the same.
        assertThat(refs.componentsLayout()).isTrue();
    }

    @Test
    void aCompositeBaseWhoseTestsBranchLacksThePrivateFilesIsStaleAndNothingIsCopied() {
        PracticalChallengeEntity base = poolBase(ProvisioningStatus.READY);
        ReflectionTestUtils.setField(base.getChallengeType(), "frontendKind",
                ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind.ANGULAR);
        when(repository.findByIdWithCatalog(BASE_ID)).thenReturn(Optional.of(base));
        when(workspaceService.missingContentOf(eq(base), any(), any()))
                .thenReturn(List.of("tests/grading.yml", "src/Main.cs"));

        assertThatThrownBy(() -> copier.copy(variant, provider, course, REPOSITORY_URL, renewed))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException.class)
                .hasMessageContaining(BASE_URL).hasMessageContaining("tests/grading.yml")
                .hasMessageNotContaining("src/Main.cs");
        verify(provider, never()).commitCode(any(), any(), any());
    }

    @Test
    void aCompositeBaseWithThePrivateFilesIsCopiedAsAlways() {
        PracticalChallengeEntity base = poolBase(ProvisioningStatus.READY);
        ReflectionTestUtils.setField(base.getChallengeType(), "frontendKind",
                ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind.ANGULAR);
        when(repository.findByIdWithCatalog(BASE_ID)).thenReturn(Optional.of(base));
        when(workspaceService.missingContentOf(eq(base), any(), any())).thenReturn(List.of());

        assertThat(copier.copy(variant, provider, course, REPOSITORY_URL, renewed)).isNotNull();
        verify(provider, times(2)).commitCode(eq(course), eq(REPOSITORY_URL), any(CommitCommand.class));
    }

    private PracticalChallengeEntity poolBase(ProvisioningStatus status) {
        PracticalChallengeEntity base = PracticalChallengeEntity.builder()
                .id(BASE_ID)
                .challengeType(ChallengeTypeEntity.builder().id("java-algorithms-auto-tests-v1").build())
                .repositoryUrl(BASE_URL)
                .courseId("course-1")
                .provisioningStatus(status)
                .creationDatetime(NOW)
                .build();
        base.recordVersionCommitSha(BASE_MAIN);
        base.recordTestsVersionCommitSha(BASE_TESTS);
        return base;
    }

    private static CommitCommand commandOn(List<CommitCommand> commands, String branch) {
        return commands.stream().filter(command -> branch.equals(command.branch())).findFirst().orElseThrow();
    }
}
