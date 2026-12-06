package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.assessment.access.application.TeachingCourseAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewSaveGuard;
import ar.edu.utn.frc.tup.p4.composition.application.GradingSuiteMappingException;
import ar.edu.utn.frc.tup.p4.engine.dispatch.DispatchProfileResolver;
import ar.edu.utn.frc.tup.p4.engine.dispatch.SpringContractStacks;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.events.kafka.EventPublisher;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.services.ChallengeAccessPolicy;
import ar.edu.utn.frc.tup.p4.services.RequestTeachingMemberships;
import ar.edu.utn.frc.tup.p4.workspace.application.port.CourseGitConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.application.port.OrganizationGitRepositoryConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.application.port.ProfessorIdentityProvider;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefMap;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefReader;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteCoordinator;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteLease;
import ar.edu.utn.frc.tup.p4.workspace.domain.ChallengeContentStatus;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitResult;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.OrganizationGitRepositoryConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.ProfessorIdentity;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.IncompleteChallengeContentException;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractMode;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractProperties;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractService;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.GitProviderFactory;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The editor save and the publication readiness enforce the grading contract the Sandbox applies when grading. */
class WorkspaceServiceGradingContractTest {

    private static final UUID ORGANIZATION = UUID.fromString("00000000-0000-0000-0000-000000000042");

    private static final String COMMIT_SHA = "0123456789abcdef0123456789abcdef01234567";

    private static final String TESTS_COMMIT_SHA = "89abcdef0123456789abcdef0123456789abcdef";

    private static final Map<String, String> ABSENT_REFS =
            Map.of("refs/heads/main", "0".repeat(40), "refs/heads/tests", "0".repeat(40));

    private static final String JUNIT_GRADING = "schemaVersion: 1\nprofile: java21-junit\nsuites:\n"
            + "  - id: students\n    points: 100\n";

    private static final String EVALUATION = "{\"composition_version\":2,\"selected_components\":[\"api\"],"
            + "\"components\":[{\"component_id\":\"api\",\"hidden_tests\":[]}]}";

    private static final List<WorkspaceFile> MAIN = List.of(
            new WorkspaceFile("README.md", "# Add two numbers"),
            new WorkspaceFile("pom.xml", "<project/>"),
            new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}"));

    private static final WorkspaceFile HIDDEN_TEST =
            new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java", "class HiddenTest {}");

    private GitProviderPort provider;

    private ToolchainRegistry toolchains;

    private WorkspaceService service;

    @BeforeEach
    void setUp() {
        GitProviderFactory providerFactory = mock(GitProviderFactory.class);
        provider = mock(GitProviderPort.class);
        when(providerFactory.getProvider(GitProviderType.GITHUB)).thenReturn(provider);
        TemplateWriteCoordinator writeCoordinator = mock(TemplateWriteCoordinator.class);
        TemplateRefReader refReader = mock(TemplateRefReader.class);
        when(refReader.readBranchRefs(any())).thenReturn(TemplateRefMap.empty());
        when(writeCoordinator.acquire(any(), any(), any())).thenAnswer(invocation -> new TemplateWriteLease(
                UUID.randomUUID(), invocation.getArgument(0), invocation.getArgument(1), "token",
                Instant.now().plusSeconds(300)));
        when(writeCoordinator.renew(any())).thenAnswer(invocation -> invocation.getArgument(0));
        WorkspaceGitProperties properties = new WorkspaceGitProperties();
        properties.setEditorRoot("");
        properties.setCommitAuthorEmailDomain("students.local");
        ProfessorIdentityProvider identities = mock(ProfessorIdentityProvider.class);
        when(identities.professorIdentityFor(any(), any())).thenReturn(
                new ProfessorIdentity("professor-login", "professor@example.edu"));
        PracticalChallengeJpaRepository challenges = mock(PracticalChallengeJpaRepository.class);
        toolchains = new ToolchainRegistry(List.of(new JavaToolchainModule()));
        service = new WorkspaceService(providerFactory, mock(CourseGitConfigPort.class),
                new WorkspaceAttemptGuard(properties), properties, new WorkspaceRetryPolicy(2, millis -> { }, () -> 0L),
                mock(AttemptJpaRepository.class), challenges, mock(EventPublisher.class),
                new TransactionTemplate(mock(PlatformTransactionManager.class)),
                mock(TeachingCourseAccessPolicy.class),
                new ChallengeAccessPolicy(new RequestTeachingMemberships(mock(TeachingMembershipPort.class))),
                toolchains, writeCoordinator, refReader, mock(BugFixPreviewSaveGuard.class), identities);
        OrganizationGitRepositoryConfigPort organizations = mock(OrganizationGitRepositoryConfigPort.class);
        when(organizations.resolve(any())).thenReturn(new OrganizationGitRepositoryConfig(GitProviderType.GITHUB,
                "org", URI.create("https://api.github.com"), 42L));
        service.setOrganizationGitRepositoryConfigPort(organizations);
        setContractMode(GradingContractMode.ON);
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder().id("challenge-1")
                .organizationId(ORGANIZATION).courseId("course-1").userCreatorId("professor-1")
                .statement("# Add two numbers").repositoryUrl("https://git.test/org/challenge-1-template").build();
        challenge.recordRepositorySlug("add-two-numbers-teacher-login");
        when(challenges.findById("challenge-1")).thenReturn(Optional.of(challenge));
        when(provider.getFiles(any(), any(), eq("main"), eq(true))).thenReturn(MAIN);
        when(provider.commitCode(any(), any(), any())).thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));
        when(provider.commitBranch(any(), any(), any()))
                .thenReturn(new CommitResult(TESTS_COMMIT_SHA, "tests", Instant.now()));
    }

    @Test
    void aSaveWritesTheBlockTheSingleSelectedComponentDetermines() {
        when(provider.getRepositoryFiles(any(), any(), eq("tests"))).thenReturn(List.of(
                new WorkspaceFile("tests/grading.yml", JUNIT_GRADING),
                new WorkspaceFile("tests/composition-evaluation.json", EVALUATION), HIDDEN_TEST));

        service.syncTemplate("challenge-1", "professor-1", List.of(new WorkspaceFile("README.md", "# Updated")),
                List.of(), "Update the statement", null, ABSENT_REFS);

        ArgumentCaptor<CommitCommand> hidden = ArgumentCaptor.forClass(CommitCommand.class);
        verify(provider).commitBranch(any(), any(), hidden.capture());
        assertThat(hidden.getValue().branch()).isEqualTo("tests");
        assertThat(hidden.getValue().files()).filteredOn(file -> "tests/grading.yml".equals(file.path()))
                .singleElement().satisfies(file -> assertThat(file.content()).startsWith(JUNIT_GRADING)
                        .contains("suite_to_component:", "  students: api"));
        verify(provider).commitCode(any(), any(), any());
    }

    @Test
    void aSaveWithAProfileThePlatformDoesNotDispatchIsRejectedBeforeAnyWrite() {
        when(provider.getRepositoryFiles(any(), any(), eq("tests"))).thenReturn(List.of(
                new WorkspaceFile("tests/grading.yml", JUNIT_GRADING), HIDDEN_TEST));
        List<WorkspaceFile> edit = List.of(new WorkspaceFile("tests/grading.yml",
                JUNIT_GRADING.replace("java21-junit", "java21-spring")));

        assertThatThrownBy(() -> service.syncTemplate("challenge-1", "professor-1", edit, List.of(),
                "Switch the profile", null, ABSENT_REFS))
                .isInstanceOf(IncompleteChallengeContentException.class)
                .hasMessageContaining("tests/grading.yml: declara profile 'java21-spring'")
                .hasMessageContaining("'java21-junit'");
        verify(provider, never()).commitBranch(any(), any(), any());
        verify(provider, never()).commitCode(any(), any(), any());
    }

    @Test
    void theReadinessReportsAStoredCompositionWithoutItsBlock() {
        when(provider.getRepositoryFiles(any(), any(), eq("tests"))).thenReturn(List.of(
                new WorkspaceFile("tests/grading.yml", JUNIT_GRADING),
                new WorkspaceFile("tests/composition-evaluation.json", EVALUATION), HIDDEN_TEST));

        ChallengeContentStatus status = service.contentStatus("challenge-1", "professor-1", false);

        assertThat(status.complete()).isFalse();
        assertThat(status.missing()).singleElement().asString()
                .startsWith("tests/grading.yml: falta suite_to_component")
                .contains("suite_to_component: {students: api}");
    }

    @Test
    void theReadinessAcceptsAContractAbidingChallenge() {
        when(provider.getRepositoryFiles(any(), any(), eq("tests"))).thenReturn(List.of(
                new WorkspaceFile("tests/grading.yml", JUNIT_GRADING), HIDDEN_TEST));

        assertThat(service.contentStatus("challenge-1", "professor-1", false).complete()).isTrue();
        assertThat(service.contentExists("challenge-1")).isTrue();
    }

    @Test
    void storedContentWithoutAProfileLosesItsReadinessAndItsAvailability() {
        when(provider.getRepositoryFiles(any(), any(), eq("tests"))).thenReturn(List.of(
                new WorkspaceFile("tests/grading.yml", "# fixture only"), HIDDEN_TEST));

        ChallengeContentStatus status = service.contentStatus("challenge-1", "professor-1", false);

        assertThat(status.complete()).isFalse();
        assertThat(status.missing()).singleElement().asString().startsWith("tests/grading.yml: ");
        assertThat(service.contentExists("challenge-1")).isFalse();
    }

    @Test
    void aSelectedComponentWithoutAnySuiteIsPublishedInModeOn() {
        when(provider.getRepositoryFiles(any(), any(), eq("tests"))).thenReturn(List.of(
                new WorkspaceFile("tests/grading.yml", "schemaVersion: 1\nprofile: java21-junit\nsuites: []\n"),
                new WorkspaceFile("tests/composition-evaluation.json", EVALUATION), HIDDEN_TEST));

        ChallengeContentStatus status = service.contentStatus("challenge-1", "professor-1", false);

        assertThat(status.complete()).as(status.missing().toString()).isTrue();
        assertThat(status.missing()).isEmpty();
    }

    @Test
    void aContractAbidingChallengeStaysPublishedInEveryMode() {
        when(provider.getRepositoryFiles(any(), any(), eq("tests"))).thenReturn(List.of(
                new WorkspaceFile("tests/grading.yml", JUNIT_GRADING), HIDDEN_TEST));

        for (GradingContractMode mode : GradingContractMode.values()) {
            setContractMode(mode);
            assertThat(service.contentStatus("challenge-1", "professor-1", false).complete()).as(mode.name())
                    .isTrue();
        }
    }

    @Test
    void shadowAcceptsTheSaveOfAChallengeTheContractRejectsAndWritesNoBlock() {
        setContractMode(GradingContractMode.SHADOW);
        when(provider.getRepositoryFiles(any(), any(), eq("tests"))).thenReturn(List.of(
                new WorkspaceFile("tests/grading.yml", JUNIT_GRADING),
                new WorkspaceFile("tests/composition-evaluation.json", EVALUATION), HIDDEN_TEST));

        service.syncTemplate("challenge-1", "professor-1", List.of(new WorkspaceFile("README.md", "# Updated")),
                List.of(), "Update the statement", null, ABSENT_REFS);

        verify(provider, never()).commitBranch(any(), any(), any());
        verify(provider).commitCode(any(), any(), any());
        assertThat(service.contentStatus("challenge-1", "professor-1", false).complete()).isTrue();
    }

    @Test
    void shadowDoesNotRejectASaveWithAProfileThePlatformDoesNotDispatch() {
        setContractMode(GradingContractMode.SHADOW);
        when(provider.getRepositoryFiles(any(), any(), eq("tests"))).thenReturn(List.of(
                new WorkspaceFile("tests/grading.yml", JUNIT_GRADING), HIDDEN_TEST));
        List<WorkspaceFile> edit = List.of(new WorkspaceFile("tests/grading.yml",
                JUNIT_GRADING.replace("java21-junit", "java21-spring")));

        service.syncTemplate("challenge-1", "professor-1", edit, List.of(), "Switch the profile", null,
                ABSENT_REFS);

        ArgumentCaptor<CommitCommand> hidden = ArgumentCaptor.forClass(CommitCommand.class);
        verify(provider).commitBranch(any(), any(), hidden.capture());
        assertThat(hidden.getValue().files()).filteredOn(file -> "tests/grading.yml".equals(file.path()))
                .singleElement().satisfies(file -> assertThat(file.content()).contains("java21-spring")
                        .doesNotContain("suite_to_component"));
    }

    // The contract settles the block when it can decide; the hidden test folders settle it otherwise.

    private static final String TWO_COMPONENT_EVALUATION = "{\"composition_version\":2,"
            + "\"selected_components\":[\"api-a\",\"web-ui\"],"
            + "\"components\":[{\"component_id\":\"api-a\",\"hidden_tests\":[]},"
            + "{\"component_id\":\"web-ui\",\"hidden_tests\":[]}]}";

    private static final String TWO_SUITE_GRADING = "schemaVersion: 1\nprofile: java21-junit\nsuites:\n"
            + "  - id: a-basic\n    points: 60\n    select: { classes: [ej4.ABasic] }\n"
            + "  - id: ui-smoke\n    points: 40\n    select: { classes: [hidden/smoke.test.js] }\n";

    private static final String FOLDER_MAP = "suite_to_component:\n  a-basic: api-a\n  ui-smoke: web-ui\n";

    private static final WorkspaceFile COMPONENT_API_TEST = new WorkspaceFile(
            "tests/components/api-a/src/test/java/ej4/ABasic.java", "package ej4; class ABasic {}");

    private static final WorkspaceFile COMPONENT_WEB_TEST = new WorkspaceFile(
            "tests/components/web-ui/hidden/smoke.test.js", "test('x', () => {});");

    private static final String ONE_COMPONENT_GRADING = "schemaVersion: 1\nprofile: java21-junit\nsuites:\n"
            + "  - id: students\n    points: 60\n"
            + "    select: { classes: [ar.edu.utn.hidden.HiddenTest] }\n"
            + "  - id: legacy\n    points: 40\n"
            + "    select: { classes: [ar.edu.utn.legacy.OldTest] }\n";

    private static final String CONTRACT_MAP = "suite_to_component: "
            + "# generated by Practical from tests/composition-evaluation.json\n  students: api\n  legacy: api\n";

    @Test
    void aSaveWithTwoSelectedComponentsWritesTheBlockTheFoldersDerive() {
        setContractMode(GradingContractMode.SHADOW);
        when(provider.getRepositoryFiles(any(), any(), eq("tests"))).thenReturn(List.of(
                new WorkspaceFile("tests/grading.yml", TWO_SUITE_GRADING),
                new WorkspaceFile("tests/composition-evaluation.json", TWO_COMPONENT_EVALUATION),
                COMPONENT_API_TEST, COMPONENT_WEB_TEST));

        service.syncTemplate("challenge-1", "professor-1", List.of(new WorkspaceFile("README.md", "# Updated")),
                List.of(), "Update the statement", null, ABSENT_REFS);

        ArgumentCaptor<CommitCommand> hidden = ArgumentCaptor.forClass(CommitCommand.class);
        verify(provider).commitBranch(any(), any(), hidden.capture());
        assertThat(hidden.getValue().files()).filteredOn(file -> "tests/grading.yml".equals(file.path()))
                .singleElement().satisfies(file -> assertThat(file.content())
                        .isEqualTo(TWO_SUITE_GRADING + FOLDER_MAP));
        verify(provider).commitCode(any(), any(), any());
    }

    @Test
    void aSaveWithOneSelectedComponentKeepsTheBlockTheContractDerives() {
        when(provider.getRepositoryFiles(any(), any(), eq("tests"))).thenReturn(List.of(
                new WorkspaceFile("tests/grading.yml", ONE_COMPONENT_GRADING),
                new WorkspaceFile("tests/composition-evaluation.json", EVALUATION), HIDDEN_TEST));

        service.syncTemplate("challenge-1", "professor-1", List.of(new WorkspaceFile("README.md", "# Updated")),
                List.of(), "Update the statement", null, ABSENT_REFS);

        ArgumentCaptor<CommitCommand> hidden = ArgumentCaptor.forClass(CommitCommand.class);
        verify(provider).commitBranch(any(), any(), hidden.capture());
        assertThat(hidden.getValue().files()).filteredOn(file -> "tests/grading.yml".equals(file.path()))
                .singleElement().satisfies(file -> assertThat(file.content())
                        .isEqualTo(ONE_COMPONENT_GRADING + CONTRACT_MAP));
    }

    // The folders decide where a suite lives: they read the classes, so the save must run them before the contract
    // settles a block that ignores them.

    private static final String ONE_SUITE_GRADING = "schemaVersion: 1\nprofile: java21-junit\nsuites:\n"
            + "  - id: students\n    points: 100\n"
            + "    select: { classes: [ar.edu.utn.hidden.HiddenTest] }\n";

    private static final String SPLIT_SUITE_GRADING = "schemaVersion: 1\nprofile: java21-junit\nsuites:\n"
            + "  - id: students\n    points: 100\n"
            + "    select: { classes: [ar.edu.utn.hidden.HiddenTest, ar.edu.utn.legacy.OldTest] }\n";

    private static final WorkspaceFile SELECTED_COMPONENT_TEST = new WorkspaceFile(
            "tests/components/api/src/test/java/ar/edu/utn/ok/OkTest.java", "package ar.edu.utn.ok; class OkTest {}");

    private static final WorkspaceFile SUPPORT_COMPONENT_TEST = new WorkspaceFile(
            "tests/components/web-ui/src/test/java/ar/edu/utn/hidden/HiddenTest.java",
            "package ar.edu.utn.hidden; class HiddenTest {}");

    private static final WorkspaceFile HIDDEN_TEST_IN_SELECTED_COMPONENT = new WorkspaceFile(
            "tests/components/api/src/test/java/ar/edu/utn/hidden/HiddenTest.java",
            "package ar.edu.utn.hidden; class HiddenTest {}");

    private static final WorkspaceFile LEGACY_TEST_IN_SUPPORT_COMPONENT = new WorkspaceFile(
            "tests/components/web-ui/src/test/java/ar/edu/utn/legacy/OldTest.java",
            "package ar.edu.utn.legacy; class OldTest {}");

    private static final WorkspaceFile EXTRA_TEST_IN_SELECTED_COMPONENT = new WorkspaceFile(
            "tests/components/api/src/test/java/ar/edu/utn/extra/ExtraTest.java",
            "package ar.edu.utn.extra; class ExtraTest {}");

    private static final String TWO_SUITES_IN_SELECTED_COMPONENT = "schemaVersion: 1\nprofile: java21-junit\n"
            + "suites:\n  - id: students\n    points: 60\n"
            + "    select: { classes: [ar.edu.utn.hidden.HiddenTest] }\n"
            + "  - id: extra\n    points: 40\n    select: { classes: [ar.edu.utn.extra.ExtraTest] }\n";

    @Test
    void aSaveWithOneSelectedComponentWritesTheBlockTheFoldersDerive() {
        when(provider.getRepositoryFiles(any(), any(), eq("tests"))).thenReturn(List.of(
                new WorkspaceFile("tests/grading.yml", TWO_SUITES_IN_SELECTED_COMPONENT),
                new WorkspaceFile("tests/composition-evaluation.json", EVALUATION),
                HIDDEN_TEST_IN_SELECTED_COMPONENT, EXTRA_TEST_IN_SELECTED_COMPONENT));

        service.syncTemplate("challenge-1", "professor-1", List.of(new WorkspaceFile("README.md", "# Updated")),
                List.of(), "Update the statement", null, ABSENT_REFS);

        ArgumentCaptor<CommitCommand> hidden = ArgumentCaptor.forClass(CommitCommand.class);
        verify(provider).commitBranch(any(), any(), hidden.capture());
        assertThat(hidden.getValue().files()).filteredOn(file -> "tests/grading.yml".equals(file.path()))
                .singleElement().satisfies(file -> assertThat(file.content()).isEqualTo(
                        TWO_SUITES_IN_SELECTED_COMPONENT + "suite_to_component:\n  students: api\n  extra: api\n"));
    }

    @Test
    void aSaveWithTwoSelectedComponentsWritesTheDerivedBlockWhenTheContractEnforces() {
        when(provider.getRepositoryFiles(any(), any(), eq("tests"))).thenReturn(List.of(
                new WorkspaceFile("tests/grading.yml", TWO_SUITE_GRADING),
                new WorkspaceFile("tests/composition-evaluation.json", TWO_COMPONENT_EVALUATION),
                COMPONENT_API_TEST, COMPONENT_WEB_TEST));

        service.syncTemplate("challenge-1", "professor-1", List.of(new WorkspaceFile("README.md", "# Updated")),
                List.of(), "Update the statement", null, ABSENT_REFS);

        ArgumentCaptor<CommitCommand> hidden = ArgumentCaptor.forClass(CommitCommand.class);
        verify(provider).commitBranch(any(), any(), hidden.capture());
        assertThat(hidden.getValue().files()).filteredOn(file -> "tests/grading.yml".equals(file.path()))
                .singleElement().satisfies(file -> assertThat(file.content())
                        .isEqualTo(TWO_SUITE_GRADING + FOLDER_MAP));
        verify(provider).commitCode(any(), any(), any());
    }

    @Test
    void aSaveWithOneSelectedComponentRefusesASuiteInTheFolderOfAnotherComponent() {
        when(provider.getRepositoryFiles(any(), any(), eq("tests"))).thenReturn(List.of(
                new WorkspaceFile("tests/grading.yml", ONE_SUITE_GRADING),
                new WorkspaceFile("tests/composition-evaluation.json", EVALUATION),
                SELECTED_COMPONENT_TEST, SUPPORT_COMPONENT_TEST));

        assertThatThrownBy(() -> service.syncTemplate("challenge-1", "professor-1",
                List.of(new WorkspaceFile("README.md", "# Updated")), List.of(), "Update the statement", null,
                ABSENT_REFS))
                .isInstanceOfSatisfying(GradingSuiteMappingException.class, refused -> {
                    assertThat(refused.code()).isEqualTo(PracticalErrorCode.PRACTICAL_GRADING_SUITE_IN_SUPPORT_COMPONENT);
                    assertThat(refused.getMessage()).contains("students", "tests/components/web-ui/");
                });
        verify(provider, never()).commitBranch(any(), any(), any());
        verify(provider, never()).commitCode(any(), any(), any());
    }

    @Test
    void aSaveWithOneSelectedComponentRefusesASuiteSplitAcrossTwoFolders() {
        when(provider.getRepositoryFiles(any(), any(), eq("tests"))).thenReturn(List.of(
                new WorkspaceFile("tests/grading.yml", SPLIT_SUITE_GRADING),
                new WorkspaceFile("tests/composition-evaluation.json", EVALUATION),
                HIDDEN_TEST_IN_SELECTED_COMPONENT, LEGACY_TEST_IN_SUPPORT_COMPONENT));
        assertThatThrownBy(() -> service.syncTemplate("challenge-1", "professor-1",
                List.of(new WorkspaceFile("README.md", "# Updated")), List.of(), "Update the statement", null,
                ABSENT_REFS))
                .isInstanceOfSatisfying(GradingSuiteMappingException.class, refused -> {
                    assertThat(refused.code()).isEqualTo(PracticalErrorCode.PRACTICAL_GRADING_SUITE_SPANS_COMPONENTS);
                    assertThat(refused.getMessage()).contains("students", "tests/components/api/",
                            "tests/components/web-ui/");
                });
        verify(provider, never()).commitBranch(any(), any(), any());
        verify(provider, never()).commitCode(any(), any(), any());
    }

    @ParameterizedTest
    @EnumSource(GradingContractMode.class)
    void everyContractModeRefusesASuiteInTheFolderOfAnotherComponent(GradingContractMode mode) {
        setContractMode(mode);
        when(provider.getRepositoryFiles(any(), any(), eq("tests"))).thenReturn(List.of(
                new WorkspaceFile("tests/grading.yml", ONE_SUITE_GRADING),
                new WorkspaceFile("tests/composition-evaluation.json", EVALUATION),
                SELECTED_COMPONENT_TEST, SUPPORT_COMPONENT_TEST));

        assertThatThrownBy(() -> service.syncTemplate("challenge-1", "professor-1",
                List.of(new WorkspaceFile("README.md", "# Updated")), List.of(), "Update the statement", null,
                ABSENT_REFS))
                .isInstanceOfSatisfying(GradingSuiteMappingException.class, refused ->
                        assertThat(refused.code())
                                .isEqualTo(PracticalErrorCode.PRACTICAL_GRADING_SUITE_IN_SUPPORT_COMPONENT));
        verify(provider, never()).commitBranch(any(), any(), any());
        verify(provider, never()).commitCode(any(), any(), any());
    }

    @Test
    void aSaveWithoutACompositionCommitsTheGradingFileByteForByte() {
        when(provider.getRepositoryFiles(any(), any(), eq("tests"))).thenReturn(List.of(
                new WorkspaceFile("tests/grading.yml", "# fixture only"), HIDDEN_TEST));

        service.syncTemplate("challenge-1", "professor-1", List.of(new WorkspaceFile("README.md", "# Updated"),
                new WorkspaceFile("tests/grading.yml", TWO_SUITE_GRADING)), List.of(), "Update the statement", null,
                ABSENT_REFS);

        ArgumentCaptor<CommitCommand> hidden = ArgumentCaptor.forClass(CommitCommand.class);
        verify(provider).commitBranch(any(), any(), hidden.capture());
        assertThat(hidden.getValue().files()).filteredOn(file -> "tests/grading.yml".equals(file.path()))
                .singleElement().satisfies(file -> assertThat(file.content()).isEqualTo(TWO_SUITE_GRADING));
    }

    @Test
    void aSaveWhoseMapIsAlreadyCorrectCreatesNoTestsCommit() {
        String mapped = TWO_SUITE_GRADING + "suite_to_component: { ui-smoke: web-ui, a-basic: api-a } # ok\n";
        when(provider.getRepositoryFiles(any(), any(), eq("tests"))).thenReturn(List.of(
                new WorkspaceFile("tests/grading.yml", mapped),
                new WorkspaceFile("tests/composition-evaluation.json", TWO_COMPONENT_EVALUATION),
                COMPONENT_API_TEST, COMPONENT_WEB_TEST));

        service.syncTemplate("challenge-1", "professor-1", List.of(new WorkspaceFile("README.md", "# Updated")),
                List.of(), "Update the statement", null, ABSENT_REFS);

        verify(provider, never()).commitBranch(any(), any(), any());
        verify(provider).commitCode(any(), any(), any());
    }

    private void setContractMode(GradingContractMode mode) {
        GradingContractProperties settings = new GradingContractProperties();
        settings.setMode(mode);
        service.setGradingContract(new GradingContractService(new DispatchProfileResolver(toolchains,
                SpringContractStacks.dispatch(true)), settings));
    }
}
