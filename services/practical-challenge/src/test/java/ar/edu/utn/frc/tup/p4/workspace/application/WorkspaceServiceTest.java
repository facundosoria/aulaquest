package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.assessment.access.application.TeachingCourseAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.CSharpToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.events.kafka.EventPublisher;
import ar.edu.utn.frc.tup.p4.events.kafka.PracticalContentPersistedPayload;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeEditForbiddenException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.services.AttemptFreezeService;
import ar.edu.utn.frc.tup.p4.services.ChallengeAccessPolicy;
import ar.edu.utn.frc.tup.p4.services.RequestTeachingMemberships;
import ar.edu.utn.frc.tup.p4.workspace.application.port.CourseGitConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.application.port.OrganizationGitRepositoryConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.application.port.ProfessorIdentityProvider;
import ar.edu.utn.frc.tup.p4.workspace.domain.AccessLevel;
import ar.edu.utn.frc.tup.p4.workspace.domain.ChallengeContentStatus;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitResult;
import ar.edu.utn.frc.tup.p4.workspace.domain.CreateWorkspaceCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.VerifiedTemplateSnapshot;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceRepository;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ChallengeTemplateNotReadyException;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitTreeEntry;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.OrganizationGitRepositoryConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.ProfessorIdentity;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceGitStatus;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.AttemptOwnerMismatchException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.CourseAccessDeniedException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.IncompleteChallengeContentException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.InvalidCommitMessageException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.InvalidWorkspacePathException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.MisplacedTestSourceException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProfessorGitNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderClientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderNotFoundException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.TemplateCommitIncompleteException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.GitProviderFactory;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewSaveGuard;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewService;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewRunner;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixSavePendingException;
import ar.edu.utn.frc.tup.p4.bugfix.application.DraftGradingValidator;
import ar.edu.utn.frc.tup.p4.bugfix.domain.BaselineOutcome;
import ar.edu.utn.frc.tup.p4.bugfix.domain.BaselineStatus;
import ar.edu.utn.frc.tup.p4.bugfix.infrastructure.BugFixPreviewEntity;
import ar.edu.utn.frc.tup.p4.bugfix.infrastructure.BugFixPreviewRepository;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.LanguageEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileEntity;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class WorkspaceServiceTest {

    @Test
    void verifiesTheResolvedTemplateThroughTheSelectedProviderWithoutDatabaseWrites() {
        GitCourseConfig config = new GitCourseConfig(GitProviderType.GITHUB, "org", "https://api.github.com");
        CreateWorkspaceCommand command = snapshotCommand();
        WorkspaceRepository repository = new WorkspaceRepository("org/student", "https://github.com/org/student",
                "main", "default-head");
        VerifiedTemplateSnapshot expected = new VerifiedTemplateSnapshot(COMMIT_SHA, "attempt-head", "tree");
        when(provider.verifyTemplateSnapshot(config, command, repository, COMMIT_SHA)).thenReturn(expected);

        assertThat(service.verifyTemplateSnapshot(config, command, repository, COMMIT_SHA)).isEqualTo(expected);
        verify(attemptRepository, never()).save(any());
        verify(provider, never()).getOrCreateStudentRepository(any(), any());
    }

    @Test
    void propagatesDriftWithoutRetryingOrWritingAnAttempt() {
        GitCourseConfig config = new GitCourseConfig(GitProviderType.GITHUB, "org", "https://api.github.com");
        CreateWorkspaceCommand command = snapshotCommand();
        WorkspaceRepository repository = new WorkspaceRepository("org/student", "https://github.com/org/student",
                "main", "default-head");
        when(provider.verifyTemplateSnapshot(config, command, repository, COMMIT_SHA))
                .thenThrow(new ChallengeTemplateNotReadyException("Template drift"));

        assertThatThrownBy(() -> service.verifyTemplateSnapshot(config, command, repository, COMMIT_SHA))
                .isInstanceOf(ChallengeTemplateNotReadyException.class);
        verify(provider, times(1)).verifyTemplateSnapshot(config, command, repository, COMMIT_SHA);
        verify(attemptRepository, never()).save(any());
    }

    @Test
    void unsupportedProviderCannotManufactureVerification() {
        GitProviderPort demo = mock(GitProviderPort.class, org.mockito.Mockito.CALLS_REAL_METHODS);
        assertThatThrownBy(() -> demo.verifyTemplateSnapshot(null, snapshotCommand(), null, COMMIT_SHA))
                .isInstanceOf(WorkspaceNotConfiguredException.class);
    }

    private CreateWorkspaceCommand snapshotCommand() {
        return new CreateWorkspaceCommand("https://github.com/org/template", "student", ATTEMPT_ID,
                STUDENT_ID, ar.edu.utn.frc.tup.p4.workspace.domain.AccessLevel.NONE, "course-1");
    }

    private static final String ATTEMPT_ID = "attempt-1";
    private static final String STUDENT_ID = "student-1";
    private static final String COMMIT_SHA = "0123456789abcdef0123456789abcdef01234567";

    private static final String TESTS_COMMIT_SHA = "89abcdef0123456789abcdef0123456789abcdef";
    private static final String COHORT = "22222222-2222-2222-2222-222222222222";
    private static final String LETTER_COHORT = "a1b2c3d4-e5f6-7890-abcd-ef1234567890";
    private static final java.util.UUID ORGANIZATION =
            java.util.UUID.fromString("33333333-3333-3333-3333-333333333333");

    private GitProviderFactory providerFactory;
    private CourseGitConfigPort courseGitConfigPort;
    private OrganizationGitRepositoryConfigPort organizationGitRepositoryConfigPort;
    private AttemptJpaRepository attemptRepository;
    private PracticalChallengeJpaRepository challengeRepository;
    private EventPublisher eventPublisher;
    private AttemptFreezeService attemptFreezeService;
    private TransactionTemplate transactionTemplate;
    private GitProviderPort provider;
    private TeachingCourseAccessPolicy teachingAccess;
    private TeachingMembershipPort membershipPort;
    private ChallengeAccessPolicy challengeAccess;
    private WorkspaceGitProperties properties;
    private AttemptEntity attempt;
    private PracticalChallengeEntity challenge;
    private WorkspaceService service;
    private ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewSaveGuard previewGuard;

    private ProfessorIdentityProvider professorIdentityProvider;
    private ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteCoordinator writeCoordinator;
    private ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefReader refReader;

    @BeforeEach
    void setUp() {
        providerFactory = mock(GitProviderFactory.class);
        courseGitConfigPort = mock(CourseGitConfigPort.class);
        organizationGitRepositoryConfigPort = mock(OrganizationGitRepositoryConfigPort.class);
        attemptRepository = mock(AttemptJpaRepository.class);
        challengeRepository = mock(PracticalChallengeJpaRepository.class);
        eventPublisher = mock(EventPublisher.class);
        provider = mock(GitProviderPort.class);
        writeCoordinator = mock(ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteCoordinator.class);
        refReader = mock(ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefReader.class);
        when(refReader.readBranchRefs(any())).thenReturn(
                ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefMap.empty());
        when(writeCoordinator.acquire(any(), any(), any())).thenAnswer(invocation ->
                new ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteLease(
                        java.util.UUID.randomUUID(), invocation.getArgument(0), invocation.getArgument(1),
                        "token", Instant.now().plusSeconds(300)));
        when(writeCoordinator.renew(any())).thenAnswer(invocation -> invocation.getArgument(0));
        attemptFreezeService = new AttemptFreezeService(attemptRepository, eventPublisher);
        org.springframework.test.util.ReflectionTestUtils.setField(attemptFreezeService, "rubrics",
                mock(ar.edu.utn.frc.tup.p4.services.EvaluationRubricService.class));
        transactionTemplate = new TransactionTemplate(mock(PlatformTransactionManager.class));

        properties = new WorkspaceGitProperties();
        properties.setEditorRoot("");
        properties.setCommitAuthorEmailDomain("students.local");
        WorkspaceRetryPolicy retryPolicy = new WorkspaceRetryPolicy(2, millis -> { }, () -> 0L);
        teachingAccess = mock(TeachingCourseAccessPolicy.class);
        membershipPort = mock(TeachingMembershipPort.class);
        challengeAccess = new ChallengeAccessPolicy(new RequestTeachingMemberships(membershipPort));
        previewGuard = mock(ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewSaveGuard.class);
        professorIdentityProvider = mock(ProfessorIdentityProvider.class);
        when(professorIdentityProvider.professorIdentityFor(any())).thenReturn(
                new ProfessorIdentity("professor-login", "professor@example.edu"));
        when(professorIdentityProvider.professorIdentityFor(any(), any())).thenReturn(
                new ProfessorIdentity("professor-login", "professor@example.edu"));
        service = new WorkspaceService(providerFactory, courseGitConfigPort, new WorkspaceAttemptGuard(properties),
                properties, retryPolicy, attemptRepository, challengeRepository, eventPublisher,
                transactionTemplate, teachingAccess, challengeAccess,
                new ToolchainRegistry(List.of(new JavaToolchainModule(), new CSharpToolchainModule())),
                writeCoordinator, refReader, previewGuard, professorIdentityProvider);
        service.setOrganizationGitRepositoryConfigPort(organizationGitRepositoryConfigPort);
        when(organizationGitRepositoryConfigPort.resolve(any())).thenReturn(new OrganizationGitRepositoryConfig(
                GitProviderType.GITHUB, "org", java.net.URI.create("https://api.github.com"), 42L));

        challenge = PracticalChallengeEntity.builder()
                .id("challenge-1")
                .organizationId(ORGANIZATION)
                .courseId("course-1")
                .userCreatorId("professor-1")
                .statement("# Add two numbers")
                .repositoryUrl("https://git.test/org/challenge-1-template")
                .build();
        challenge.recordRepositorySlug("add-two-numbers-teacher-login");
        attempt = AttemptEntity.builder()
                .id(ATTEMPT_ID)
                .practicalChallenge(challenge)
                .repositoryUrl("https://git.test/org/student-repository")
                .creationDatetime(Instant.now())
                .studentId(STUDENT_ID)
                .courseCohortId(COHORT)
                .studentLegajo("12345678")
                .authorLogin("student-login")
                .authorEmail("student@example.edu")
                .build();
        attempt.recordRepositoryName("add-two-numbers-teacher-login-12345678-1", 1);

        when(attemptRepository.findByIdWithChallenge(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(attemptRepository.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(challengeRepository.findById("challenge-1")).thenReturn(Optional.of(challenge));
        when(eventPublisher.practicalContentAnnounced(any())).thenReturn(true);
        when(courseGitConfigPort.findByCourseId("course-1")).thenReturn(Optional.of(
                new GitCourseConfig(GitProviderType.GITHUB, "org", "https://api.github.com")));
        when(courseGitConfigPort.findByCohortId(COHORT)).thenReturn(Optional.of(
                new GitCourseConfig(GitProviderType.GITHUB, "org", "https://api.github.com")));
        when(providerFactory.getProvider(GitProviderType.GITHUB)).thenReturn(provider);
    }

    @Test
    void contentStatusReportsTheMissingPiecesToTheProfessor() {
        when(provider.getFiles(any(), any(), any(), eq(true))).thenReturn(List.of(
                new WorkspaceFile("README.md", "# Add two numbers")));

        ChallengeContentStatus status = service.contentStatus("challenge-1", "professor-1", false);

        assertThat(status.complete()).isFalse();
        assertThat(status.missing()).containsExactly("src/main/java/", "pom.xml",
                "tests/grading.yml", "tests/src/test/java/ar/edu/utn/hidden/");
    }

    @Test
    void contentStatusReportsCompleteWhenEveryPieceIsThere() {
        when(provider.getFiles(any(), any(), any(), eq(true))).thenReturn(List.of(
                new WorkspaceFile("README.md", "# Add two numbers"),
                new WorkspaceFile("pom.xml", "<project/>"),
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}")));
        when(provider.getRepositoryFiles(any(), any(), eq("tests"))).thenReturn(List.of(
                new WorkspaceFile("tests/grading.yml", "suite: sumas"),
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java", "class HiddenTest {}")));

        ChallengeContentStatus status = service.contentStatus("challenge-1", "professor-1", false);

        assertThat(status.complete()).isTrue();
        assertThat(status.missing()).isEmpty();
    }

    @Test
    void missingContentOfGivesTheSameVerdictAsTheContentStatusForTheSameFiles() {
        List<WorkspaceFile> partial = List.of(new WorkspaceFile("README.md", "# Add two numbers"));
        when(provider.getFiles(any(), any(), any(), eq(true))).thenReturn(partial);

        assertThat(service.missingContentOf(challenge, partial, List.of()))
                .isEqualTo(service.contentStatus("challenge-1", "professor-1", false).missing())
                .containsExactly("src/main/java/", "pom.xml", "tests/grading.yml",
                        "tests/src/test/java/ar/edu/utn/hidden/");

        List<WorkspaceFile> complete = List.of(new WorkspaceFile("README.md", "# Add two numbers"),
                new WorkspaceFile("pom.xml", "<project/>"),
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}"));
        List<WorkspaceFile> testsBranch = List.of(new WorkspaceFile("tests/grading.yml", "suite: sumas"),
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java", "class HiddenTest {}"),
                new WorkspaceFile("unrelated.txt", "not a test file"));

        assertThat(service.missingContentOf(challenge, complete, testsBranch)).isEmpty();
    }

    @Test
    void missingContentAtReadsThePinnedCommitsInsteadOfTheBranchHeads() {
        String pinnedMain = "a".repeat(40);
        String pinnedTests = "b".repeat(40);
        when(provider.supportsPreparedRefUpdate()).thenReturn(true);
        when(provider.getFiles(any(), any(), eq(pinnedMain), eq(true))).thenReturn(List.of(
                new WorkspaceFile("README.md", "# Add two numbers"),
                new WorkspaceFile("pom.xml", "<project/>"),
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}")));
        when(provider.getRepositoryFiles(any(), any(), eq(pinnedTests))).thenReturn(List.of(
                new WorkspaceFile("tests/grading.yml", "suite: sumas"),
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java", "class HiddenTest {}")));

        assertThat(service.missingContentAt(challenge, pinnedMain, pinnedTests)).isEmpty();
        verify(provider).getFiles(any(), any(), eq(pinnedMain), eq(true));
        verify(provider, never()).getFiles(any(), any(), eq("main"), eq(true));
    }

    @Test
    void contentStatusOfABugHuntingChallengeAsksForTheAnswerKeyInsteadOfMaven() {
        PracticalChallengeEntity bugHunting = PracticalChallengeEntity.builder().id("challenge-bug")
                .organizationId(ORGANIZATION).courseId("course-1")
                .userCreatorId("professor-1").repositoryUrl("https://git.test/org/bug-template")
                .challengeType(ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity.builder().id("java-bug-hunting-v1")
                        .build()).build();
        when(challengeRepository.findById("challenge-bug")).thenReturn(Optional.of(bugHunting));
        when(provider.getFiles(any(), any(), any(), eq(true))).thenReturn(List.of(
                new WorkspaceFile("README.md", "# Find the bug"),
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "a\nb\nc\n")));
        when(provider.getRepositoryFiles(any(), any(), eq("tests"))).thenReturn(List.of());

        assertThat(service.contentStatus("challenge-bug", "professor-1", false).missing())
                .containsExactly("tests/answer-key.yml");

        when(provider.getRepositoryFiles(any(), any(), eq("tests"))).thenReturn(List.of(
                new WorkspaceFile("tests/answer-key.yml",
                        "schema_version: 1\ntype: BUG_HUNTING\nbugs:\n  - id: b1\n    lines: { from: 2, to: 2 }\n")));

        assertThat(service.contentStatus("challenge-bug", "professor-1", false).complete()).isTrue();
    }

    @Test
    void readsAnInlineTemplateAtTheVersionsOfBothBranches() {
        PracticalChallengeEntity versioned = PracticalChallengeEntity.builder().id("challenge-v")
                .organizationId(ORGANIZATION).courseId("course-1")
                .repositoryUrl("https://git.test/org/v-template").versionCommitSha("main-sha")
                .testsVersionCommitSha("tests-sha").build();
        when(challengeRepository.findById("challenge-v")).thenReturn(Optional.of(versioned));
        when(provider.getRepositoryFiles(any(), any(), eq("main-sha"))).thenReturn(List.of(
                new WorkspaceFile("README.md", "# Read")));
        when(provider.getRepositoryFiles(any(), any(), eq("tests-sha"))).thenReturn(List.of(
                new WorkspaceFile("tests/answer-key.yml", "key")));

        InlineTemplateSnapshot snapshot = service.readInlineTemplate("challenge-v");

        assertThat(snapshot.mainCommitSha()).isEqualTo("main-sha");
        assertThat(snapshot.mainFiles()).extracting(WorkspaceFile::path).containsExactly("README.md");
        assertThat(snapshot.hiddenFiles()).extracting(WorkspaceFile::path).containsExactly("tests/answer-key.yml");

        when(provider.getRepositoryFiles(any(), any(), eq("main"))).thenReturn(List.of());
        when(provider.getRepositoryFiles(any(), any(), eq("tests"))).thenReturn(List.of());
        assertThat(service.readInlineTemplate("challenge-1").mainCommitSha()).isEqualTo("main");
    }

    @Test
    void contentExistsIsTrueWhenOnlyAVariantOfThePoolIsReady() {
        String baseUrl = "https://git.test/org/pool-base-template";
        String variantUrl = "https://git.test/org/pool-variant-template";
        PracticalChallengeEntity pool = PracticalChallengeEntity.builder().id("challenge-pool")
                .organizationId(ORGANIZATION).courseId("course-1")
                .courseCohortId(COHORT).repositoryUrl(baseUrl).statement("# Find the bug")
                .challengeType(ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity.builder()
                        .id("java-bug-hunting-v1").build()).build();
        PracticalChallengeEntity variant = PracticalChallengeEntity.builder().id("challenge-pool-variant")
                .organizationId(ORGANIZATION)
                .challengeId("challenge-pool").courseId("course-1").courseCohortId(COHORT)
                .repositoryUrl(variantUrl).statement("# Find the bug")
                .challengeType(ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity.builder()
                        .id("java-bug-hunting-v1").build()).build();
        when(challengeRepository.findById("challenge-pool")).thenReturn(Optional.of(pool));
        when(challengeRepository.findById("challenge-pool-variant")).thenReturn(Optional.of(variant));
        when(challengeRepository.findPoolCandidates("challenge-pool", COHORT, "java-bug-hunting-v1",
                ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus.READY, ORGANIZATION))
                .thenReturn(List.of(variant));
        when(provider.getFiles(any(), eq(baseUrl), any(), eq(true))).thenReturn(List.of(
                new WorkspaceFile("README.md", "# Find the bug")));
        when(provider.getRepositoryFiles(any(), eq(baseUrl), eq("tests"))).thenReturn(List.of());
        when(provider.getFiles(any(), eq(variantUrl), any(), eq(true))).thenReturn(List.of(
                new WorkspaceFile("README.md", "# Find the bug"),
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "a\nb\nc\n")));
        when(provider.getRepositoryFiles(any(), eq(variantUrl), eq("tests"))).thenReturn(List.of(
                new WorkspaceFile("tests/answer-key.yml",
                        "schema_version: 1\ntype: BUG_HUNTING\nbugs:\n  - id: b1\n    lines: { from: 2, to: 2 }\n")));

        assertThat(service.contentStatus("challenge-pool", null, true).complete()).isFalse();
        assertThat(service.contentExists("challenge-pool")).isTrue();
    }

    @Test
    void contentStatusRejectsAForeignProfessor() {
        assertThatThrownBy(() -> service.contentStatus("challenge-1", "professor-2", false))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
    }

    @Test
    void contentStatusAcceptsAServiceCallerThatDoesNotOwnTheChallenge() {
        when(provider.getFiles(any(), any(), any(), eq(true))).thenReturn(List.of());

        ChallengeContentStatus status = service.contentStatus("challenge-1", "challenges-service", true);

        assertThat(status.complete()).isFalse();
        assertThat(status.missing()).containsExactly(
                "src/main/java/", "pom.xml", "README.md",
                "tests/grading.yml", "tests/src/test/java/ar/edu/utn/hidden/");
    }

    @Test
    void contentExistsIsFalseWhilePiecesAreMissingAndNeedsNoCallerId() {
        when(provider.getFiles(any(), any(), any(), eq(true))).thenReturn(List.of(
                new WorkspaceFile("README.md", "# Add two numbers")));

        assertThat(service.contentExists("challenge-1")).isFalse();
    }

    @Test
    void contentExistsIsTrueOnceEveryPieceIsThere() {
        when(provider.getFiles(any(), any(), any(), eq(true))).thenReturn(List.of(
                new WorkspaceFile("README.md", "# Add two numbers"),
                new WorkspaceFile("pom.xml", "<project/>"),
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}")));
        when(provider.getRepositoryFiles(any(), any(), eq("tests"))).thenReturn(List.of(
                new WorkspaceFile("tests/grading.yml", "suite: sumas"),
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java", "class HiddenTest {}")));

        assertThat(service.contentExists("challenge-1")).isTrue();
    }

    @Test
    void syncCommitsTheFilesAndPersistsTheNewHead() {
        when(provider.commitCode(any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));

        CommitResult result = service.sync(ATTEMPT_ID, STUDENT_ID,
                List.of(new WorkspaceFile("Main.java", "code")));

        assertThat(result.commitSha()).isEqualTo(COMMIT_SHA);
        assertThat(attempt.getHeadSha()).isEqualTo(COMMIT_SHA);
        verify(attemptRepository).save(attempt);
    }

    @Test
    void legacyAttemptWithoutVerifiedAuthorSnapshotCannotCreateStudentCommit() {
        AttemptEntity legacy = AttemptEntity.builder().id(ATTEMPT_ID).practicalChallenge(challenge)
                .repositoryUrl("https://git.test/org/legacy-shared-repository")
                .creationDatetime(Instant.now()).studentId(STUDENT_ID).studentLegajo("12345678").build();
        when(attemptRepository.findByIdWithChallenge(ATTEMPT_ID)).thenReturn(Optional.of(legacy));

        assertThatThrownBy(() -> service.sync(ATTEMPT_ID, STUDENT_ID,
                List.of(new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}"))))
                .isInstanceOf(WorkspaceNotConfiguredException.class)
                .hasMessageContaining("evidence only");
        assertThatThrownBy(() -> service.getFiles(ATTEMPT_ID, STUDENT_ID, null))
                .isInstanceOf(WorkspaceNotConfiguredException.class);
        assertThatThrownBy(() -> service.commitForSubmission(ATTEMPT_ID, STUDENT_ID,
                List.of(new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}"))))
                .isInstanceOf(WorkspaceNotConfiguredException.class);
        verify(provider, never()).commitCode(any(), any(), any());
    }

    @Test
    void syncUsesThePersistedGitAuthorSnapshot() {
        attempt = AttemptEntity.builder().id(ATTEMPT_ID).practicalChallenge(challenge)
                .repositoryUrl("https://git.test/org/student-repository").creationDatetime(Instant.now())
                .studentId(STUDENT_ID).courseCohortId(COHORT).studentLegajo("12345678")
                .authorLogin("verified-login")
                .authorEmail("verified@example.edu").build();
        when(attemptRepository.findByIdWithChallenge(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(attemptRepository.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(provider.commitCode(any(), any(), any())).thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));

        service.sync(ATTEMPT_ID, STUDENT_ID, List.of(new WorkspaceFile("Main.java", "code")));

        ArgumentCaptor<CommitCommand> command = ArgumentCaptor.forClass(CommitCommand.class);
        verify(provider).commitCode(any(), any(), command.capture());
        assertThat(command.getValue().authorName()).isEqualTo("verified-login");
        assertThat(command.getValue().authorEmail()).isEqualTo("verified@example.edu");
    }

    @Test
    void syncRejectsAttemptsWithoutAVerifiedAuthorSnapshotBeforeProviderWrite() {
        attempt = AttemptEntity.builder().id(ATTEMPT_ID).practicalChallenge(challenge)
                .repositoryUrl("https://git.test/org/student-repository").creationDatetime(Instant.now())
                .studentId(STUDENT_ID).courseCohortId(COHORT).build();
        when(attemptRepository.findByIdWithChallenge(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        assertThatThrownBy(() -> service.sync(ATTEMPT_ID, STUDENT_ID,
                List.of(new WorkspaceFile("Main.java", "code"))))
                .isInstanceOf(WorkspaceNotConfiguredException.class);
        verify(provider, never()).commitCode(any(), any(), any());
    }

    @Test
    void syncRejectsAFileOutsideTheEditorRoot() {
        assertThatThrownBy(() -> service.sync(ATTEMPT_ID, STUDENT_ID,
                List.of(new WorkspaceFile("tests/grader.py", "assert True"))))
                .isInstanceOf(InvalidWorkspacePathException.class);

        verify(provider, times(0)).commitCode(any(), any(), any());
    }

    @Test
    void syncRejectsAFileWithAParentTraversal() {
        assertThatThrownBy(() -> service.sync(ATTEMPT_ID, STUDENT_ID,
                List.of(new WorkspaceFile("src/../../tests/grader.py", "assert True"))))
                .isInstanceOf(InvalidWorkspacePathException.class);

        verify(provider, times(0)).commitCode(any(), any(), any());
    }

    @Test
    void syncRetriesOnceWhenTheProviderReportsAConflict() {
        when(provider.commitCode(any(), any(), any()))
                .thenThrow(new RepositoryConflictException("the ref moved"))
                .thenReturn(new CommitResult(COMMIT_SHA, ATTEMPT_ID, Instant.now()));

        CommitResult result = service.sync(ATTEMPT_ID, STUDENT_ID,
                List.of(new WorkspaceFile("Main.java", "code")));

        assertThat(result.commitSha()).isEqualTo(COMMIT_SHA);
        verify(provider, times(2)).commitCode(any(), any(), any());
    }

    @Test
    void syncRejectsWhenTheAttemptWasFrozenByExecution() {
        attemptFreezeService.freeze(ATTEMPT_ID, COMMIT_SHA);

        assertThatThrownBy(() -> service.sync(ATTEMPT_ID, STUDENT_ID,
                List.of(new WorkspaceFile("Main.java", "code"))))
                .isInstanceOf(RepositoryConflictException.class);

        verify(provider, times(0)).commitCode(any(), any(), any());
    }

    @Test
    void syncRejectsAfterCommitForSubmissionIsFrozen() {
        when(provider.commitCode(any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, ATTEMPT_ID, Instant.now()));

        CommitResult commit = service.commitForSubmission(ATTEMPT_ID, STUDENT_ID,
                List.of(new WorkspaceFile("Main.java", "code")));
        attemptFreezeService.freeze(ATTEMPT_ID, commit.commitSha());

        assertThatThrownBy(() -> service.sync(ATTEMPT_ID, STUDENT_ID,
                List.of(new WorkspaceFile("Main.java", "other code"))))
                .isInstanceOf(RepositoryConflictException.class);

        verify(provider, times(1)).commitCode(any(), any(), any());
    }

    @Test
    void commitForSubmissionRejectsWhenTheAttemptWasFrozenByExecution() {
        attemptFreezeService.freeze(ATTEMPT_ID, COMMIT_SHA);

        assertThatThrownBy(() -> service.commitForSubmission(ATTEMPT_ID, STUDENT_ID,
                List.of(new WorkspaceFile("Main.java", "code"))))
                .isInstanceOf(RepositoryConflictException.class);

        verify(provider, times(0)).commitCode(any(), any(), any());
    }

    @Test
    void commitForSubmissionCommitsWithoutFreezingAndRejectsAfterFreeze() {
        when(provider.commitCode(any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, ATTEMPT_ID, Instant.now()));

        CommitResult result = service.commitForSubmission(ATTEMPT_ID, STUDENT_ID,
                List.of(new WorkspaceFile("Main.java", "code")));

        assertThat(result.commitSha()).isEqualTo(COMMIT_SHA);
        assertThat(attempt.getSubmittedSha()).isNull();
        assertThat(attempt.getSubmissionDatetime()).isNull();

        attemptFreezeService.freeze(ATTEMPT_ID, result.commitSha());

        assertThatThrownBy(() -> service.commitForSubmission(ATTEMPT_ID, STUDENT_ID,
                List.of(new WorkspaceFile("Main.java", "other"))))
                .isInstanceOf(RepositoryConflictException.class);
        verify(provider, times(1)).commitCode(any(), any(), any());
    }

    @Test
    void commitForSubmissionRejectsAFileOutsideTheEditorRoot() {
        assertThatThrownBy(() -> service.commitForSubmission(ATTEMPT_ID, STUDENT_ID,
                List.of(new WorkspaceFile("tests/grader.py", "assert True"))))
                .isInstanceOf(InvalidWorkspacePathException.class);

        verify(provider, times(0)).commitCode(any(), any(), any());
    }

    @Test
    void getFilesProjectsOnlyTheEditorRootSubtree() {
        properties.setEditorRoot("template");
        when(provider.getFiles(any(), any(), any(), anyBoolean())).thenReturn(List.of(
                new WorkspaceFile("template/Main.java", "a"),
                new WorkspaceFile("template/sub/Helper.java", "b"),
                new WorkspaceFile("tests/MainTest.java", "c"),
                new WorkspaceFile("README.md", "d"),
                new WorkspaceFile("other-root/Other.java", "e")));

        List<WorkspaceFile> files = service.getFiles(ATTEMPT_ID, STUDENT_ID, "main");

        assertThat(files).extracting(WorkspaceFile::path)
                .containsExactly("Main.java", "sub/Helper.java");
        verify(provider).getFiles(any(), any(), any(), eq(false));
    }

    @Test
    void getFilesDefaultsToMainEvenWhenTheAttemptHasASavedHead() {
        attempt.recordNewHead(COMMIT_SHA);
        when(provider.getFiles(any(), any(), any(), anyBoolean())).thenReturn(
                List.of(new WorkspaceFile("Main.java", "a")));

        List<WorkspaceFile> files = service.getFiles(ATTEMPT_ID, STUDENT_ID, null);

        assertThat(files).extracting(WorkspaceFile::path).containsExactly("Main.java");
        verify(provider).getFiles(any(), any(), eq("main"), eq(false));
    }

    @Test
    void getFilesReadsTheDefaultBranchWhileTheAttemptHasNoBranchYet() {
        when(provider.getFiles(any(), any(), any(), anyBoolean())).thenReturn(List.of(
                new WorkspaceFile("Main.java", "initial"),
                new WorkspaceFile("README.md", "outside the editor root")));

        List<WorkspaceFile> files = service.getFiles(ATTEMPT_ID, STUDENT_ID, null);

        assertThat(files).extracting(WorkspaceFile::path).containsExactly("Main.java", "README.md");
        verify(provider).getFiles(any(), any(), eq("main"), eq(false));
    }

    @Test
    void getFilesRejectsAnInvalidRefBeforeCallingTheProvider() {
        assertThatThrownBy(() -> service.getFiles(ATTEMPT_ID, STUDENT_ID, "main?per_page=1"))
                .isInstanceOf(InvalidWorkspacePathException.class);

        verify(provider, times(0)).getFiles(any(), any(), any(), anyBoolean());
    }

    @Test
    void getFilesRejectsARefThatTraversesThePath() {
        assertThatThrownBy(() -> service.getFiles(ATTEMPT_ID, STUDENT_ID, "../secrets"))
                .isInstanceOf(InvalidWorkspacePathException.class);

        verify(provider, times(0)).getFiles(any(), any(), any(), anyBoolean());
    }

    @Test
    void frozenSubmissionFilesAreReadAtTheDeliveredShaNotAtABranch() {
        attempt.recordSubmission(COMMIT_SHA);
        when(provider.getSubmissionFiles(any(), any(), any())).thenReturn(List.of(
                new WorkspaceFile("SecretNumberGame.java", "class SecretNumberGame {}")));

        List<WorkspaceFile> files = service.getFrozenSubmissionFiles(attempt);

        assertThat(files).extracting(WorkspaceFile::path).containsExactly("SecretNumberGame.java");
        verify(provider).getSubmissionFiles(any(), eq("https://git.test/org/student-repository"), eq(COMMIT_SHA));
    }

    @Test
    void frozenSubmissionFilesDropHiddenTestsAndFilesOutsideTheEditorRoot() {
        properties.setEditorRoot("template");
        attempt.recordSubmission(COMMIT_SHA);
        when(provider.getSubmissionFiles(any(), any(), any())).thenReturn(List.of(
                new WorkspaceFile("template/Main.java", "a"),
                new WorkspaceFile("template/tests/MainTest.java", "b"),
                new WorkspaceFile("other/Evil.java", "c"),
                new WorkspaceFile("template/Binary.bin", null)));

        List<WorkspaceFile> files = service.getFrozenSubmissionFiles(attempt);

        assertThat(files).extracting(WorkspaceFile::path).containsExactly("Main.java");
    }

    @Test
    void starterFilesAreTheCertifiedTemplateProjectedLikeTheStudentEditor() {
        properties.setEditorRoot("template");
        org.springframework.test.util.ReflectionTestUtils.setField(challenge, "sanitizedTemplateCommitSha",
                COMMIT_SHA);
        when(provider.getFiles(any(), any(), any(), anyBoolean())).thenReturn(List.of(
                new WorkspaceFile("template/Main.java", "starter"),
                new WorkspaceFile("template/tests/MainTest.java", "hidden"),
                new WorkspaceFile("other/Evil.java", "outside"),
                new WorkspaceFile("template/Binary.bin", null)));

        List<WorkspaceFile> files = service.getStarterFilesForAttempt(attempt);

        assertThat(files).extracting(WorkspaceFile::path).containsExactly("Main.java");
        verify(provider).getFiles(any(), eq("https://git.test/org/challenge-1-template"), eq(COMMIT_SHA),
                eq(true));
    }

    @Test
    void starterFilesFallBackToTheVersionCommitAndAreEmptyWithoutAUsableOne() {
        assertThat(service.getStarterFilesForAttempt(attempt)).isEmpty();
        org.springframework.test.util.ReflectionTestUtils.setField(challenge, "versionCommitSha", "main");
        assertThat(service.getStarterFilesForAttempt(attempt)).isEmpty();
        verify(provider, times(0)).getFiles(any(), any(), any(), anyBoolean());

        org.springframework.test.util.ReflectionTestUtils.setField(challenge, "versionCommitSha", COMMIT_SHA);
        when(provider.getFiles(any(), any(), any(), anyBoolean())).thenReturn(List.of(
                new WorkspaceFile("Main.java", "starter")));

        assertThat(service.getStarterFilesForAttempt(attempt)).extracting(WorkspaceFile::path)
                .containsExactly("Main.java");
    }

    @Test
    void starterFilesAreReadAtTheSanitizedCommitPinnedForTheAttemptEvenAfterTheTemplateChanged() {
        String pinned = "a".repeat(40);
        org.springframework.test.util.ReflectionTestUtils.setField(challenge, "sanitizedTemplateCommitSha",
                COMMIT_SHA);
        when(provider.getFiles(any(), any(), any(), anyBoolean())).thenReturn(List.of(
                new WorkspaceFile("Main.java", "starter")));

        assertThat(service.getStarterFilesForAttempt(attempt, pinned)).extracting(WorkspaceFile::path)
                .containsExactly("Main.java");
        verify(provider).getFiles(any(), eq("https://git.test/org/challenge-1-template"), eq(pinned), eq(true));
    }

    @Test
    void starterFilesNeverUseTheUnsanitizedCommitTheAttemptStartedFromNorAPinThatIsNotAFullSha() {
        org.springframework.test.util.ReflectionTestUtils.setField(challenge, "sanitizedTemplateCommitSha",
                COMMIT_SHA);
        org.springframework.test.util.ReflectionTestUtils.setField(attempt, "challengeShaAtStart", "b".repeat(40));
        when(provider.getFiles(any(), any(), any(), anyBoolean())).thenReturn(List.of());

        service.getStarterFilesForAttempt(attempt, "main");

        verify(provider).getFiles(any(), any(), eq(COMMIT_SHA), eq(true));
    }

    @Test
    void frozenSubmissionFilesRefuseAnAttemptThatWasNeverDelivered() {
        assertThatThrownBy(() -> service.getFrozenSubmissionFiles(attempt))
                .isInstanceOf(RepositoryConflictException.class);

        verify(provider, times(0)).getSubmissionFiles(any(), any(), any());
    }

    @Test
    void frozenSubmissionFilesRefuseAShaThatIsNotAFullCommitId() {
        attempt.recordSubmission("main");

        assertThatThrownBy(() -> service.getFrozenSubmissionFiles(attempt))
                .isInstanceOf(RepositoryConflictException.class);

        verify(provider, times(0)).getSubmissionFiles(any(), any(), any());
    }

    @Test
    void getFilesForAttemptProjectsOnlyTheEditorRootSubtreeWithNoOwnershipCheck() {
        when(provider.getFiles(any(), any(), any(), anyBoolean())).thenReturn(List.of(
                new WorkspaceFile("Main.java", "a"),
                new WorkspaceFile("tests/MainTest.java", "c")));

        List<WorkspaceFile> files = service.getFilesForAttempt(ATTEMPT_ID, COMMIT_SHA);

        assertThat(files).extracting(WorkspaceFile::path).containsExactly("Main.java");
        verify(provider).getFiles(any(), any(), eq(COMMIT_SHA), eq(false));
    }

    @Test
    void getFilesForAttemptDoesNotRequireTheCallerToOwnTheAttempt() {
        // No callerStudentId is passed at all: unlike getFiles, this method never
        // checks ownership, since it is only ever called from another
        // already-authenticated service of this module.
        when(provider.getFiles(any(), any(), any(), anyBoolean())).thenReturn(
                List.of(new WorkspaceFile("Main.java", "a")));

        List<WorkspaceFile> files = service.getFilesForAttempt(ATTEMPT_ID, COMMIT_SHA);

        assertThat(files).extracting(WorkspaceFile::path).containsExactly("Main.java");
    }

    @Test
    void listAttemptTreeKeepsTheModeAndProjectsOnlyTheEditorRootSubtree() {
        when(provider.listTree(any(), any(), eq(COMMIT_SHA))).thenReturn(List.of(
                new GitTreeEntry("Main.java", "100644", "blob", 1L, "a"),
                new GitTreeEntry("link.sql", GitTreeEntry.MODE_SYMLINK, "blob", 2L, "b"),
                new GitTreeEntry("tests/MainTest.java", "100644", "blob", 3L, "c")));

        List<GitTreeEntry> tree = service.listAttemptTree(ATTEMPT_ID, COMMIT_SHA);

        assertThat(tree).extracting(GitTreeEntry::path).containsExactly("Main.java", "link.sql");
        assertThat(tree.get(1).isSymlink()).isTrue();
    }

    @Test
    void listAttemptTreeThrowsWhenTheAttemptDoesNotExist() {
        assertThatThrownBy(() -> service.listAttemptTree("does-not-exist", COMMIT_SHA))
                .isInstanceOf(AttemptNotFoundException.class);
    }

    @Test
    void getFilesForAttemptThrowsWhenTheAttemptDoesNotExist() {
        assertThatThrownBy(() -> service.getFilesForAttempt("does-not-exist", COMMIT_SHA))
                .isInstanceOf(AttemptNotFoundException.class);
    }

    @Test
    void aCoTeacherOfTheCohortReadsTheTemplateFiles() {
        cohortChallenge();
        givenMembership("professor-2", TeachingMembershipPort.TeachingRole.PROFESSOR);
        when(provider.getFiles(any(), any(), eq("main"), anyBoolean())).thenReturn(List.of(
                new WorkspaceFile("README.md", "# Add two numbers")));

        service.getTemplateFiles("challenge-1", "professor-2", "main");

        verify(provider).getFiles(any(), any(), eq("main"), eq(true));
    }

    @Test
    void aCoTeacherOfTheCohortSynchronizesTheTemplate() {
        cohortChallenge();
        givenMembership("professor-2", TeachingMembershipPort.TeachingRole.PROFESSOR);
        when(provider.getFiles(any(), any(), eq("main"), eq(true))).thenReturn(List.of(
                new WorkspaceFile("README.md", "# Add two numbers"),
                new WorkspaceFile("pom.xml", "<project/>"),
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}")));
        when(provider.getRepositoryFiles(any(), any(), eq("tests")))
                .thenThrow(new ProviderNotFoundException("no branch test"));
        when(provider.commitCode(any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));

        service.syncTemplate("challenge-1", "professor-2", completeTemplateContent(), List.of(),
                "Save content", null, java.util.Map.of("refs/heads/main", "0".repeat(40), "refs/heads/tests", "0".repeat(40)));

        verify(provider).commitCode(any(), any(), any());
    }

    @Test
    void theAdministratorReadsAndSynchronizesACohortTemplate() {
        cohortChallenge();
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
                org.springframework.security.authentication.UsernamePasswordAuthenticationToken.authenticated(
                        "admin-1", null, List.of(
                                new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_ADMIN"))));
        try {
            when(provider.getFiles(any(), any(), eq("main"), eq(true))).thenReturn(List.of(
                    new WorkspaceFile("README.md", "# Add two numbers"),
                    new WorkspaceFile("pom.xml", "<project/>"),
                    new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}")));
            when(provider.getRepositoryFiles(any(), any(), eq("tests")))
                    .thenThrow(new ProviderNotFoundException("no branch test"));
            when(provider.commitCode(any(), any(), any()))
                    .thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));

            service.getTemplateFiles("challenge-1", "admin-1", "main");
            service.syncTemplate("challenge-1", "admin-1", completeTemplateContent(), List.of(),
                    "Save content", null,
                    java.util.Map.of("refs/heads/main", "0".repeat(40), "refs/heads/tests", "0".repeat(40)));

            verify(provider).commitCode(any(), any(), any());
            verifyNoInteractions(membershipPort);
        } finally {
            org.springframework.security.core.context.SecurityContextHolder.clearContext();
        }
    }

    @Test
    void aReadOnlyTeacherOfTheCohortReadsTheTemplateButCannotSyncIt() {
        cohortChallenge();
        givenMembership("reader-1", TeachingMembershipPort.TeachingRole.PROFESSOR_READ_ONLY);
        when(provider.getFiles(any(), any(), eq("main"), eq(true))).thenReturn(List.of(
                new WorkspaceFile("README.md", "# Add two numbers")));

        service.getTemplateFiles("challenge-1", "reader-1", "main");

        assertThatThrownBy(() -> service.syncTemplate("challenge-1", "reader-1", completeTemplateContent(),
                List.of(), "Save content", null,
                java.util.Map.of("refs/heads/main", "0".repeat(40), "refs/heads/tests", "0".repeat(40))))
                .isInstanceOf(PracticalChallengeEditForbiddenException.class);
        verify(provider, never()).commitCode(any(), any(), any());
    }

    @Test
    void aCallerOutsideTheCohortGetsNotFoundForTheTemplateReadAndTheSync() {
        cohortChallenge();

        assertThatThrownBy(() -> service.getTemplateFiles("challenge-1", "stranger", "main"))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
        assertThatThrownBy(() -> service.syncTemplate("challenge-1", "stranger", completeTemplateContent(),
                List.of(), "Save content", null,
                java.util.Map.of("refs/heads/main", "0".repeat(40), "refs/heads/tests", "0".repeat(40))))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
        verify(provider, never()).getFiles(any(), any(), any(), anyBoolean());
        verify(provider, never()).commitCode(any(), any(), any());
    }

    @Test
    void aTeacherOfTheAttemptCohortReadsTheHistoryOfTheStudentAttempt() {
        when(teachingAccess.isActiveTeacherOf("teacher-2", COHORT)).thenReturn(true);
        when(provider.getCommitHistory(any(), any(), any(), anyInt())).thenReturn(List.of());

        service.getVersions(ATTEMPT_ID, "teacher-2", 5);

        verify(provider).getCommitHistory(any(), any(), eq("main"), eq(5));
    }

    @Test
    void aGestorOfTheAttemptCohortDoesNotReadTheHistoryOfTheStudentAttempt() {
        givenMembership("gestor-1", TeachingMembershipPort.TeachingRole.GESTOR);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "teachingAccess",
                new TeachingCourseAccessPolicy(membershipPort));

        assertThatThrownBy(() -> service.getVersions(ATTEMPT_ID, "gestor-1", null))
                .isInstanceOf(AttemptOwnerMismatchException.class);
        verify(provider, never()).getCommitHistory(any(), any(), any(), anyInt());
    }

    private PracticalChallengeEntity cohortChallenge() {
        PracticalChallengeEntity cohort = PracticalChallengeEntity.builder()
                .id("challenge-1")
                .organizationId(ORGANIZATION)
                .courseId("course-1")
                .courseCohortId(COHORT)
                .userCreatorId("professor-1")
                .statement("# Add two numbers")
                .repositoryUrl("https://git.test/org/challenge-1-template")
                .build();
        cohort.recordRepositorySlug("add-two-numbers-teacher-login");
        when(challengeRepository.findById("challenge-1")).thenReturn(Optional.of(cohort));
        return cohort;
    }

    private void givenMembership(String userId, TeachingMembershipPort.TeachingRole role) {
        when(membershipPort.teachingMembershipOf(COHORT, userId)).thenReturn(Optional.of(
                new TeachingMembershipPort.TeachingMembership(COHORT, userId, role)));
    }

    @Test
    void getVersionsAcceptsTheAttemptOwnerAndResolvesTheDefaultLimit() {
        when(provider.getCommitHistory(any(), any(), any(), anyInt())).thenReturn(List.of());

        service.getVersions(ATTEMPT_ID, STUDENT_ID, null);

        verify(provider).getCommitHistory(any(), any(), eq("main"), eq(20));
        verify(attemptRepository).findByIdWithChallenge(ATTEMPT_ID);
    }

    @Test
    void getVersionsAcceptsTheChallengeCreator() {
        when(provider.getCommitHistory(any(), any(), any(), anyInt())).thenReturn(List.of());

        service.getVersions(ATTEMPT_ID, "professor-1", 5);

        verify(provider).getCommitHistory(any(), any(), eq("main"), eq(5));
    }

    @Test
    void getVersionsFallsBackToTheDefaultForANonPositiveLimit() {
        when(provider.getCommitHistory(any(), any(), any(), anyInt())).thenReturn(List.of());

        service.getVersions(ATTEMPT_ID, STUDENT_ID, 0);

        verify(provider).getCommitHistory(any(), any(), eq("main"), eq(20));
    }

    @Test
    void getVersionsCapsTheLimitAtTheMaximum() {
        when(provider.getCommitHistory(any(), any(), any(), anyInt())).thenReturn(List.of());

        service.getVersions(ATTEMPT_ID, STUDENT_ID, 500);

        verify(provider).getCommitHistory(any(), any(), eq("main"), eq(100));
    }

    @Test
    void getVersionsRejectsACallerThatIsNeitherTheOwnerNorTheCreator() {
        assertThatThrownBy(() -> service.getVersions(ATTEMPT_ID, "stranger", null))
                .isInstanceOf(AttemptOwnerMismatchException.class);

        verify(provider, times(0)).getCommitHistory(any(), any(), any(), anyInt());
    }

    @Test
    void getVersionsRejectsAnUnknownAttempt() {
        when(attemptRepository.findByIdWithChallenge("missing")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getVersions("missing", STUDENT_ID, null))
                .isInstanceOf(AttemptNotFoundException.class);
    }

    @Test
    void getVersionsIsReadOnlyAndNeverWritesOrLocksTheAttempt() {
        when(provider.getCommitHistory(any(), any(), any(), anyInt())).thenReturn(List.of());

        service.getVersions(ATTEMPT_ID, STUDENT_ID, null);

        verify(provider).getCommitHistory(any(), any(), any(), anyInt());
        verify(provider, never()).commitCode(any(), any(), any());
        verify(attemptRepository, never()).save(any());
        verify(attemptRepository, never()).findByIdForUpdate(ATTEMPT_ID);
    }

    @Test
    void resolveDeliveryHeadShaReadsTheNewestCommitOfMainFromTheProvider() {
        when(provider.getCommitHistory(any(), any(), any(), anyInt())).thenReturn(List.of(
                new ar.edu.utn.frc.tup.p4.workspace.domain.CommitSummary(COMMIT_SHA, "msg", "author", Instant.now())));

        assertThat(service.resolveDeliveryHeadSha(ATTEMPT_ID)).contains(COMMIT_SHA);

        verify(provider).getCommitHistory(any(), any(), eq("main"), eq(1));
        verify(attemptRepository, never()).save(any());
        verify(attemptRepository, never()).findByIdForUpdate(ATTEMPT_ID);
    }

    @Test
    void resolveDeliveryHeadShaIsEmptyWhenTheBranchHasNoCommits() {
        when(provider.getCommitHistory(any(), any(), any(), anyInt())).thenReturn(List.of());

        assertThat(service.resolveDeliveryHeadSha(ATTEMPT_ID)).isEmpty();
    }

    @Test
    void resolveDeliveryHeadShaIsEmptyWhenTheProviderReturnsABlankSha() {
        when(provider.getCommitHistory(any(), any(), any(), anyInt())).thenReturn(List.of(
                new ar.edu.utn.frc.tup.p4.workspace.domain.CommitSummary(" ", "msg", "author", Instant.now())));

        assertThat(service.resolveDeliveryHeadSha(ATTEMPT_ID)).isEmpty();
    }

    @Test
    void resolveDeliveryHeadShaRejectsAnUnknownAttempt() {
        when(attemptRepository.findByIdWithChallenge("missing")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.resolveDeliveryHeadSha("missing"))
                .isInstanceOf(AttemptNotFoundException.class);
        verify(provider, never()).getCommitHistory(any(), any(), any(), anyInt());
    }

    @Test
    void getTemplateFilesRejectsAnInvalidRefBeforeCallingTheProvider() {
        assertThatThrownBy(() -> service.getTemplateFiles("challenge-1", "professor-1", "main?per_page=1"))
                .isInstanceOf(InvalidWorkspacePathException.class);

        verify(provider, times(0)).getFiles(any(), any(), any(), anyBoolean());
    }

    @Test
    void getFilesRejectsAParentTraversingEditorRoot() {
        WorkspaceGitProperties properties = new WorkspaceGitProperties();
        properties.setEditorRoot("../secret");
        WorkspaceService unsafeService = new WorkspaceService(providerFactory, courseGitConfigPort,
                new WorkspaceAttemptGuard(properties), properties,
                new WorkspaceRetryPolicy(2, millis -> { }, () -> 0L), attemptRepository,
                challengeRepository, eventPublisher, transactionTemplate, teachingAccess,
                challengeAccess, new ToolchainRegistry(List.of(new JavaToolchainModule())),
                writeCoordinator, refReader, previewGuard, professorIdentityProvider);

        assertThatThrownBy(() -> unsafeService.getFiles(ATTEMPT_ID, STUDENT_ID, "main"))
                .isInstanceOf(InvalidWorkspacePathException.class);
    }

    @Test
    void getFilesRejectsAnAbsoluteEditorRoot() {
        WorkspaceGitProperties properties = new WorkspaceGitProperties();
        properties.setEditorRoot("/etc");
        WorkspaceService unsafeService = new WorkspaceService(providerFactory, courseGitConfigPort,
                new WorkspaceAttemptGuard(properties), properties,
                new WorkspaceRetryPolicy(2, millis -> { }, () -> 0L), attemptRepository,
                challengeRepository, eventPublisher, transactionTemplate, teachingAccess,
                challengeAccess, new ToolchainRegistry(List.of(new JavaToolchainModule())),
                writeCoordinator, refReader, previewGuard, professorIdentityProvider);

        assertThatThrownBy(() -> unsafeService.getFiles(ATTEMPT_ID, STUDENT_ID, "main"))
                .isInstanceOf(InvalidWorkspacePathException.class);
    }

    @Test
    void aCallerWhoIsNotTheOwnerIsRejected() {
        assertThatThrownBy(() -> service.sync(ATTEMPT_ID, "another-student",
                List.of(new WorkspaceFile("Main.java", "code"))))
                .isInstanceOf(AttemptOwnerMismatchException.class);
    }

    @Test
    void getTemplateFilesReturnsTheProviderFilesWithoutProjectionAndIncludesTests() {
        when(provider.getFiles(any(), any(), eq("main"), anyBoolean())).thenReturn(List.of(
                new WorkspaceFile("Main.java", "a"), new WorkspaceFile("tests/grading.yml", "b")));
        when(provider.getFiles(any(), any(), eq("main"), anyBoolean())).thenReturn(List.of(
                new WorkspaceFile("tests/MainTest.java", "b")));

        List<WorkspaceFile> files = service.getTemplateFiles("challenge-1", "professor-1", "main");

        assertThat(files).extracting(WorkspaceFile::path)
                .containsExactly("tests/MainTest.java");
        verify(provider).getFiles(any(), any(), eq("main"), eq(true));
        verify(provider).getRepositoryFiles(any(), any(), eq("tests"));
    }

    @Test
    void getTemplateFilesDefaultsAMissingRefToTheTemplateBranch() {
        when(provider.getFiles(any(), any(), any(), anyBoolean())).thenReturn(List.of());

        service.getTemplateFiles("challenge-1", "professor-1", null);

        verify(provider).getFiles(any(), any(), eq("main"), eq(true));
    }

    @Test
    void getTemplateFilesRejectsAForeignProfessor() {
        assertThatThrownBy(() -> service.getTemplateFiles("challenge-1", "professor-2", "main"))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
    }

    @Test
    void getTemplateFilesRejectsAnUnknownChallenge() {
        assertThatThrownBy(() -> service.getTemplateFiles("missing", "professor-1", "main"))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
    }

    @Test
    void getTemplateTestFilesReadsTheTestsBranchAndKeepsOnlyTheTestsTree() {
        when(provider.getRepositoryFiles(any(), any(), eq("tests"))).thenReturn(List.of(
                new WorkspaceFile("tests/grading.yml", "suite: sumas"),
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java", "class HiddenTest {}"),
                new WorkspaceFile("README.md", "public content")));

        List<WorkspaceFile> files = service.getTemplateTestFiles("challenge-1");

        assertThat(files).extracting(WorkspaceFile::path).containsExactly(
                "tests/grading.yml", "tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java");
        verify(provider).getRepositoryFiles(any(), any(), eq("tests"));
    }

    @Test
    void getTemplateTestFilesFallsBackToTheSingularTestBranchWhenTheTestsBranchIsMissing() {
        when(provider.getRepositoryFiles(any(), any(), eq("tests")))
                .thenThrow(new ProviderNotFoundException("no branch test"));
        when(provider.getRepositoryFiles(any(), any(), eq("test"))).thenReturn(List.of(
                new WorkspaceFile("tests/grading.yml", "suite: sumas"),
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java", "class HiddenTest {}")));

        List<WorkspaceFile> files = service.getTemplateTestFiles("challenge-1");

        assertThat(files).extracting(WorkspaceFile::path)
                .containsExactly("tests/grading.yml", "tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java");
    }

    @Test
    void getTemplateFilesJoinsRootPublicContentWithTheTestsOfTheTestsBranch() {
        when(provider.getFiles(any(), any(), eq("main"), eq(true))).thenReturn(List.of(
                new WorkspaceFile("README.md", "# Add two numbers"),
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}")));
        when(provider.getRepositoryFiles(any(), any(), eq("tests"))).thenReturn(List.of(
                new WorkspaceFile("tests/grading.yml", "suite: sumas"),
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java", "class HiddenTest {}")));

        List<WorkspaceFile> files = service.getTemplateFiles("challenge-1", "professor-1", null);

        assertThat(files).extracting(WorkspaceFile::path).containsExactlyInAnyOrder(
                "README.md", "src/main/java/ar/edu/utn/Main.java", "tests/grading.yml",
                "tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java");
    }

    @Test
    void getTemplateTestFilesRejectsAnUnknownChallenge() {
        assertThatThrownBy(() -> service.getTemplateTestFiles("missing"))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
    }

    @Test
    void refactoringSaveWithUnchangedSourceDoesNotClearTheIdentity() {
        ReflectionTestUtils.setField(challenge, "challengeType", ChallengeTypeEntity.builder()
                .id("java-refactoring-v1")
                .profile(ProfileEntity.builder().language(LanguageEntity.builder().name("JAVA").build()).build())
                .build());
        List<WorkspaceFile> files = refactoringTemplateContent();
        when(provider.getFiles(any(), any(), eq("main"), eq(true))).thenReturn(files);
        when(provider.getRepositoryFiles(any(), any(), eq("tests"))).thenReturn(List.of(
                new WorkspaceFile("tests/grading.yml", "suite: refactoring"),
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/RefactoringTest.java",
                        "class RefactoringTest {}"),
                new WorkspaceFile("tests/refactoring.yml", REFACTORING_POLICY)));
        when(provider.commitCode(any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));
        when(provider.getRepositoryFiles(any(), any(), eq(COMMIT_SHA)))
                .thenReturn(publicRefactoringTemplateContent(files));

        service.syncTemplate("challenge-1", "professor-1", files, List.of(), "Save content", null, ABSENT_REFS);

        ArgumentCaptor<ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteCompletion> completion =
                ArgumentCaptor.forClass(
                        ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteCompletion.class);
        verify(writeCoordinator).complete(any(), completion.capture());
        assertThat(completion.getValue().refactoringSourceChanged()).isFalse();
    }

    @Test
    void refactoringPartialSaveWithUnchangedSourceDoesNotClearTheIdentity() {
        ReflectionTestUtils.setField(challenge, "challengeType", ChallengeTypeEntity.builder()
                .id("java-refactoring-v1")
                .profile(ProfileEntity.builder().language(LanguageEntity.builder().name("JAVA").build()).build())
                .build());
        List<WorkspaceFile> current = refactoringTemplateContent();
        List<WorkspaceFile> partial = List.of(current.stream()
                .filter(file -> "src/main/java/ar/edu/utn/Main.java".equals(file.path())).findFirst().orElseThrow());
        when(provider.getFiles(any(), any(), eq("main"), eq(true))).thenReturn(current);
        when(provider.getRepositoryFiles(any(), any(), eq("tests"))).thenReturn(List.of(
                new WorkspaceFile("tests/grading.yml", "suite: refactoring"),
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/RefactoringTest.java",
                        "class RefactoringTest {}"),
                new WorkspaceFile("tests/refactoring.yml", REFACTORING_POLICY)));
        when(provider.commitCode(any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));
        when(provider.getRepositoryFiles(any(), any(), eq(COMMIT_SHA)))
                .thenReturn(publicRefactoringTemplateContent(current));

        service.syncTemplate("challenge-1", "professor-1", partial, List.of(), "Save content", null, ABSENT_REFS);

        ArgumentCaptor<ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteCompletion> completion =
                ArgumentCaptor.forClass(
                        ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteCompletion.class);
        verify(writeCoordinator).complete(any(), completion.capture());
        assertThat(completion.getValue().refactoringSourceChanged()).isFalse();
    }

    @Test
    void refactoringSaveWithChangedSourceClearsTheIdentity() {
        ReflectionTestUtils.setField(challenge, "challengeType", ChallengeTypeEntity.builder()
                .id("java-refactoring-v1")
                .profile(ProfileEntity.builder().language(LanguageEntity.builder().name("JAVA").build()).build())
                .build());
        List<WorkspaceFile> current = refactoringTemplateContent();
        List<WorkspaceFile> changed = refactoringTemplateContent().stream()
                .map(file -> "src/main/java/ar/edu/utn/Main.java".equals(file.path())
                        ? new WorkspaceFile(file.path(), "class Main { int changed; }") : file)
                .toList();
        when(provider.getFiles(any(), any(), eq("main"), eq(true))).thenReturn(current);
        when(provider.getRepositoryFiles(any(), any(), eq("tests"))).thenReturn(List.of(
                new WorkspaceFile("tests/grading.yml", "suite: refactoring"),
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/RefactoringTest.java",
                        "class RefactoringTest {}"),
                new WorkspaceFile("tests/refactoring.yml", REFACTORING_POLICY)));
        when(provider.commitCode(any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));
        when(provider.getRepositoryFiles(any(), any(), eq(COMMIT_SHA)))
                .thenReturn(publicRefactoringTemplateContent(changed));

        service.syncTemplate("challenge-1", "professor-1", changed, List.of(), "Save content", null, ABSENT_REFS);

        ArgumentCaptor<ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteCompletion> completion =
                ArgumentCaptor.forClass(
                        ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteCompletion.class);
        verify(writeCoordinator).complete(any(), completion.capture());
        assertThat(completion.getValue().refactoringSourceChanged()).isTrue();
    }

    @Test
    void refactoringSourceIdentityIgnoresUnchangedContent() {
        ReflectionTestUtils.setField(challenge, "challengeType", ChallengeTypeEntity.builder()
                .id("java-refactoring-v1")
                .profile(ProfileEntity.builder().language(LanguageEntity.builder().name("JAVA").build()).build())
                .build());
        List<WorkspaceFile> source = List.of(
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}"));
        List<WorkspaceFile> sameSourceWithNewStatement = List.of(
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}"),
                new WorkspaceFile("consigna.md", "# Changed statement"));
        List<WorkspaceFile> changedSource = List.of(
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main { int x; }"));

        assertThat((Boolean) ReflectionTestUtils.invokeMethod(service, "refactoringSourceChanged",
                challenge, source, sameSourceWithNewStatement)).isFalse();
        assertThat((Boolean) ReflectionTestUtils.invokeMethod(service, "refactoringSourceChanged",
                challenge, source, changedSource)).isTrue();
    }

    @Test
    void syncTemplateRejectsContentThatWouldStayIncomplete() {
        assertThatThrownBy(() -> service.syncTemplate("challenge-1", "professor-1",
                List.of(new WorkspaceFile("Main.java", "code")), List.of(), "Save content", null, java.util.Map.of("refs/heads/main", "0".repeat(40), "refs/heads/tests", "0".repeat(40))))
                .isInstanceOf(IncompleteChallengeContentException.class)
                .hasMessageContaining("README.md");

        verify(provider, times(0)).commitCode(any(), any(), any());
        verify(eventPublisher, never()).publishPracticalContentPersisted(any());
    }

    @Test
    void syncTemplateValidatesAStackChallengeUnderItsComponentRoot() {
        org.springframework.test.util.ReflectionTestUtils.setField(challenge, "stackId", "spring-boot");
        when(provider.commitCode(any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));

        service.syncTemplate("challenge-1", "professor-1", List.of(
                new WorkspaceFile("components/api/README.md", "text written in the editor"),
                new WorkspaceFile("components/api/pom.xml", "<project/>"),
                new WorkspaceFile("components/api/src/main/java/ar/edu/utn/Main.java", "class Main {}"),
                new WorkspaceFile("components/api/src/test/java/ar/edu/utn/visible/MainTest.java", "class MainTest {}"),
                new WorkspaceFile("tests/grading.yml", "suite: sumas"),
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java", "class HiddenTest {}")), List.of(), "Save content", null, java.util.Map.of("refs/heads/main", "0".repeat(40), "refs/heads/tests", "0".repeat(40)));

        assertThat(commitOn(sentCommits(), "main").files()).extracting(WorkspaceFile::path)
                .contains("components/api/pom.xml")
                .doesNotContain("tests/grading.yml");
    }

    @Test
    void syncTemplateKeepsTheVisibleTestOfASecondComponentAddedFromTheEditor() {
        org.springframework.test.util.ReflectionTestUtils.setField(challenge, "stackId", "spring-boot");
        when(provider.commitCode(any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));

        service.syncTemplate("challenge-1", "professor-1", List.of(
                new WorkspaceFile("components/api/README.md", "text written in the editor"),
                new WorkspaceFile("components/api/pom.xml", "<project/>"),
                new WorkspaceFile("components/api/src/main/java/ar/edu/utn/Main.java", "class Main {}"),
                new WorkspaceFile("components/api/src/test/java/ar/edu/utn/visible/MainTest.java", "class MainTest {}"),
                new WorkspaceFile("components/billing/pom.xml", "<project/>"),
                new WorkspaceFile("components/billing/src/main/java/ar/edu/utn/Billing.java", "class Billing {}"),
                new WorkspaceFile("components/billing/src/test/java/ar/edu/utn/visible/BillingTest.java",
                        "class BillingTest {}"),
                new WorkspaceFile("tests/grading.yml", "suite: sumas"),
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java", "class HiddenTest {}")),
                List.of(), "Save content", null, java.util.Map.of("refs/heads/main", "0".repeat(40),
                        "refs/heads/tests", "0".repeat(40)));

        assertThat(commitOn(sentCommits(), "main").files()).extracting(WorkspaceFile::path)
                .contains("components/billing/src/test/java/ar/edu/utn/visible/BillingTest.java");
    }

    @Test
    void syncTemplateStillRefusesAHiddenClassInsideTheVisibleFolderOfASecondComponent() {
        org.springframework.test.util.ReflectionTestUtils.setField(challenge, "stackId", "spring-boot");

        assertThatThrownBy(() -> service.syncTemplate("challenge-1", "professor-1", List.of(
                new WorkspaceFile("components/api/README.md", "text written in the editor"),
                new WorkspaceFile("components/api/pom.xml", "<project/>"),
                new WorkspaceFile("components/api/src/main/java/ar/edu/utn/Main.java", "class Main {}"),
                new WorkspaceFile("components/billing/src/test/java/ar/edu/utn/hidden/LeakedTest.java",
                        "class LeakedTest {}")),
                List.of(), "Save content", null, java.util.Map.of("refs/heads/main", "0".repeat(40),
                        "refs/heads/tests", "0".repeat(40))))
                .isInstanceOf(MisplacedTestSourceException.class)
                .hasMessageContaining("components/billing/src/test/java/ar/edu/utn/hidden/LeakedTest.java");
    }

    private static final String PROBE_TEST = "probe1/src/test/java/ar/edu/utn/visible/StudentServiceVisibleTest.java";

    private static List<WorkspaceFile> stackFilesWith(WorkspaceFile... extra) {
        List<WorkspaceFile> files = new java.util.ArrayList<>(List.of(
                new WorkspaceFile("components/api/README.md", "text written in the editor"),
                new WorkspaceFile("components/api/pom.xml", "<project/>"),
                new WorkspaceFile("components/api/src/main/java/ar/edu/utn/Main.java", "class Main {}"),
                new WorkspaceFile("tests/grading.yml", "suite: sumas"),
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java", "class HiddenTest {}")));
        files.addAll(List.of(extra));
        return files;
    }

    private static String compositionWith(String root, String technology) {
        return ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner.write(
                new CompositionDocument(CompositionDocument.VERSION, 1, List.of(new CompositionDocument.Component(
                        "probe1", technology, technology + "-rt",
                        ar.edu.utn.frc.tup.p4.enums.ExecutionFunction.BACKEND,
                        ar.edu.utn.frc.tup.p4.composition.domain.ExecutionMode.HTTP_SERVICE, root,
                        List.of(), List.of(), List.of(), null, null))));
    }

    @Test
    void syncTemplateAdmitsTheVisibleTestOfAComponentTheStoredCompositionDeclares() {
        org.springframework.test.util.ReflectionTestUtils.setField(challenge, "stackId", "spring-boot");
        when(provider.getFiles(any(), any(), any(), eq(true))).thenReturn(List.of(
                new WorkspaceFile(CompositionDocument.PATH, compositionWith("probe1", "java"))));
        when(provider.commitCode(any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));

        service.syncTemplate("challenge-1", "professor-1",
                stackFilesWith(new WorkspaceFile(PROBE_TEST, "class StudentServiceVisibleTest {}")),
                List.of(), "Save content", null, java.util.Map.of("refs/heads/main", "0".repeat(40),
                        "refs/heads/tests", "0".repeat(40)));

        assertThat(commitOn(sentCommits(), "main").files()).extracting(WorkspaceFile::path).contains(PROBE_TEST);
    }

    @Test
    void syncTemplateRefusesThatTestWhenNoCompositionDeclaresItsComponentAndListsTheComponentFolders() {
        org.springframework.test.util.ReflectionTestUtils.setField(challenge, "stackId", "spring-boot");
        when(provider.getFiles(any(), any(), any(), eq(true))).thenReturn(List.of(
                new WorkspaceFile(CompositionDocument.PATH, compositionWith("other", "java"))));

        assertThatThrownBy(() -> service.syncTemplate("challenge-1", "professor-1",
                stackFilesWith(new WorkspaceFile(PROBE_TEST, "class StudentServiceVisibleTest {}")),
                List.of(), "Save content", null, java.util.Map.of("refs/heads/main", "0".repeat(40),
                        "refs/heads/tests", "0".repeat(40))))
                .isInstanceOf(MisplacedTestSourceException.class)
                .hasMessageContaining(PROBE_TEST)
                .hasMessageContaining("other/src/test/java/ar/edu/utn/visible");
        verify(provider, never()).commitCode(any(), any(), any());
    }

    @Test
    void syncTemplateJudgesTheRequestCompositionOverTheStoredOne() {
        org.springframework.test.util.ReflectionTestUtils.setField(challenge, "stackId", "spring-boot");
        when(provider.getFiles(any(), any(), any(), eq(true))).thenReturn(List.of(
                new WorkspaceFile(CompositionDocument.PATH, compositionWith("probe1", "java"))));

        assertThatThrownBy(() -> service.syncTemplate("challenge-1", "professor-1",
                stackFilesWith(new WorkspaceFile(PROBE_TEST, "class StudentServiceVisibleTest {}"),
                        new WorkspaceFile(CompositionDocument.PATH, compositionWith("other", "java"))),
                List.of(), "Save content", null, java.util.Map.of("refs/heads/main", "0".repeat(40),
                        "refs/heads/tests", "0".repeat(40))))
                .isInstanceOf(MisplacedTestSourceException.class)
                .hasMessageContaining(PROBE_TEST);
    }

    @Test
    void syncTemplateKeepsAStackChallengeProvisionedAtTheRootOnTheRootRules() {
        org.springframework.test.util.ReflectionTestUtils.setField(challenge, "stackId", "spring-boot");

        assertThatThrownBy(() -> service.syncTemplate("challenge-1", "professor-1",
                List.of(new WorkspaceFile("Main.java", "code")), List.of(), "Save content", null, java.util.Map.of("refs/heads/main", "0".repeat(40), "refs/heads/tests", "0".repeat(40))))
                .isInstanceOf(IncompleteChallengeContentException.class)
                .hasMessageNotContaining("components/api");
    }

    /** Saves a Java template with an npm frontend whose root ignore file is the one given, null for none. */
    private List<WorkspaceFile> savedMainFilesWithGitignore(String gitignore, boolean withPackage) {
        when(provider.commitCode(any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));
        List<WorkspaceFile> files = new java.util.ArrayList<>(List.of(
                new WorkspaceFile("README.md", "# Challenge"),
                new WorkspaceFile("pom.xml", "<project/>"),
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}"),
                new WorkspaceFile("tests/grading.yml", "suite: sumas"),
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java", "class HiddenTest {}")));
        if (withPackage) {
            files.add(new WorkspaceFile("frontend/package.json", "{}"));
        }
        if (gitignore != null) {
            files.add(new WorkspaceFile(".gitignore", gitignore));
        }

        saveTemplate(files);

        return commitOn(sentCommits(), "main").files();
    }

    @Test
    void syncTemplateCompletesTheRootGitignoreWhenAPackageDependenciesAreNotIgnored() {
        List<WorkspaceFile> saved = savedMainFilesWithGitignore("target/\n", true);

        assertThat(saved).filteredOn(file -> ".gitignore".equals(file.path())).extracting(WorkspaceFile::content)
                .containsExactly("target/\nnode_modules/\n");
    }

    @Test
    void syncTemplateCreatesTheRootGitignoreWhenAPackageHasNone() {
        List<WorkspaceFile> saved = savedMainFilesWithGitignore(null, true);

        assertThat(saved).filteredOn(file -> ".gitignore".equals(file.path())).extracting(WorkspaceFile::content)
                .containsExactly("node_modules/\n");
    }

    @Test
    void syncTemplateKeepsAGitignoreThatAlreadyIgnoresTheDependencies() {
        for (String rules : List.of("node_modules/\n", "**/node_modules\n", "frontend/node_modules/\n")) {
            org.mockito.Mockito.clearInvocations(provider);
            assertThat(savedMainFilesWithGitignore("target/\n" + rules, true))
                    .filteredOn(file -> ".gitignore".equals(file.path())).extracting(WorkspaceFile::content)
                    .containsExactly("target/\n" + rules);
        }
    }

    @Test
    void syncTemplateAppendsTheRuleAfterANegationOfTheDependencies() {
        List<WorkspaceFile> saved = savedMainFilesWithGitignore("target/\n!node_modules\n", true);

        assertThat(saved).filteredOn(file -> ".gitignore".equals(file.path())).extracting(WorkspaceFile::content)
                .containsExactly("target/\n!node_modules\nnode_modules/\n");
    }

    @Test
    void syncTemplateLeavesTheGitignoreAloneWhenThereIsNoPackage() {
        assertThat(savedMainFilesWithGitignore("target/\n", false))
                .filteredOn(file -> ".gitignore".equals(file.path())).extracting(WorkspaceFile::content)
                .containsExactly("target/\n");
        org.mockito.Mockito.clearInvocations(provider);
        assertThat(savedMainFilesWithGitignore(null, false)).extracting(WorkspaceFile::path)
                .doesNotContain(".gitignore");
    }

    @Test
    void syncTemplateKeepsRootPublicFilesOnMain() {
        when(provider.commitCode(any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));

        service.syncTemplate("challenge-1", "professor-1", List.of(
                new WorkspaceFile("README.md", "text written in the editor"),
                new WorkspaceFile("pom.xml", "<project/>"),
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}"),
                new WorkspaceFile("tests/grading.yml", "suite: sumas"),
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java", "class HiddenTest {}")), List.of(), "Save content", null, java.util.Map.of("refs/heads/main", "0".repeat(40), "refs/heads/tests", "0".repeat(40)));

        CommitCommand main = commitOn(sentCommits(), "main");
        assertThat(main.files())
                .filteredOn(file -> "README.md".equals(file.path()))
                .extracting(WorkspaceFile::content)
                .containsExactly("text written in the editor");
    }

    private static final String REFACTORING_POLICY = """
            schema_version: 1
            type: REFACTORING
            behavior:
              require_all_regression_tests_pass: true
            maintainability:
              require_improvement: true
              complexity:
                min_improvement_pct: 10
              style:
                max_regression_pct: 0
            """;

    private static List<WorkspaceFile> refactoringTemplateContent() {
        return List.of(
                new WorkspaceFile("README.md", "# Refactor this"),
                new WorkspaceFile("pom.xml", "<project/>"),
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}"),
                new WorkspaceFile("tests/grading.yml", "suite: refactoring"),
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/RefactoringTest.java",
                        "class RefactoringTest {}"),
                new WorkspaceFile("tests/refactoring.yml", REFACTORING_POLICY));
    }

    private static List<WorkspaceFile> publicRefactoringTemplateContent(List<WorkspaceFile> files) {
        return files.stream().filter(file -> !file.path().startsWith("tests/")).toList();
    }

    private static final WorkspaceFile VISIBLE_TEST = new WorkspaceFile(
            "src/test/java/ar/edu/utn/visible/FixTest.java", "class FixTest {}");

    /** Complete template of a bug-fixing challenge, which also needs one public test. */
    private static List<WorkspaceFile> bugFixTemplateContent() {
        List<WorkspaceFile> files = new java.util.ArrayList<>(completeTemplateContent());
        files.add(VISIBLE_TEST);
        return files;
    }

    private static List<WorkspaceFile> completeTemplateContent() {
        return List.of(
                new WorkspaceFile("README.md", "# Add two numbers"),
                new WorkspaceFile("pom.xml", "<project/>"),
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}"),
                new WorkspaceFile("tests/grading.yml", "suite: sumas"),
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java", "class HiddenTest {}"));
    }

    @Test
    void refusesAnUnvalidatedSnapshotBeforeWritingAnyBranchOrPublishingContent() {
        doThrow(new ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineException(
                org.springframework.http.HttpStatus.CONFLICT,
                ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode.PRACTICAL_BUG_FIX_PREVIEW_INVALID,
                "No private test detects the bug"))
                .when(previewGuard).requireReady(eq(challenge), any(), any());

        assertThatThrownBy(() -> service.syncTemplate("challenge-1", "professor-1", completeTemplateContent(),
                List.of(), "Save content", null, ABSENT_REFS))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineException.class);

        verify(previewGuard).requireReady(eq(challenge), argThat(files ->
                files.containsAll(completeTemplateContent()) && files.size() == completeTemplateContent().size()), any());
        verify(provider, never()).commitCode(any(), any(), any());
        verify(provider, never()).commitBranch(any(), any(), any());
        verify(provider, never()).prepareCommit(any(), any(), any(), any());
        verify(eventPublisher, never()).publishPracticalContentPersisted(any());
        verify(challengeRepository, never()).save(any());
    }

    @Test
    void contentExistsCannotAuthorizePublicationWithoutAValidPreview() {
        when(provider.getFiles(any(), any(), eq("main"), eq(true))).thenReturn(completeTemplateContent());
        when(provider.getRepositoryFiles(any(), any(), eq("tests")))
                .thenReturn(completeTemplateContent().subList(3, 5));
        when(previewGuard.problem(eq(challenge), any())).thenReturn(Optional.of(
                ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode.PRACTICAL_BUG_FIX_PREVIEW_REQUIRED));

        assertThat(service.contentExists(challenge.getId())).isFalse();
        assertThat(service.contentStatus(challenge.getId(), "professor-1", false).missing())
                .contains("bug-fix-preview-required");
    }

    @Test
    void aNewBugFixSaveStartsValidationBeforeAcquiringTheWriteGuard() {
        org.springframework.test.util.ReflectionTestUtils.setField(challenge, "challengeType",
                ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity.builder().id("java-bug-fixing-v1").build());
        when(provider.getFiles(any(), any(), eq("main"), eq(true))).thenReturn(bugFixTemplateContent());
        doThrow(new ar.edu.utn.frc.tup.p4.bugfix.application.BugFixSavePendingException("save-1", "execution-1"))
                .when(previewGuard).validateForSave(eq(challenge), eq("professor-1"),
                        argThat(request -> request != null && "save-1".equals(request.operationId())));

        assertThatThrownBy(() -> service.syncTemplate("challenge-1", "professor-1", bugFixTemplateContent(),
                List.of(), "Fix the public code", "save-1", ABSENT_REFS))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.bugfix.application.BugFixSavePendingException.class);
        verify(writeCoordinator, never()).acquire(any(), any(), any());
        verify(provider, never()).commitCode(any(), any(), any());
        verify(provider, never()).commitBranch(any(), any(), any());
        verify(eventPublisher, never()).publishPracticalContentPersisted(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"canonical", "bare-grading", "tests-on-main"})
    void realSaveValidationResumesAndCommitsTheSameSnapshot(String layout) {
        LanguageEntity language = LanguageEntity.builder().id("java").name("JAVA").build();
        ProfileEntity profile = ProfileEntity.builder().id("java-io-v1").language(language).build();
        ReflectionTestUtils.setField(challenge, "challengeType",
                ChallengeTypeEntity.builder().id("java-bug-fixing-v1").profile(profile).build());
        BugFixPreviewRepository previews = mock(BugFixPreviewRepository.class);
        ObjectProvider<BugFixPreviewRunner> runners = mock(ObjectProvider.class);
        BugFixPreviewService executions = new BugFixPreviewService(previews, challengeRepository, runners,
                mock(ApplicationEventPublisher.class), new ObjectMapper(), mock(PlatformTransactionManager.class),
                mock(DraftGradingValidator.class), new ChallengeAccessPolicy(new RequestTeachingMemberships(mock(TeachingMembershipPort.class))));
        ReflectionTestUtils.setField(service, "bugFixPreviewSaveGuard",
                new BugFixPreviewSaveGuard(previews, executions, writeCoordinator));
        when(challengeRepository.findByIdWithType(challenge.getId())).thenReturn(Optional.of(challenge));
        java.util.concurrent.atomic.AtomicReference<BugFixPreviewEntity> retained =
                new java.util.concurrent.atomic.AtomicReference<>();
        when(previews.save(any())).thenAnswer(invocation -> {
            retained.set(invocation.getArgument(0));
            return retained.get();
        });
        when(previews.findByChallengeIdAndSaveOperationId(challenge.getId(), "save-real"))
                .thenAnswer(invocation -> Optional.ofNullable(retained.get()));
        List<WorkspaceFile> main = new java.util.ArrayList<>(completeTemplateContent().subList(0, 3));
        main.add(VISIBLE_TEST);
        List<WorkspaceFile> hidden = new java.util.ArrayList<>(completeTemplateContent().subList(3, 5));
        if ("bare-grading".equals(layout)) {
            hidden.set(0, new WorkspaceFile("grading.yml", hidden.get(0).content()));
        } else if ("tests-on-main".equals(layout)) {
            main.addAll(hidden);
            hidden.clear();
        }
        when(provider.getFiles(any(), any(), eq("main"), eq(true))).thenReturn(main);
        when(provider.getRepositoryFiles(any(), any(), eq("tests"))).thenReturn(hidden);
        when(provider.commitCode(any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));
        when(provider.commitBranch(any(), any(), any()))
                .thenReturn(new CommitResult(TESTS_COMMIT_SHA, "tests", Instant.now()));
        List<WorkspaceFile> edit = List.of(new WorkspaceFile("README.md", "# Updated challenge"));

        assertThatThrownBy(() -> service.syncTemplate(challenge.getId(), "professor-1", edit,
                List.of(), "Fix the public code", "save-real", ABSENT_REFS)).isInstanceOf(BugFixSavePendingException.class);
        verify(provider, never()).commitCode(any(), any(), any());
        verify(provider, never()).commitBranch(any(), any(), any());
        retained.get().complete(new BaselineOutcome(BaselineStatus.READY,
                List.of("ar.edu.utn.hidden.HiddenTest#detectsBug"), List.of(), null), Instant.now());

        assertThat(service.syncTemplate(challenge.getId(), "professor-1", edit,
                List.of(), "Fix the public code", "save-real", ABSENT_REFS).commitSha()).isEqualTo(COMMIT_SHA);
        verify(previews).save(any());
        verify(provider).commitCode(any(), any(), any());
    }

    @Test
    void syncTemplateUsesTheProfessorIdentityAndTheSubmittedMessage() {
        when(provider.commitBranch(any(), any(), any()))
                .thenReturn(new CommitResult(TESTS_COMMIT_SHA, "tests", Instant.now()));
        when(provider.commitCode(any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));

        service.syncTemplate("challenge-1", "professor-1", completeTemplateContent(), List.of(), "Save content", null, java.util.Map.of("refs/heads/main", "0".repeat(40), "refs/heads/tests", "0".repeat(40)));

        ArgumentCaptor<CommitCommand> command = ArgumentCaptor.forClass(CommitCommand.class);
        verify(provider).commitCode(any(), any(), command.capture());
        assertThat(command.getValue().authorName()).isEqualTo("professor-login");
        assertThat(command.getValue().authorEmail()).isEqualTo("professor@example.edu");
        assertThat(command.getValue().branch()).isEqualTo("main");
        assertThat(command.getValue().message()).isEqualTo("Save content");
    }

    @Test
    void aFileSaveWithoutItsCommitMessageIsRejectedBeforeAnyWrite() {
        assertThatThrownBy(() -> service.syncTemplate("challenge-1", "professor-1", completeTemplateContent(),
                List.of(), null, null, ABSENT_REFS))
                .isInstanceOf(InvalidCommitMessageException.class);

        verify(provider, never()).commitCode(any(), any(), any());
        verify(provider, never()).commitBranch(any(), any(), any());
        verifyNoInteractions(writeCoordinator);
    }

    @Test
    void aFileSaveWithoutTheCurrentGitIdentityIsRejectedBeforeAnyWrite() {
        org.mockito.Mockito.doThrow(new ProfessorGitNotConfiguredException())
                .when(professorIdentityProvider).professorIdentityFor(any(), any());

        assertThatThrownBy(() -> service.syncTemplate("challenge-1", "professor-1", completeTemplateContent(),
                List.of(), "Save content", null, ABSENT_REFS))
                .isInstanceOf(ProfessorGitNotConfiguredException.class);

        verify(provider, never()).commitCode(any(), any(), any());
        verify(provider, never()).commitBranch(any(), any(), any());
        verifyNoInteractions(writeCoordinator);
    }

    @Test
    void theProfessorMessageAndIdentityReachTheTestsBranchToo() {
        when(provider.commitBranch(any(), any(), any()))
                .thenReturn(new CommitResult(TESTS_COMMIT_SHA, "tests", Instant.now()));
        when(provider.commitCode(any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));

        service.syncTemplate("challenge-1", "professor-1", completeTemplateContent(), List.of(),
                "Save content", null, ABSENT_REFS);

        ArgumentCaptor<CommitCommand> hidden = ArgumentCaptor.forClass(CommitCommand.class);
        verify(provider).commitBranch(any(), any(), hidden.capture());
        assertThat(hidden.getValue().authorName()).isEqualTo("professor-login");
        assertThat(hidden.getValue().authorEmail()).isEqualTo("professor@example.edu");
        assertThat(hidden.getValue().message()).isEqualTo("Save content");
    }

    @Test
    void studentTemplateFilesDoNotReadCanonicalOrLegacyPrivateBranches() {
        when(provider.getFiles(any(), any(), eq("main"), eq(true)))
                .thenReturn(List.of(new WorkspaceFile("README.md", "# public")));

        List<WorkspaceFile> files = service.getStudentTemplateFiles("challenge-1", "professor-1", null);

        assertThat(files).extracting(WorkspaceFile::path).containsExactly("README.md");
        verify(provider).getFiles(any(), any(), eq("main"), eq(true));
        verify(provider, never()).getRepositoryFiles(any(), any(), any());
    }

    @Test
    void studentTemplateFilesFilterProtectedPathsAlreadyPresentOnLegacyMain() {
        when(provider.getFiles(any(), any(), eq("main"), eq(true))).thenReturn(List.of(
                new WorkspaceFile("README.md", "# public"),
                new WorkspaceFile("src/test/java/ar/edu/utn/hidden/HiddenTest.java", "class HiddenTest {}"),
                new WorkspaceFile("grading.yml", "private: true")));

        List<WorkspaceFile> files = service.getStudentTemplateFiles("challenge-1", STUDENT_ID, null);

        assertThat(files).containsExactly(new WorkspaceFile("README.md", "# public"));
    }

    @Test
    void syncTemplateCommitsPublicProjectFilesToMainAndHiddenTestsOnlyToTestsBranch() {
        properties.setEditorRoot("");
        when(provider.getFiles(any(), any(), any(), eq(true))).thenReturn(List.of());
        when(provider.commitCode(any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));
        when(provider.commitBranch(any(), any(), any()))
                .thenReturn(new CommitResult(TESTS_COMMIT_SHA, "tests", Instant.now()));
        List<WorkspaceFile> files = List.of(
                new WorkspaceFile("README.md", "# Challenge"),
                new WorkspaceFile("pom.xml", "<project/>"),
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}"),
                new WorkspaceFile("src/test/java/ar/edu/utn/visible/PublicTest.java", "class PublicTest {}"),
                new WorkspaceFile("src/test/java/com/acme/ExternalPublicTest.java",
                        "class ExternalPublicTest {}"),
                new WorkspaceFile("src/test/java/com/acme/PublicSupport.java", "class PublicSupport {}"),
                new WorkspaceFile("tests/grading.yml", "{}"),
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java", "class HiddenTest {}"),
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/HiddenHelper.java", "class HiddenHelper {}"));

        service.syncTemplate("challenge-1", "professor-1", files, List.of(), "Save content", null, java.util.Map.of("refs/heads/main", "0".repeat(40), "refs/heads/tests", "0".repeat(40)));

        ArgumentCaptor<CommitCommand> mainCommand = ArgumentCaptor.forClass(CommitCommand.class);
        ArgumentCaptor<CommitCommand> hiddenCommand = ArgumentCaptor.forClass(CommitCommand.class);
        verify(provider).commitCode(any(), any(), mainCommand.capture());
        verify(provider).commitBranch(any(), any(), hiddenCommand.capture());
        assertThat(mainCommand.getValue().files()).extracting(WorkspaceFile::path)
                .containsExactly("README.md", "pom.xml", "src/main/java/ar/edu/utn/Main.java",
                        "src/test/java/ar/edu/utn/visible/PublicTest.java",
                        "src/test/java/com/acme/ExternalPublicTest.java",
                        "src/test/java/com/acme/PublicSupport.java");
        assertThat(hiddenCommand.getValue().branch()).isEqualTo("tests");
        assertThat(hiddenCommand.getValue().files()).extracting(WorkspaceFile::path)
                .containsExactly("tests/grading.yml", "tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java",
                        "tests/src/test/java/ar/edu/utn/hidden/HiddenHelper.java");
    }

    @Test
    void syncTemplateRoutesACompleteJavaSpringProjectToMainWithoutTheScaffoldMainSource() {
        properties.setEditorRoot("");
        when(provider.getFiles(any(), any(), any(), eq(true))).thenReturn(List.of());
        when(provider.commitCode(any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));
        when(provider.commitBranch(any(), any(), any()))
                .thenReturn(new CommitResult(TESTS_COMMIT_SHA, "tests", Instant.now()));
        List<WorkspaceFile> files = List.of(
                new WorkspaceFile("README.md", "# Challenge"),
                new WorkspaceFile("pom.xml", "<project/>"),
                new WorkspaceFile("src/main/java/ar/edu/utn/Application.java", "class Application {}"),
                new WorkspaceFile("src/main/java/ar/edu/utn/StudentService.java", "class StudentService {}"),
                new WorkspaceFile("src/test/java/ar/edu/utn/visible/StudentServiceVisibleTest.java",
                        "class StudentServiceVisibleTest {}"),
                new WorkspaceFile("tests/grading.yml", "{}"),
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/StudentServiceTest.java",
                        "class StudentServiceTest {}"));

        service.syncTemplate("challenge-1", "professor-1", files, List.of(), "Save content", null,
                java.util.Map.of("refs/heads/main", "0".repeat(40), "refs/heads/tests", "0".repeat(40)));

        ArgumentCaptor<CommitCommand> mainCommand = ArgumentCaptor.forClass(CommitCommand.class);
        ArgumentCaptor<CommitCommand> hiddenCommand = ArgumentCaptor.forClass(CommitCommand.class);
        verify(provider).commitCode(any(), any(), mainCommand.capture());
        verify(provider).commitBranch(any(), any(), hiddenCommand.capture());
        assertThat(mainCommand.getValue().files()).extracting(WorkspaceFile::path)
                .containsExactly("README.md", "pom.xml", "src/main/java/ar/edu/utn/Application.java",
                        "src/main/java/ar/edu/utn/StudentService.java",
                        "src/test/java/ar/edu/utn/visible/StudentServiceVisibleTest.java");
        assertThat(hiddenCommand.getValue().files()).extracting(WorkspaceFile::path)
                .containsExactly("tests/grading.yml",
                        "tests/src/test/java/ar/edu/utn/hidden/StudentServiceTest.java");
    }

    @Test
    void getTemplateFilesFallsBackToLegacySingularTestsBranch() {
        properties.setEditorRoot("");
        WorkspaceFile hidden = new WorkspaceFile("tests/grading.yml", "rules: {}");
        when(provider.getFiles(any(), any(), eq("main"), eq(true))).thenReturn(List.of(
                new WorkspaceFile("README.md", "# Challenge")));
        when(provider.getRepositoryFiles(any(), any(), eq("tests"))).thenThrow(new ProviderNotFoundException("canonical branch is absent"));
        when(provider.getRepositoryFiles(any(), any(), eq("test"))).thenReturn(List.of(hidden));

        assertThat(service.getTemplateFiles("challenge-1", "professor-1", "main"))
                .extracting(WorkspaceFile::path).containsExactly("README.md", "tests/grading.yml");
        verify(provider).getRepositoryFiles(any(), any(), eq("tests"));
        verify(provider).getRepositoryFiles(any(), any(), eq("test"));
    }

    @Test
    void contentStatusUsesLegacySingularTestsBranchWhenCanonicalBranchIsMissing() {
        properties.setEditorRoot("");
        when(provider.getFiles(any(), any(), eq("main"), eq(true))).thenReturn(List.of(
                new WorkspaceFile("README.md", "# Challenge"),
                new WorkspaceFile("pom.xml", "<project/>"),
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}")));
        when(provider.getRepositoryFiles(any(), any(), eq("tests"))).thenThrow(new ProviderNotFoundException("canonical branch is absent"));
        when(provider.getRepositoryFiles(any(), any(), eq("test"))).thenReturn(List.of(
                new WorkspaceFile("tests/grading.yml", "rules: {}"),
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java", "class HiddenTest {}")));

        assertThat(service.contentStatus("challenge-1", "professor-1", false).complete()).isTrue();
        verify(provider).getRepositoryFiles(any(), any(), eq("tests"));
        verify(provider).getRepositoryFiles(any(), any(), eq("test"));
    }

    @Test
    void getTemplateTestFilesUsesLegacySingularTestsBranchWhenCanonicalBranchIsMissing() {
        properties.setEditorRoot("");
        when(provider.getFiles(any(), any(), eq("main"), eq(true))).thenReturn(List.of(new WorkspaceFile("README.md", "# Challenge")));
        when(provider.getRepositoryFiles(any(), any(), eq("tests"))).thenThrow(new ProviderNotFoundException("canonical branch is absent"));
        when(provider.getRepositoryFiles(any(), any(), eq("test"))).thenReturn(List.of(new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java", "class HiddenTest {}")));

        assertThat(service.getTemplateTestFiles("challenge-1"))
                .extracting(WorkspaceFile::path).containsExactly("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java");
        verify(provider).getRepositoryFiles(any(), any(), eq("tests"));
        verify(provider).getRepositoryFiles(any(), any(), eq("test"));
    }

    @Test
    void syncTemplateCreatesCanonicalTestsBranchWhenBothHiddenBranchesAreAbsent() {
        properties.setEditorRoot("");
        List<WorkspaceFile> main = List.of(
                new WorkspaceFile("README.md", "# Challenge"),
                new WorkspaceFile("pom.xml", "<project/>"),
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}"));
        List<WorkspaceFile> hidden = List.of(
                new WorkspaceFile("tests/grading.yml", "rules: {}"),
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java", "class HiddenTest {}"));
        when(provider.getFiles(any(), any(), eq("main"), eq(true))).thenReturn(main);
        when(provider.getRepositoryFiles(any(), any(), eq("tests")))
                .thenThrow(new ProviderNotFoundException("canonical branch is absent"));
        when(provider.getRepositoryFiles(any(), any(), eq("test")))
                .thenThrow(new ProviderNotFoundException("legacy branch is absent"));
        when(provider.commitCode(any(), any(), any())).thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));
        when(provider.commitBranch(any(), any(), any())).thenReturn(new CommitResult(COMMIT_SHA, "tests", Instant.now()));

        assertThat(service.getTemplateTestFiles("challenge-1")).isEmpty();

        service.syncTemplate("challenge-1", "professor-1", List.of(main.get(0), main.get(1), main.get(2), hidden.get(0), hidden.get(1)), List.of(), "Save content", null, java.util.Map.of("refs/heads/main", "0".repeat(40), "refs/heads/tests", "0".repeat(40)));

        ArgumentCaptor<CommitCommand> mainCommand = ArgumentCaptor.forClass(CommitCommand.class);
        ArgumentCaptor<CommitCommand> hiddenCommand = ArgumentCaptor.forClass(CommitCommand.class);
        verify(provider).commitCode(any(), any(), mainCommand.capture());
        verify(provider).commitBranch(any(), any(), hiddenCommand.capture());
        assertThat(mainCommand.getValue().files()).extracting(WorkspaceFile::path)
                .doesNotContain("tests/grading.yml", "tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java");
        assertThat(hiddenCommand.getValue().branch()).isEqualTo("tests");
        assertThat(hiddenCommand.getValue().files()).containsExactly(
                new WorkspaceFile("tests/grading.yml", "rules: {}"),
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java", "class HiddenTest {}"));
        verify(provider, times(2)).getRepositoryFiles(any(), any(), eq("tests"));
    }
    @Test
    void syncTemplateMaterializesLegacyHiddenSnapshotOnTheCanonicalTestsBranchAndNeverWritesItToMain() {
        properties.setEditorRoot("");
        List<WorkspaceFile> main = List.of(
                new WorkspaceFile("README.md", "# Challenge"),
                new WorkspaceFile("pom.xml", "<project/>"),
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}"));
        List<WorkspaceFile> legacy = List.of(
                new WorkspaceFile("tests/grading.yml", "rules: {}"),
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java", "class HiddenTest {}"));
        when(provider.getFiles(any(), any(), eq("main"), eq(true))).thenReturn(main);
        when(provider.getRepositoryFiles(any(), any(), eq("tests"))).thenThrow(new ProviderNotFoundException("canonical branch is absent"));
        when(provider.getRepositoryFiles(any(), any(), eq("test"))).thenReturn(legacy);
        when(provider.commitCode(any(), any(), any())).thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));
        when(provider.commitBranch(any(), any(), any())).thenReturn(new CommitResult(COMMIT_SHA, "tests", Instant.now()));

        service.syncTemplate("challenge-1", "professor-1", main, List.of(), "Save content", null, java.util.Map.of("refs/heads/main", "0".repeat(40), "refs/heads/tests", "0".repeat(40)));

        ArgumentCaptor<CommitCommand> mainCommand = ArgumentCaptor.forClass(CommitCommand.class);
        ArgumentCaptor<CommitCommand> hiddenCommand = ArgumentCaptor.forClass(CommitCommand.class);
        verify(provider).commitCode(any(), any(), mainCommand.capture());
        verify(provider).commitBranch(any(), any(), hiddenCommand.capture());
        assertThat(mainCommand.getValue().files()).extracting(WorkspaceFile::path)
                .doesNotContain("tests/grading.yml", "tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java");
        assertThat(hiddenCommand.getValue().branch()).isEqualTo("tests");
        assertThat(hiddenCommand.getValue().files()).containsExactly(
                new WorkspaceFile("tests/grading.yml", "rules: {}"),
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java", "class HiddenTest {}"));
    }

    @Test
    void syncTemplateMaterializesLegacyPrivateTestsOnMainWhenTheSaveOnlyChangesTheReadme() {
        properties.setEditorRoot("");
        List<WorkspaceFile> main = List.of(
                new WorkspaceFile("README.md", "# Old readme"),
                new WorkspaceFile("consigna.md", "# Add two numbers"),
                new WorkspaceFile("starter/Main.java", "class Main {}"),
                new WorkspaceFile("pom.xml", "<project/>"),
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}"),
                new WorkspaceFile("tests/private/HiddenTest.java", "class HiddenTest {}"),
                new WorkspaceFile("grading.yml", "suite: sumas"));
        when(provider.getFiles(any(), any(), eq("main"), eq(true))).thenReturn(main);
        when(provider.getRepositoryFiles(any(), any(), eq("tests")))
                .thenThrow(new ProviderNotFoundException("no canonical tests branch"));
        when(provider.getRepositoryFiles(any(), any(), eq("test")))
                .thenThrow(new ProviderNotFoundException("no legacy tests branch"));
        when(provider.commitBranch(any(), any(), any()))
                .thenReturn(new CommitResult(TESTS_COMMIT_SHA, "tests", Instant.now()));
        when(provider.commitCode(any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));
        when(provider.getRepositoryFiles(any(), any(), eq(COMMIT_SHA))).thenReturn(List.of());

        service.syncTemplate("challenge-1", "professor-1",
                List.of(new WorkspaceFile("README.md", "# New readme")), List.of(),
                "Save content", null, ABSENT_REFS);

        ArgumentCaptor<CommitCommand> hiddenCommand = ArgumentCaptor.forClass(CommitCommand.class);
        verify(provider).commitBranch(any(), any(), hiddenCommand.capture());
        assertThat(hiddenCommand.getValue().files()).extracting(WorkspaceFile::path)
                .containsExactly("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java", "tests/grading.yml");
        ArgumentCaptor<CommitCommand> mainCommand = ArgumentCaptor.forClass(CommitCommand.class);
        verify(provider).commitCode(any(), any(), mainCommand.capture());
        assertThat(mainCommand.getValue().deletedPaths())
                .contains("tests/private/HiddenTest.java", "grading.yml");
    }

    @Test
    void syncTemplateRecordsTheNewVersionCommitShaOnTheChallenge() {
        when(provider.commitCode(any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));
        when(provider.commitBranch(any(), any(), any()))
                .thenReturn(new CommitResult(TESTS_COMMIT_SHA, "tests", Instant.now()));

        service.syncTemplate("challenge-1", "professor-1", completeTemplateContent(), List.of(), "Save content", null, java.util.Map.of("refs/heads/main", "0".repeat(40), "refs/heads/tests", "0".repeat(40)));

        assertThat(challenge.getVersionCommitSha()).isEqualTo(COMMIT_SHA);
        assertThat(challenge.getSanitizedTemplateCommitSha()).isEqualTo(COMMIT_SHA);
        verify(challengeRepository).save(challenge);
    }

    private static final java.util.Map<String, String> ABSENT_REFS =
            java.util.Map.of("refs/heads/main", "0".repeat(40), "refs/heads/tests", "0".repeat(40));

    private static final String PATCHED_STATEMENT = "Statement clarified by the professor";

    private static List<WorkspaceFile> templateWithReadme(String readme) {
        return List.of(
                new WorkspaceFile("README.md", readme),
                new WorkspaceFile("pom.xml", "<project/>"),
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}"),
                new WorkspaceFile("tests/grading.yml", "suite: sumas"),
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java", "class HiddenTest {}"));
    }

    private void stubMainAt(String sha) {
        when(refReader.readBranchRefs(any())).thenReturn(ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefMap.of(List.of(
                new ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRef("refs/heads/main", sha))));
    }

    private void stubAcceptedSync() {
        when(provider.commitCode(any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));
        when(provider.commitBranch(any(), any(), any()))
                .thenReturn(new CommitResult(TESTS_COMMIT_SHA, "tests", Instant.now()));
        stubMainAt(COMMIT_SHA);
        when(challengeRepository.publishStatementAtVersion(any(), any(), any())).thenReturn(1);
    }

    private void stubPreviousMain(List<WorkspaceFile> files) {
        when(provider.getFiles(any(), any(), any(), eq(true))).thenReturn(files);
    }

    private void stubStoredStatement(String statement) {
        when(challengeRepository.findStatementById("challenge-1")).thenReturn(java.util.Optional.of(statement));
    }

    private void saveTemplate(List<WorkspaceFile> files) {
        service.syncTemplate("challenge-1", "professor-1", files, List.of(), "Save content", null, ABSENT_REFS);
    }

    /** A complete stack template: the project under its backend component and the private tests under tests/. */
    private static List<WorkspaceFile> componentTemplateWithReadme(String readme) {
        return List.of(
                new WorkspaceFile("components/api/README.md", readme),
                new WorkspaceFile("components/api/pom.xml", "<project/>"),
                new WorkspaceFile("components/api/src/main/java/ar/edu/utn/Main.java", "class Main {}"),
                new WorkspaceFile("components/api/src/test/java/ar/edu/utn/visible/MainTest.java", "class MainTest {}"),
                new WorkspaceFile("tests/grading.yml", "suite: sumas"),
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java", "class HiddenTest {}"));
    }

    @Test
    void syncTemplateDerivesTheStatementFromTheReadmeWithoutTheSwitchesSection() {
        stubAcceptedSync();

        saveTemplate(templateWithReadme(
                "# Add two numbers\n\nSum two integers.\n\n## Interruptores (switches)\n\nFAIL-1: planted bug\n"));

        verify(challengeRepository).publishStatementAtVersion(
                "challenge-1", COMMIT_SHA, "# Add two numbers\n\nSum two integers.");
    }

    @Test
    void syncTemplateDerivesTheStatementFromTheReadmeOfTheBackendComponent() {
        org.springframework.test.util.ReflectionTestUtils.setField(challenge, "stackId", "spring-boot");
        stubAcceptedSync();

        saveTemplate(componentTemplateWithReadme(
                "# Add two numbers\n\nSum two integers.\n\n## Interruptores (switches)\n\nFAIL-1: planted bug\n"));

        // A web stack keeps its README under components/api, not at the editor root, so reading only the root left
        // the statement of every such challenge empty.
        verify(challengeRepository).publishStatementAtVersion(
                "challenge-1", COMMIT_SHA, "# Add two numbers\n\nSum two integers.");
    }

    @Test
    void syncTemplateKeepsAStatementEditedThroughPatchWhenTheComponentReadmeIsUntouched() {
        org.springframework.test.util.ReflectionTestUtils.setField(challenge, "stackId", "spring-boot");
        stubAcceptedSync();
        stubPreviousMain(componentTemplateWithReadme("# Add two numbers\n\nSum two integers."));
        stubStoredStatement(PATCHED_STATEMENT);

        saveTemplate(componentTemplateWithReadme("# Add two numbers\n\nSum two integers."));

        // Whether the README changed is judged on the same component path, or a patched statement would be lost.
        verify(challengeRepository, never()).publishStatementAtVersion(any(), any(), any());
    }

    @Test
    void syncTemplateLetsAChangedComponentReadmeReplaceTheStoredStatement() {
        org.springframework.test.util.ReflectionTestUtils.setField(challenge, "stackId", "spring-boot");
        stubAcceptedSync();
        stubPreviousMain(componentTemplateWithReadme("# Old\n\nOld text."));
        stubStoredStatement(PATCHED_STATEMENT);

        saveTemplate(componentTemplateWithReadme("# New\n\nNew text."));

        verify(challengeRepository).publishStatementAtVersion("challenge-1", COMMIT_SHA, "# New\n\nNew text.");
    }

    @Test
    void syncTemplateKeepsReadingTheRootReadmeOfAStackChallengeProvisionedAtTheRoot() {
        org.springframework.test.util.ReflectionTestUtils.setField(challenge, "stackId", "spring-boot");
        stubAcceptedSync();

        saveTemplate(templateWithReadme("# Add two numbers\n\nSum two integers."));

        verify(challengeRepository).publishStatementAtVersion(
                "challenge-1", COMMIT_SHA, "# Add two numbers\n\nSum two integers.");
    }

    @Test
    void syncTemplateKeepsAStatementEditedThroughPatchWhenTheReadmeIsUntouched() {
        stubAcceptedSync();
        stubPreviousMain(templateWithReadme("# Add two numbers\n\nSum two integers."));
        stubStoredStatement(PATCHED_STATEMENT);
        List<WorkspaceFile> files = new java.util.ArrayList<>(
                templateWithReadme("# Add two numbers\n\nSum two integers."));
        files.set(2, new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main { int changed; }"));

        saveTemplate(files);

        verify(challengeRepository, never()).publishStatementAtVersion(any(), any(), any());
    }

    @Test
    void syncTemplateDerivesAnUntouchedReadmeWhenTheStatementIsStillBlank() {
        stubAcceptedSync();
        stubPreviousMain(templateWithReadme("# Add two numbers\n\nSum two integers."));
        stubStoredStatement("");

        saveTemplate(templateWithReadme("# Add two numbers\n\nSum two integers."));

        verify(challengeRepository).publishStatementAtVersion(
                "challenge-1", COMMIT_SHA, "# Add two numbers\n\nSum two integers.");
    }

    @Test
    void syncTemplateLetsAChangedReadmeReplaceTheStoredStatement() {
        stubAcceptedSync();
        stubPreviousMain(templateWithReadme("# Old\n\nOld text."));
        stubStoredStatement(PATCHED_STATEMENT);

        saveTemplate(templateWithReadme("# New\n\nNew text."));

        verify(challengeRepository).publishStatementAtVersion("challenge-1", COMMIT_SHA, "# New\n\nNew text.");
    }

    @Test
    void syncTemplateLeavesTheStatementAloneWhenItAlreadyEqualsTheDerivedOne() {
        stubAcceptedSync();
        stubPreviousMain(templateWithReadme("# Old\n\nOld text."));
        stubStoredStatement("# New\n\nNew text.");

        saveTemplate(templateWithReadme("# New\n\nNew text."));

        verify(challengeRepository, never()).publishStatementAtVersion(any(), any(), any());
    }

    @Test
    void syncTemplateLeavesTheStatementAloneWhenNothingButHeadingsIsLeftOfTheReadme() {
        stubAcceptedSync();

        saveTemplate(templateWithReadme("## Switches\n\nFAIL-1: planted bug\n"));
        saveTemplate(templateWithReadme("# Add two numbers"));

        verify(challengeRepository, never()).publishStatementAtVersion(any(), any(), any());
    }

    @Test
    void syncTemplateKeepsTheStatementWhenTheSaveFailsOrItsOutcomeIsUnknown() {
        when(provider.commitCode(any(), any(), any()))
                .thenThrow(new ProviderTransientException("The exact ref update outcome is unknown"));
        when(provider.commitBranch(any(), any(), any()))
                .thenReturn(new CommitResult(TESTS_COMMIT_SHA, "tests", Instant.now()));

        assertThatThrownBy(() -> saveTemplate(templateWithReadme("# A different statement\n\nBody.")))
                .isInstanceOf(RuntimeException.class);

        verify(challengeRepository, never()).publishStatementAtVersion(any(), any(), any());
    }

    @Test
    void syncTemplateKeepsTheStatementWhenMainIsNotTheCommitOfTheSave() {
        stubAcceptedSync();
        stubMainAt(TESTS_COMMIT_SHA);

        saveTemplate(templateWithReadme("# A different statement\n\nBody."));

        verify(challengeRepository, never()).publishStatementAtVersion(any(), any(), any());
    }

    @Test
    void syncTemplateSkipsTheStatementWhenMainMovedOnBeforeItIsStored() {
        stubAcceptedSync();
        when(challengeRepository.publishStatementAtVersion(any(), any(), any())).thenReturn(0);

        CommitResult result = service.syncTemplate("challenge-1", "professor-1",
                templateWithReadme("# A different statement\n\nBody."), List.of(), "Save content", null, ABSENT_REFS);

        assertThat(result.commitSha()).isEqualTo(COMMIT_SHA);
    }

    @Test
    void syncTemplateDoesNotFailTheSaveWhenTheStatementCannotBeStored() {
        stubAcceptedSync();
        when(challengeRepository.publishStatementAtVersion(any(), any(), any()))
                .thenThrow(new IllegalStateException("db down"));

        CommitResult result = service.syncTemplate("challenge-1", "professor-1",
                templateWithReadme("# A different statement\n\nBody."), List.of(), "Save content", null, ABSENT_REFS);

        assertThat(result.commitSha()).isEqualTo(COMMIT_SHA);
    }

    @Test
    void syncTemplateKeepsTheFileBasedStatementOfALegacyTemplate() {
        properties.setEditorRoot("");
        stubAcceptedSync();
        List<WorkspaceFile> legacy = new java.util.ArrayList<>(
                templateWithReadme("# A different statement\n\nBody."));
        legacy.add(new WorkspaceFile("consigna.md", "# Add two numbers"));

        saveTemplate(legacy);

        verify(challengeRepository, never()).publishStatementAtVersion(any(), any(), any());
    }

    @Test
    void syncTemplateKeepsTheStatementWhenALegacyRepositoryReceivesOnlyTheReadme() {
        properties.setEditorRoot("");
        stubAcceptedSync();
        stubPreviousMain(List.of(
                new WorkspaceFile("consigna.md", "# Add two numbers"),
                new WorkspaceFile("starter/Main.java", "class Main {}"),
                new WorkspaceFile("README.md", "# Old readme\n\nOld.")));

        // The request carries neither consigna.md nor starter/: only the repository tree is legacy.
        saveTemplate(templateWithReadme("# New readme\n\nNew."));

        verify(challengeRepository, never()).publishStatementAtVersion(any(), any(), any());
    }

    @Test
    void syncTemplateTellsOtherModulesThatTheTemplateWasSaved() {
        when(provider.commitCode(any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));
        when(provider.commitBranch(any(), any(), any()))
                .thenReturn(new CommitResult(TESTS_COMMIT_SHA, "tests", Instant.now()));
        org.springframework.context.ApplicationEventPublisher events =
                mock(org.springframework.context.ApplicationEventPublisher.class);
        service.setApplicationEvents(events);

        service.syncTemplate("challenge-1", "professor-1", completeTemplateContent(), List.of(), "Save content", null,
                java.util.Map.of("refs/heads/main", "0".repeat(40), "refs/heads/tests", "0".repeat(40)));

        verify(events).publishEvent(new TemplateCommittedEvent("challenge-1"));
    }

    @Test
    void syncTemplatePinsTheTestsBranchCommitSeparatelyFromTheMainOne() {
        when(provider.commitBranch(any(), any(), any()))
                .thenReturn(new CommitResult(TESTS_COMMIT_SHA, "tests", Instant.now()));
        when(provider.commitCode(any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));
        when(provider.getRepositoryFiles(any(), any(), eq(COMMIT_SHA))).thenReturn(List.of());

        service.syncTemplate("challenge-1", "professor-1", completeTemplateContent(), List.of(), "Save content", null, java.util.Map.of("refs/heads/main", "0".repeat(40), "refs/heads/tests", "0".repeat(40)));

        assertThat(challenge.getTestsVersionCommitSha()).isEqualTo(TESTS_COMMIT_SHA);
        assertThat(challenge.getVersionCommitSha()).isEqualTo(COMMIT_SHA);
    }

    @Test
    void syncTemplateDoesNotCertifyWhenImmutableReadbackContainsProtectedPaths() {
        when(provider.commitCode(any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));
        when(provider.getRepositoryFiles(any(), any(), eq(COMMIT_SHA))).thenReturn(List.of(
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/Hidden.java", "class Hidden {}")));

        assertThatThrownBy(() -> service.syncTemplate("challenge-1", "professor-1",
                completeTemplateContent(), List.of(), "Save content", null, java.util.Map.of("refs/heads/main", "0".repeat(40), "refs/heads/tests", "0".repeat(40)))).isInstanceOf(WorkspaceNotConfiguredException.class);

        assertThat(challenge.getSanitizedTemplateCommitSha()).isNull();
        verify(challengeRepository, never()).save(any());
    }

    @Test
    void syncTemplateDoesNotCertifyWhenImmutableReadbackContainsGradingFileOnMain() {
        when(provider.commitCode(any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));
        when(provider.getRepositoryFiles(any(), any(), eq(COMMIT_SHA))).thenReturn(List.of(
                new WorkspaceFile("tests/grading.yml", "suite: hidden")));

        assertThatThrownBy(() -> service.syncTemplate("challenge-1", "professor-1",
                completeTemplateContent(), List.of(), "Save content", null, java.util.Map.of("refs/heads/main", "0".repeat(40), "refs/heads/tests", "0".repeat(40)))).isInstanceOf(WorkspaceNotConfiguredException.class);

        assertThat(challenge.getSanitizedTemplateCommitSha()).isNull();
        verify(challengeRepository, never()).save(any());
    }

    @Test
    void syncTemplateReadsBackTheReturnedMainShaRatherThanTheBranchHead() {
        when(provider.commitBranch(any(), any(), any()))
                .thenReturn(new CommitResult(TESTS_COMMIT_SHA, "tests", Instant.now()));
        when(provider.commitCode(any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));
        when(provider.getRepositoryFiles(any(), any(), eq(COMMIT_SHA))).thenReturn(List.of());

        service.syncTemplate("challenge-1", "professor-1", completeTemplateContent(), List.of(), "Save content", null, java.util.Map.of("refs/heads/main", "0".repeat(40), "refs/heads/tests", "0".repeat(40)));

        verify(provider).getRepositoryFiles(any(), eq("https://git.test/org/challenge-1-template"), eq(COMMIT_SHA));
    }

    @Test
    void syncTemplateDoesNotCertifyWhenImmutableReadbackCannotBeCompleted() {
        when(provider.commitCode(any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));
        when(provider.getRepositoryFiles(any(), any(), eq(COMMIT_SHA)))
                .thenThrow(new ProviderTransientException("readback unavailable"));

        assertThatThrownBy(() -> service.syncTemplate("challenge-1", "professor-1",
                completeTemplateContent(), List.of(), "Save content", null, java.util.Map.of("refs/heads/main", "0".repeat(40), "refs/heads/tests", "0".repeat(40)))).isInstanceOf(ProviderTransientException.class);

        assertThat(challenge.getSanitizedTemplateCommitSha()).isNull();
        verify(challengeRepository, never()).save(any());
    }

    @Test
    void syncTemplateDoesNotPublishContentToMotorForAVariantRow() {
        PracticalChallengeEntity variant = PracticalChallengeEntity.builder()
                .id("challenge-variant")
                .organizationId(ORGANIZATION)
                .challengeId("challenge-1")
                .courseId("course-1")
                .userCreatorId("professor-1")
                .statement("# Add two numbers")
                .repositoryUrl("https://git.test/org/challenge-1-template")
                .build();
        variant.recordRepositorySlug("add-two-numbers-teacher-login");
        when(challengeRepository.findById("challenge-variant")).thenReturn(Optional.of(variant));
        when(provider.getFiles(any(), any(), any(), eq(true))).thenReturn(List.of());
        when(provider.commitCode(any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));

        service.syncTemplate("challenge-variant", "professor-1", completeTemplateContent(), List.of(),
                "Save content", null, java.util.Map.of("refs/heads/main", "0".repeat(40),
                        "refs/heads/tests", "0".repeat(40)));

        verify(provider).commitCode(any(), any(), any());
        verify(eventPublisher, never()).publishPracticalContentPersisted(any());
    }

    @Test
    void syncTemplatePublishesContentPersistedTheFirstTimeItBecomesComplete() {
        when(provider.getFiles(any(), any(), any(), eq(true))).thenReturn(List.of());
        when(provider.commitCode(any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));

        service.syncTemplate("challenge-1", "professor-1", completeTemplateContent(), List.of(), "Save content", null, java.util.Map.of("refs/heads/main", "0".repeat(40), "refs/heads/tests", "0".repeat(40)));

        verify(eventPublisher).publishPracticalContentPersisted(
                new PracticalContentPersistedPayload("challenge-1", COMMIT_SHA));
    }

    @Test
    void announceGeneratedContentTellsMotorWhenTheGeneratedTreeIsAlreadyComplete() {
        when(challengeRepository.findByIdWithCatalog("challenge-1")).thenReturn(Optional.of(challenge));
        when(eventPublisher.practicalContentAnnounced("challenge-1")).thenReturn(false);
        when(provider.getFiles(any(), any(), any(), eq(true))).thenReturn(List.of(
                new WorkspaceFile("README.md", "# Add two numbers"),
                new WorkspaceFile("pom.xml", "<project/>"),
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}")));
        when(provider.getRepositoryFiles(any(), any(), eq("tests"))).thenReturn(List.of(
                new WorkspaceFile("tests/grading.yml", "suite: sumas"),
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java", "class HiddenTest {}")));

        service.announceGeneratedContent("challenge-1", COMMIT_SHA);

        // A template generated complete never goes through the save that sends this event, and Motor refuses to
        // publish a challenge it never heard the content of.
        verify(eventPublisher).publishPracticalContentPersisted(
                new PracticalContentPersistedPayload("challenge-1", COMMIT_SHA));
    }

    @Test
    void announceGeneratedContentWaitsForTheSaveThatCompletesAnIncompleteTemplate() {
        when(challengeRepository.findByIdWithCatalog("challenge-1")).thenReturn(Optional.of(challenge));
        when(eventPublisher.practicalContentAnnounced("challenge-1")).thenReturn(false);
        when(provider.getFiles(any(), any(), any(), eq(true))).thenReturn(List.of(
                new WorkspaceFile("README.md", "# Add two numbers")));
        when(provider.getRepositoryFiles(any(), any(), eq("tests"))).thenReturn(List.of());

        service.announceGeneratedContent("challenge-1", COMMIT_SHA);

        // The first save that completes it sends the event itself, and Motor rejects a second one.
        verify(eventPublisher, never()).publishPracticalContentPersisted(any());
    }

    @Test
    void announceGeneratedContentNeverTellsMotorForAVariantRow() {
        PracticalChallengeEntity variant = PracticalChallengeEntity.builder()
                .id("challenge-variant")
                .organizationId(ORGANIZATION)
                .challengeId("challenge-1")
                .courseId("course-1")
                .userCreatorId("professor-1")
                .statement("# Add two numbers")
                .repositoryUrl("https://git.test/org/challenge-1-template")
                .build();
        when(challengeRepository.findByIdWithCatalog("challenge-variant")).thenReturn(Optional.of(variant));

        service.announceGeneratedContent("challenge-variant", COMMIT_SHA);

        verify(eventPublisher, never()).publishPracticalContentPersisted(any());
    }

    @Test
    void announceGeneratedContentReadsTheCatalogOfTheChallengeInsideTheCall() {
        // The provisioning job is not transactional: the catalog (type, profile, language) the completeness rule reads
        // must come with the challenge, or reading it fails with "could not initialize proxy - no session".
        ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity detached =
                mock(ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity.class);
        when(detached.getId()).thenThrow(new org.hibernate.LazyInitializationException("no session"));
        PracticalChallengeEntity lazy = PracticalChallengeEntity.builder().id("challenge-1")
                .organizationId(ORGANIZATION).courseId("course-1").userCreatorId("professor-1")
                .repositoryUrl("https://git.test/org/challenge-1-template").challengeType(detached).build();
        when(challengeRepository.findById("challenge-1")).thenReturn(Optional.of(lazy));
        when(challengeRepository.findByIdWithCatalog("challenge-1")).thenReturn(Optional.of(challenge));
        when(eventPublisher.practicalContentAnnounced("challenge-1")).thenReturn(false);
        when(provider.getFiles(any(), any(), any(), eq(true))).thenReturn(List.of(
                new WorkspaceFile("README.md", "# Add two numbers"),
                new WorkspaceFile("pom.xml", "<project/>"),
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}")));
        when(provider.getRepositoryFiles(any(), any(), eq("tests"))).thenReturn(List.of(
                new WorkspaceFile("tests/grading.yml", "suite: sumas"),
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java", "class HiddenTest {}")));

        service.announceGeneratedContent("challenge-1", COMMIT_SHA);

        verify(eventPublisher).publishPracticalContentPersisted(
                new PracticalContentPersistedPayload("challenge-1", COMMIT_SHA));
    }

    @Test
    void announceGeneratedContentDoesNotRepeatAContentAlreadyAnnounced() {
        when(challengeRepository.findByIdWithCatalog("challenge-1")).thenReturn(Optional.of(challenge));
        when(eventPublisher.practicalContentAnnounced("challenge-1")).thenReturn(true);

        service.announceGeneratedContent("challenge-1", COMMIT_SHA);

        // Motor accepts one first-content event per challenge and dead-letters the second one.
        verify(eventPublisher, never()).publishPracticalContentPersisted(any());
    }

    @Test
    void announceGeneratedContentIgnoresAChallengeThatNoLongerExists() {
        when(challengeRepository.findByIdWithCatalog("ghost")).thenReturn(Optional.empty());

        service.announceGeneratedContent("ghost", COMMIT_SHA);

        verify(eventPublisher, never()).publishPracticalContentPersisted(any());
    }

    @Test
    void syncTemplateAnnouncesTheContentOfAChallengeMotorNeverHeardOf() {
        // The content was complete before this save (a template generated complete), so the save is not the one
        // that completes it; but no event was ever sent for it, and Motor refuses to publish it without one.
        when(eventPublisher.practicalContentAnnounced("challenge-1")).thenReturn(false);
        when(provider.getFiles(any(), any(), any(), eq(true))).thenReturn(List.of(
                new WorkspaceFile("README.md", "# Add two numbers"),
                new WorkspaceFile("pom.xml", "<project/>"),
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}")));
        when(provider.getRepositoryFiles(any(), any(), eq("tests"))).thenReturn(List.of(
                new WorkspaceFile("tests/grading.yml", "suite: sumas"),
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java", "class HiddenTest {}")));
        when(provider.commitCode(any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));

        service.syncTemplate("challenge-1", "professor-1", completeTemplateContent(), List.of(), "Save content", null, java.util.Map.of("refs/heads/main", "0".repeat(40), "refs/heads/tests", "0".repeat(40)));

        verify(eventPublisher).publishPracticalContentPersisted(
                new PracticalContentPersistedPayload("challenge-1", COMMIT_SHA));
    }

    @Test
    void syncTemplateDoesNotRepublishWhenTheContentWasAlreadyComplete() {
        when(provider.getFiles(any(), any(), any(), eq(true))).thenReturn(List.of(
                new WorkspaceFile("README.md", "# Add two numbers"),
                new WorkspaceFile("pom.xml", "<project/>"),
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}")));
        when(provider.getRepositoryFiles(any(), any(), eq("tests"))).thenReturn(List.of(
                new WorkspaceFile("tests/grading.yml", "suite: sumas"),
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java", "class HiddenTest {}")));
        when(provider.commitCode(any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));

        service.syncTemplate("challenge-1", "professor-1", completeTemplateContent(), List.of(), "Save content", null, java.util.Map.of("refs/heads/main", "0".repeat(40), "refs/heads/tests", "0".repeat(40)));

        verify(eventPublisher, never()).publishPracticalContentPersisted(any());
    }

    @Test
    void syncTemplateIgnoresDeletedPathsThatDoNotExistInTheRepository() {
        when(provider.getFiles(any(), any(), any(), eq(true))).thenReturn(List.of(
                new WorkspaceFile("README.md", "# Add two numbers"),
                new WorkspaceFile("pom.xml", "<project/>"),
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}"),
                new WorkspaceFile("src/main/java/ar/edu/utn/Old.java", "class Old {}")));
        when(provider.commitCode(any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));

        service.syncTemplate("challenge-1", "professor-1", completeTemplateContent(),
                List.of("src/main/java/ar/edu/utn/Old.java", "src/main/java/ar/edu/utn/Ghost.java",
                        "tests/src/test/java/ar/edu/utn/hidden/Ghost.java"), "Save content", null, java.util.Map.of("refs/heads/main", "0".repeat(40), "refs/heads/tests", "0".repeat(40)));

        assertThat(commitOn(sentCommits(), "main").deletedPaths()).containsExactly("src/main/java/ar/edu/utn/Old.java");
    }

    @Test
    void syncTemplateDropsATestsDeletionTheTestsBranchDoesNotHave() {
        when(provider.getFiles(any(), any(), eq("main"), eq(true))).thenReturn(List.of(
                new WorkspaceFile("README.md", "# Add two numbers"),
                new WorkspaceFile("pom.xml", "<project/>"),
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}")));
        when(provider.getRepositoryFiles(any(), any(), eq("tests"))).thenReturn(List.of(
                new WorkspaceFile("tests/grading.yml", "suite: sumas"),
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java", "class HiddenTest {}")));
        when(provider.commitBranch(any(), any(), any()))
                .thenReturn(new CommitResult(TESTS_COMMIT_SHA, "tests", Instant.now()));
        when(provider.commitCode(any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));

        service.syncTemplate("challenge-1", "professor-1", completeTemplateContent(),
                List.of("tests/src/test/java/ar/edu/utn/hidden/ParesTest.java"), "Save content", null, java.util.Map.of("refs/heads/main", "0".repeat(40), "refs/heads/tests", "0".repeat(40)));

        assertThat(commitOn(sentCommits(), "tests").deletedPaths()).isEmpty();
    }

    @Test
    void syncTemplateStillRemovesATestsFileWhenTheTestsBranchIsCreated() {
        when(provider.getFiles(any(), any(), eq("main"), eq(true))).thenReturn(List.of(
                new WorkspaceFile("README.md", "# Add two numbers"),
                new WorkspaceFile("pom.xml", "<project/>"),
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}")));
        when(provider.getRepositoryFiles(any(), any(), eq("tests")))
                .thenThrow(new ProviderNotFoundException("no branch test"));
        when(provider.commitCode(any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));

        service.syncTemplate("challenge-1", "professor-1", completeTemplateContent(),
                List.of("tests/src/test/java/ar/edu/utn/hidden/ParesTest.java"), "Save content", null, java.util.Map.of("refs/heads/main", "0".repeat(40), "refs/heads/tests", "0".repeat(40)));

        ArgumentCaptor<CommitCommand> mainCommand = ArgumentCaptor.forClass(CommitCommand.class);
        ArgumentCaptor<CommitCommand> testsCommand = ArgumentCaptor.forClass(CommitCommand.class);
        verify(provider).commitCode(any(), any(), mainCommand.capture());
        verify(provider).commitBranch(any(), any(), testsCommand.capture());
        assertThat(testsCommand.getValue().deletedPaths())
                .containsExactly("tests/src/test/java/ar/edu/utn/hidden/ParesTest.java");
        assertThat(mainCommand.getValue().deletedPaths()).isEmpty();
    }

    @Test
    void syncTemplateUsesTheProvidedMessage() {
        when(provider.commitCode(any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));

        service.syncTemplate("challenge-1", "professor-1", completeTemplateContent(), List.of(), "Fix the public code", null, java.util.Map.of("refs/heads/main", "0".repeat(40), "refs/heads/tests", "0".repeat(40)));

        ArgumentCaptor<CommitCommand> command = ArgumentCaptor.forClass(CommitCommand.class);
        verify(provider).commitCode(any(), any(), command.capture());
        assertThat(command.getValue().message()).isEqualTo("Fix the public code");
    }

    @Test
    void syncTemplateRejectsAForeignProfessor() {
        assertThatThrownBy(() -> service.syncTemplate("challenge-1", "professor-2",
                List.of(new WorkspaceFile("Main.java", "code")), List.of(), "Save content", null, java.util.Map.of("refs/heads/main", "0".repeat(40), "refs/heads/tests", "0".repeat(40))))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
    }

    @Test
    void syncTemplateRemovesTheDeletedPaths() {
        when(provider.getFiles(any(), any(), any(), eq(true))).thenReturn(List.of(
                new WorkspaceFile("README.md", "# Add two numbers"),
                new WorkspaceFile("pom.xml", "<project/>"),
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}")));
        when(provider.getRepositoryFiles(any(), any(), eq("tests"))).thenReturn(List.of(
                new WorkspaceFile("tests/grading.yml", "suite: sumas"),
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java", "class HiddenTest {}"),
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/OtherTest.java", "class OtherTest {}")));
        when(provider.commitBranch(any(), any(), any()))
                .thenReturn(new CommitResult(TESTS_COMMIT_SHA, "tests", Instant.now()));
        when(provider.commitCode(any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));

        service.syncTemplate("challenge-1", "professor-1", completeTemplateContent(),
                List.of("tests/src/test/java/ar/edu/utn/hidden/OtherTest.java"), "Save content", null, java.util.Map.of("refs/heads/main", "0".repeat(40), "refs/heads/tests", "0".repeat(40)));

        ArgumentCaptor<CommitCommand> testsCommand = ArgumentCaptor.forClass(CommitCommand.class);
        verify(provider).commitBranch(any(), any(), testsCommand.capture());
        assertThat(testsCommand.getValue().deletedPaths())
                .containsExactly("tests/src/test/java/ar/edu/utn/hidden/OtherTest.java");
    }

    @Test
    void syncTemplateRejectsADeletionThatWouldLeaveTheContentIncomplete() {
        when(provider.getFiles(any(), any(), any(), eq(true))).thenReturn(List.of(
                new WorkspaceFile("README.md", "# Add two numbers"),
                new WorkspaceFile("pom.xml", "<project/>"),
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}")));

        assertThatThrownBy(() -> service.syncTemplate("challenge-1", "professor-1",
                List.of(new WorkspaceFile("README.md", "# Add two numbers")),
                List.of("pom.xml"), "Save content", null, java.util.Map.of("refs/heads/main", "0".repeat(40), "refs/heads/tests", "0".repeat(40))))
                .isInstanceOf(IncompleteChallengeContentException.class)
                .hasMessageContaining("pom.xml");
        verify(provider, times(0)).commitCode(any(), any(), any());
    }

    @Test
    void syncTemplateRejectsDeletingTheOnlyHiddenJavaTestBeforeEitherCommit() {
        when(provider.getFiles(any(), any(), eq("main"), eq(true))).thenReturn(List.of(
                new WorkspaceFile("README.md", "# Add two numbers"),
                new WorkspaceFile("pom.xml", "<project/>"),
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}")));
        when(provider.getRepositoryFiles(any(), any(), eq("tests"))).thenReturn(List.of(
                new WorkspaceFile("grading.yml", "suite: sumas"),
                new WorkspaceFile("src/test/java/ar/edu/utn/hidden/HiddenTest.java", "class HiddenTest {}")));
        when(provider.commitBranch(any(), any(), any()))
                .thenReturn(new CommitResult(TESTS_COMMIT_SHA, "tests", Instant.now()));
        when(provider.commitCode(any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));

        List<WorkspaceFile> content = completeTemplateContent().stream()
                .filter(file -> !file.path().endsWith("HiddenTest.java")).toList();
        assertThatThrownBy(() -> service.syncTemplate("challenge-1", "professor-1", content,
                List.of("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java"), "Save content", null, java.util.Map.of("refs/heads/main", "0".repeat(40), "refs/heads/tests", "0".repeat(40))))
                .isInstanceOf(IncompleteChallengeContentException.class);
        verify(provider, never()).commitBranch(any(), any(), any());
        verify(provider, never()).commitCode(any(), any(), any());
    }

    @Test
    void syncTemplateRejectsDeletingGradingFileFromCompleteTestsBranchBeforeEitherCommit() {
        when(provider.getFiles(any(), any(), eq("main"), eq(true))).thenReturn(List.of(
                new WorkspaceFile("README.md", "# Add two numbers"),
                new WorkspaceFile("pom.xml", "<project/>"),
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}")));
        when(provider.getRepositoryFiles(any(), any(), eq("tests"))).thenReturn(List.of(
                new WorkspaceFile("grading.yml", "suite: sumas"),
                new WorkspaceFile("src/test/java/ar/edu/utn/hidden/HiddenTest.java", "class HiddenTest {}")));
        when(provider.commitBranch(any(), any(), any()))
                .thenReturn(new CommitResult(TESTS_COMMIT_SHA, "tests", Instant.now()));
        when(provider.commitCode(any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));

        List<WorkspaceFile> content = completeTemplateContent().stream()
                .filter(file -> !file.path().equals("tests/grading.yml")).toList();
        assertThatThrownBy(() -> service.syncTemplate("challenge-1", "professor-1", content,
                List.of("tests/grading.yml"), "Save content", null, java.util.Map.of("refs/heads/main", "0".repeat(40), "refs/heads/tests", "0".repeat(40))))
                .isInstanceOf(IncompleteChallengeContentException.class);
        verify(provider, never()).commitBranch(any(), any(), any());
        verify(provider, never()).commitCode(any(), any(), any());
    }

    @Test
    void syncTemplateRejectsADeletionOutsideTheEditorRoot() {
        assertThatThrownBy(() -> service.syncTemplate("challenge-1", "professor-1",
                completeTemplateContent(), List.of("other/secret.txt"), "Save content", null, java.util.Map.of("refs/heads/main", "0".repeat(40), "refs/heads/tests", "0".repeat(40))))
                .isInstanceOf(InvalidWorkspacePathException.class);
        verify(provider, times(0)).commitCode(any(), any(), any());
    }

    @Test
    void syncTemplateDropsADeletionTheCommitAlsoWrites() {
        when(provider.getFiles(any(), any(), any(), eq(true))).thenReturn(List.of(
                new WorkspaceFile("README.md", "# Add two numbers"),
                new WorkspaceFile("pom.xml", "<project/>"),
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}")));
        when(provider.commitCode(any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));

        service.syncTemplate("challenge-1", "professor-1", completeTemplateContent(),
                List.of("src/main/java/ar/edu/utn/Main.java"), "Save content", null, java.util.Map.of("refs/heads/main", "0".repeat(40), "refs/heads/tests", "0".repeat(40)));

        ArgumentCaptor<CommitCommand> command = ArgumentCaptor.forClass(CommitCommand.class);
        verify(provider).commitCode(any(), any(), command.capture());
        assertThat(command.getValue().deletedPaths()).doesNotContain("src/main/java/ar/edu/utn/Main.java");
    }

    @Test
    void syncTemplateEnsuresTheTestsBranchFromMainBeforeWritingIt() {
        when(provider.commitCode(any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));

        service.syncTemplate("challenge-1", "professor-1", completeTemplateContent(), List.of(), "Save content", null, java.util.Map.of("refs/heads/main", "0".repeat(40), "refs/heads/tests", "0".repeat(40)));

        verify(provider).ensureBranch(any(), eq("https://git.test/org/challenge-1-template"), eq("tests"),
                eq("main"));
    }

    @Test
    void syncTemplateWritesTheTestsBranchBeforeTheMainBranch() {
        when(provider.commitCode(any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));

        service.syncTemplate("challenge-1", "professor-1", completeTemplateContent(), List.of(), "Save content", null, java.util.Map.of("refs/heads/main", "0".repeat(40), "refs/heads/tests", "0".repeat(40)));

        InOrder order = inOrder(provider);
        order.verify(provider).commitBranch(any(), any(), argThat(command -> command != null && "tests".equals(command.branch())));
        order.verify(provider).commitCode(any(), any(), argThat(command -> command != null && "main".equals(command.branch())));
    }

    @Test
    void syncTemplateRoutesTheGradingFileToTheRootOfTheTestsBranch() {
        when(provider.commitCode(any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));

        service.syncTemplate("challenge-1", "professor-1", List.of(
                new WorkspaceFile("README.md", "# Add two numbers"),
                new WorkspaceFile("pom.xml", "<project/>"),
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}"),
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java", "class HiddenTest {}"),
                new WorkspaceFile("tests/grading.yml", "suite: sumas")), List.of(), "Save content", null, java.util.Map.of("refs/heads/main", "0".repeat(40), "refs/heads/tests", "0".repeat(40)));

        ArgumentCaptor<CommitCommand> testsCommand = ArgumentCaptor.forClass(CommitCommand.class);
        ArgumentCaptor<CommitCommand> mainCommand = ArgumentCaptor.forClass(CommitCommand.class);
        verify(provider).commitBranch(any(), any(), testsCommand.capture());
        verify(provider).commitCode(any(), any(), mainCommand.capture());
        assertThat(testsCommand.getValue().files()).extracting(WorkspaceFile::path)
                .containsExactlyInAnyOrder("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java", "tests/grading.yml");
        assertThat(mainCommand.getValue().files()).extracting(WorkspaceFile::path)
                .containsExactlyInAnyOrder("README.md", "pom.xml", "src/main/java/ar/edu/utn/Main.java");
    }

    @Test
    void syncTemplateRemovesTheTestsAlreadyOnMainSoTheStudentRepositoryNeverGetsThem() {
        when(provider.getFiles(any(), any(), eq("main"), eq(true))).thenReturn(List.of(
                new WorkspaceFile("README.md", "# Add two numbers"),
                new WorkspaceFile("pom.xml", "<project/>"),
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}")));
        when(provider.commitCode(any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));

        service.syncTemplate("challenge-1", "professor-1", completeTemplateContent(), List.of(), "Save content", null, java.util.Map.of("refs/heads/main", "0".repeat(40), "refs/heads/tests", "0".repeat(40)));

        ArgumentCaptor<CommitCommand> mainCommand = ArgumentCaptor.forClass(CommitCommand.class);
        verify(provider).commitCode(any(), any(), mainCommand.capture());
        assertThat(mainCommand.getValue().deletedPaths())
                .doesNotContain("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java");
    }

    @Test
    void syncTemplateReportsAPartialSaveWhenTheMainBranchFailsAfterTheTestsWereWritten() {
        when(provider.commitBranch(any(), any(), argThat(command -> command != null && "tests".equals(command.branch()))))
                .thenReturn(new CommitResult(TESTS_COMMIT_SHA, "tests", Instant.now()));
        when(provider.commitCode(any(), any(), argThat(command -> command != null && "main".equals(command.branch()))))
                .thenThrow(new ProviderTransientException("provider unavailable"));

        assertThatThrownBy(() -> service.syncTemplate("challenge-1", "professor-1", completeTemplateContent(),
                List.of(), "Save content", null, java.util.Map.of("refs/heads/main", "0".repeat(40), "refs/heads/tests", "0".repeat(40))))
                .isInstanceOf(TemplateCommitIncompleteException.class)
                .hasMessageContaining("save the challenge again");
        verify(challengeRepository, never()).save(any());
        verify(eventPublisher, never()).publishPracticalContentPersisted(any());
    }

    @Test
    void syncTemplateRetryAfterAPartialSaveDoesNotRewriteTheTestsBranchWithoutHiddenChanges() {
        List<WorkspaceFile> publicContent = completeTemplateContent().stream()
                .filter(file -> !file.path().startsWith("tests/")).toList();
        when(provider.getFiles(any(), any(), eq("main"), eq(true))).thenReturn(publicContent);
        when(provider.getRepositoryFiles(any(), any(), eq("tests"))).thenReturn(
                completeTemplateContent().stream().filter(file -> file.path().startsWith("tests/")).toList());
        when(provider.commitBranch(any(), any(), argThat(command -> command != null
                && "tests".equals(command.branch()))))
                .thenReturn(new CommitResult(TESTS_COMMIT_SHA, "tests", Instant.now()));
        when(provider.commitCode(any(), any(), argThat(command -> command != null && "main".equals(command.branch()))))
                .thenThrow(new ProviderClientException("main refused"))
                .thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));

        assertThatThrownBy(() -> service.syncTemplate("challenge-1", "professor-1",
                completeTemplateContent(), List.of(), "Save content", "partial-save", ABSENT_REFS))
                .isInstanceOf(TemplateCommitIncompleteException.class);

        service.syncTemplate("challenge-1", "professor-1", publicContent, List.of(),
                "Save content", "retry-after-partial", ABSENT_REFS);

        verify(provider, times(1)).commitBranch(any(), any(), any());
        ArgumentCaptor<CommitCommand> mainCommands = ArgumentCaptor.forClass(CommitCommand.class);
        verify(provider, times(2)).commitCode(any(), any(), mainCommands.capture());
        assertThat(mainCommands.getAllValues().get(1).files()).extracting(WorkspaceFile::path)
                .containsExactly("README.md", "pom.xml", "src/main/java/ar/edu/utn/Main.java");
        verify(writeCoordinator).acquire(any(), eq("partial-save"), any());
        verify(writeCoordinator).acquire(any(), eq("retry-after-partial"), any());
    }

    @Test
    void syncTemplateKeepsATransientPartialSavePendingInsteadOfFinalizingIt() {
        when(provider.commitBranch(any(), any(), argThat(command -> command != null
                && "tests".equals(command.branch()))))
                .thenReturn(new CommitResult(TESTS_COMMIT_SHA, "tests", Instant.now()));
        when(provider.commitCode(any(), any(), argThat(command -> command != null && "main".equals(command.branch()))))
                .thenThrow(new ProviderTransientException("provider unavailable"));

        assertThatThrownBy(() -> service.syncTemplate("challenge-1", "professor-1", completeTemplateContent(),
                List.of(), "Save content", "transient-save", ABSENT_REFS))
                .isInstanceOf(TemplateCommitIncompleteException.class);

        verify(writeCoordinator, never()).complete(any(), any());
    }

    @Test
    void syncTemplateWritesNothingWhenTheTestsBranchCannotBeCreated() {
        doThrow(new ProviderClientException("branch refused"))
                .when(provider).ensureBranch(any(), any(), any(), any());

        assertThatThrownBy(() -> service.syncTemplate("challenge-1", "professor-1", completeTemplateContent(),
                List.of(), "Save content", null, java.util.Map.of("refs/heads/main", "0".repeat(40), "refs/heads/tests", "0".repeat(40))))
                .isInstanceOf(ProviderClientException.class);
        verify(provider, never()).commitCode(any(), any(), any());
        verify(challengeRepository, never()).save(any());
    }

    @Test
    void contentStatusCountsTheTestsOfTheTestsBranchAsPartOfTheContent() {
        when(provider.getFiles(any(), any(), eq("main"), eq(true))).thenReturn(List.of(
                new WorkspaceFile("README.md", "# Add two numbers"),
                new WorkspaceFile("pom.xml", "<project/>"),
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}")));
        when(provider.getRepositoryFiles(any(), any(), eq("tests"))).thenReturn(List.of(
                new WorkspaceFile("tests/grading.yml", "suite: sumas"),
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java", "class HiddenTest {}")));

        ChallengeContentStatus status = service.contentStatus("challenge-1", "professor-1", false);

        assertThat(status.complete()).isTrue();
        assertThat(status.missing()).isEmpty();
    }

    private List<CommitCommand> sentCommits() {
        ArgumentCaptor<CommitCommand> mainCaptor = ArgumentCaptor.forClass(CommitCommand.class);
        ArgumentCaptor<CommitCommand> testsCaptor = ArgumentCaptor.forClass(CommitCommand.class);
        verify(provider, atLeastOnce()).commitCode(any(), any(), mainCaptor.capture());
        verify(provider, atLeastOnce()).commitBranch(any(), any(), testsCaptor.capture());
        return java.util.stream.Stream.concat(mainCaptor.getAllValues().stream(), testsCaptor.getAllValues().stream())
                .toList();
    }

    private static CommitCommand commitOn(List<CommitCommand> commits, String branch) {
        return commits.stream()
                .filter(command -> branch.equals(command.branch()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("no commit was sent to branch " + branch));
    }

    @Test
    void gitStatusResolvesTheProviderAndDelegatesTheCheckToThePort() {
        WorkspaceGitStatus status = new WorkspaceGitStatus(true, "org", 7L, Instant.now(), "authorized");
        when(courseGitConfigPort.findByCohortId(COHORT)).thenReturn(Optional.of(
                new GitCourseConfig(GitProviderType.GITHUB, "org", "https://api.github.com")));
        when(teachingAccess.isActiveTeacherOf("professor-1", COHORT)).thenReturn(true);
        when(provider.checkStatus(any())).thenReturn(status);

        assertThat(service.gitStatus(COHORT, "professor-1")).isEqualTo(status);
        verify(providerFactory).getProvider(GitProviderType.GITHUB);
        verify(provider).checkStatus(any());
    }

    @Test
    void gitStatusWithoutACourseIdChecksTheConfiguredWorkspaceWithoutMembership() {
        properties.setAllowUnscopedPreflight(true);
        WorkspaceGitStatus status = new WorkspaceGitStatus(true, "org", 7L, Instant.now(), "authorized");
        when(courseGitConfigPort.findByCourseId(null)).thenReturn(Optional.of(
                new GitCourseConfig(GitProviderType.GITHUB, "org", "https://api.github.com")));
        when(provider.checkStatus(any())).thenReturn(status);

        assertThat(service.gitStatus(null, "professor-1")).isEqualTo(status);
        verifyNoInteractions(teachingAccess);
    }

    @Test
    void gitStatusWithoutACourseIdIsDeniedWhenTheUnscopedCheckIsDisabled() {
        assertThatThrownBy(() -> service.gitStatus(null, "professor-1"))
                .isInstanceOf(CourseAccessDeniedException.class);
        verifyNoInteractions(teachingAccess);
        verify(provider, never()).checkStatus(any());
    }

    @Test
    void gitStatusNormalizesAnUpperCaseCourseIdBeforeConfirmingTheMembership() {
        WorkspaceGitStatus status = new WorkspaceGitStatus(true, "org", 7L, Instant.now(), "authorized");
        when(courseGitConfigPort.findByCohortId(LETTER_COHORT)).thenReturn(Optional.of(
                new GitCourseConfig(GitProviderType.GITHUB, "org", "https://api.github.com")));
        when(teachingAccess.isActiveTeacherOf("professor-1", LETTER_COHORT)).thenReturn(true);
        when(provider.checkStatus(any())).thenReturn(status);

        assertThat(service.gitStatus(LETTER_COHORT.toUpperCase(Locale.ROOT), "professor-1")).isEqualTo(status);
        verify(teachingAccess).isActiveTeacherOf("professor-1", LETTER_COHORT);
        verify(courseGitConfigPort).findByCohortId(LETTER_COHORT);
    }

    @Test
    void gitStatusDeniesAProfessorOfAnotherCourse() {
        when(teachingAccess.isActiveTeacherOf("professor-2", COHORT)).thenReturn(false);

        assertThatThrownBy(() -> service.gitStatus(COHORT, "professor-2"))
                .isInstanceOf(CourseAccessDeniedException.class);
        verify(provider, never()).checkStatus(any());
    }

    @Test
    void gitStatusDeniesALegacyCourseIdThatCannotIdentifyACohort() {
        assertThatThrownBy(() -> service.gitStatus("course-1", "professor-1"))
                .isInstanceOf(CourseAccessDeniedException.class);
        verifyNoInteractions(teachingAccess);
    }

    @Test
    void gitStatusRejectsAnUnconfiguredCohort() {
        when(teachingAccess.isActiveTeacherOf("professor-1", COHORT)).thenReturn(true);
        when(courseGitConfigPort.findByCohortId(COHORT)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.gitStatus(COHORT, "professor-1"))
                .isInstanceOf(WorkspaceNotConfiguredException.class);
    }

    @Test
    void provisionRejectsAnIncompleteIdentitySnapshot() {
        CreateWorkspaceCommand command = new CreateWorkspaceCommand("https://github.com/org/template",
                "student-1-22222222-2222-2222-2222-222222222222", "main", " ",
                AccessLevel.NONE, "course-1");

        assertThatThrownBy(() -> service.provision(courseConfig(), command))
                .isInstanceOf(WorkspaceNotConfiguredException.class)
                .hasMessageContaining("identity snapshot");
        verify(provider, never()).getOrCreateStudentRepository(any(), any());
    }

    @Test
    void provisionRejectsATamperedOwnerTemplateOrCourseEvenWithTheReservedName() {
        CreateWorkspaceCommand otherOwner = new CreateWorkspaceCommand(challenge.getRepositoryUrl(),
                "add-two-numbers-teacher-login-12345678-1", "main", "another-student",
                AccessLevel.NONE, "course-1", "practical-attempt:" + ATTEMPT_ID);
        CreateWorkspaceCommand otherTemplate = new CreateWorkspaceCommand("https://git.test/org/foreign",
                "add-two-numbers-teacher-login-12345678-1", "main", STUDENT_ID,
                AccessLevel.NONE, "course-1", "practical-attempt:" + ATTEMPT_ID);
        CreateWorkspaceCommand otherCourse = new CreateWorkspaceCommand(challenge.getRepositoryUrl(),
                "add-two-numbers-teacher-login-12345678-1", "main", STUDENT_ID,
                AccessLevel.NONE, "course-2", "practical-attempt:" + ATTEMPT_ID);

        assertThatThrownBy(() -> service.provision(courseConfig(), otherOwner))
                .isInstanceOf(WorkspaceNotConfiguredException.class);
        assertThatThrownBy(() -> service.provision(courseConfig(), otherTemplate))
                .isInstanceOf(WorkspaceNotConfiguredException.class);
        assertThatThrownBy(() -> service.provision(courseConfig(), otherCourse))
                .isInstanceOf(WorkspaceNotConfiguredException.class);
        verify(provider, never()).getOrCreateStudentRepository(any(), any());
    }

    @Test
    void provisionRejectsASharedRepositoryOrANonMainBranch() {
        CreateWorkspaceCommand shared = new CreateWorkspaceCommand("https://github.com/org/template",
                "shared-repository", "main", STUDENT_ID, AccessLevel.NONE, "course-1");
        CreateWorkspaceCommand nonMain = new CreateWorkspaceCommand("https://github.com/org/template",
                "student-1-22222222-2222-2222-2222-222222222222", "dev", STUDENT_ID,
                AccessLevel.NONE, "course-1");

        assertThatThrownBy(() -> service.provision(courseConfig(), shared))
                .isInstanceOf(WorkspaceNotConfiguredException.class);
        assertThatThrownBy(() -> service.provision(courseConfig(), nonMain))
                .isInstanceOf(WorkspaceNotConfiguredException.class);
        verify(provider, never()).getOrCreateStudentRepository(any(), any());
    }

    @Test
    void syncTemplateRejectsATestSourceWrittenOutsideTheTestsTree() {
        assertThatThrownBy(() -> service.syncTemplate("challenge-1", "professor-1",
                List.of(new WorkspaceFile("src/main/java/ar/edu/utn/LeakedTest.java", "class LeakedTest {}")),
                List.of(), "Save content", null, java.util.Map.of("refs/heads/main", "0".repeat(40), "refs/heads/tests", "0".repeat(40))))
                .isInstanceOf(MisplacedTestSourceException.class)
                .hasMessageContaining("src/test/java/ar/edu/utn/visible");
        verify(provider, never()).commitCode(any(), any(), any());
        verify(provider, never()).commitBranch(any(), any(), any());
    }

    @Test
    void syncTemplateNamesTheCsharpVisibleDirectoryInsteadOfTheTestsFolder() {
        ChallengeTypeEntity csharpType = ChallengeTypeEntity.builder()
                .profile(ProfileEntity.builder()
                        .language(LanguageEntity.builder().name("CSHARP").build()).build())
                .build();
        ReflectionTestUtils.setField(challenge, "challengeType", csharpType);

        assertThatThrownBy(() -> service.syncTemplate("challenge-1", "professor-1",
                List.of(new WorkspaceFile("tests/visible/StudentServiceTests.cs", "class StudentServiceTests {}")),
                List.of(), "Save content", null, java.util.Map.of("refs/heads/main", "0".repeat(40),
                        "refs/heads/tests", "0".repeat(40))))
                .isInstanceOf(MisplacedTestSourceException.class)
                .hasMessageContaining("visible")
                .hasMessageNotContaining("tests folder");
        verify(provider, never()).commitCode(any(), any(), any());
        verify(provider, never()).commitBranch(any(), any(), any());
    }

    @Test
    void syncTemplateDeletesLegacyPrivatePathsAlreadyOnMain() {
        properties.setEditorRoot("");
        when(provider.getFiles(any(), any(), any(), eq(true))).thenReturn(List.of(
                new WorkspaceFile("README.md", "# Add two numbers"),
                new WorkspaceFile("pom.xml", "<project/>"),
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}"),
                new WorkspaceFile("src/test/java/ar/edu/utn/hidden/Legacy.java", "class Legacy {}")));
        when(provider.getRepositoryFiles(any(), any(), eq("tests"))).thenReturn(List.of(
                new WorkspaceFile("tests/grading.yml", "suite: sumas"),
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java", "class HiddenTest {}")));
        when(provider.commitBranch(any(), any(), any()))
                .thenReturn(new CommitResult(TESTS_COMMIT_SHA, "tests", Instant.now()));
        when(provider.commitCode(any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));
        when(provider.getRepositoryFiles(any(), any(), eq(COMMIT_SHA))).thenReturn(List.of());

        service.syncTemplate("challenge-1", "professor-1", completeTemplateContent(), List.of(), "Save content", null, java.util.Map.of("refs/heads/main", "0".repeat(40), "refs/heads/tests", "0".repeat(40)));

        ArgumentCaptor<CommitCommand> mainCommand = ArgumentCaptor.forClass(CommitCommand.class);
        verify(provider).commitCode(any(), any(), mainCommand.capture());
        assertThat(mainCommand.getValue().deletedPaths())
                .contains("src/test/java/ar/edu/utn/hidden/Legacy.java");
    }

    @Test
    void getTemplateFilesRemapsLegacyPrivateTestsOnTheLegacyLayout() {
        properties.setEditorRoot("");
        when(provider.getFiles(any(), any(), eq("main"), eq(true))).thenReturn(List.of(
                new WorkspaceFile("template/consigna.md", "# Add two numbers"),
                new WorkspaceFile("template/starter/Main.java", "class Main {}")));
        when(provider.getRepositoryFiles(any(), any(), eq("tests"))).thenReturn(List.of(
                new WorkspaceFile("grading.yml", "suite: sumas"),
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java", "class HiddenTest {}")));

        List<WorkspaceFile> files = service.getTemplateFiles("challenge-1", "professor-1", "main");

        assertThat(files).extracting(WorkspaceFile::path).containsExactlyInAnyOrder(
                "template/consigna.md", "template/starter/Main.java",
                "template/tests/grading.yml", "template/tests/private/HiddenTest.java");
    }

    @Test
    void syncTemplateRoutesABareGradingFileToTheTestsBranchRoot() {
        properties.setEditorRoot("");
        when(provider.getFiles(any(), any(), eq("main"), eq(true))).thenReturn(List.of(
                new WorkspaceFile("README.md", "# Add two numbers"),
                new WorkspaceFile("pom.xml", "<project/>"),
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}")));
        when(provider.getRepositoryFiles(any(), any(), eq("tests"))).thenReturn(List.of(
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java", "class HiddenTest {}")));
        when(provider.commitBranch(any(), any(), any()))
                .thenReturn(new CommitResult(TESTS_COMMIT_SHA, "tests", Instant.now()));
        when(provider.commitCode(any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));
        when(provider.getRepositoryFiles(any(), any(), eq(COMMIT_SHA))).thenReturn(List.of());

        service.syncTemplate("challenge-1", "professor-1", List.of(
                new WorkspaceFile("README.md", "# Add two numbers"),
                new WorkspaceFile("pom.xml", "<project/>"),
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}"),
                new WorkspaceFile("grading.yml", "suite: sumas"),
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java", "class HiddenTest {}")),
                List.of(), "Save content", null, java.util.Map.of("refs/heads/main", "0".repeat(40), "refs/heads/tests", "0".repeat(40)));

        ArgumentCaptor<CommitCommand> hiddenCommand = ArgumentCaptor.forClass(CommitCommand.class);
        verify(provider).commitBranch(any(), any(), hiddenCommand.capture());
        assertThat(hiddenCommand.getValue().files()).extracting(WorkspaceFile::path)
                .contains("tests/grading.yml", "tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java");
    }

    @Test
    void syncTemplateDerivesTheLegacyStatementWithABlankEditorRoot() {
        properties.setEditorRoot(null);
        List<WorkspaceFile> files = List.of(
                new WorkspaceFile("template/starter/Main.java", "class Main {}"),
                new WorkspaceFile("template/tests/public/PublicTest.java", "class PublicTest {}"));
        when(provider.getFiles(any(), any(), eq("main"), eq(true))).thenReturn(files);
        when(provider.getRepositoryFiles(any(), any(), eq("tests"))).thenReturn(List.of(
                new WorkspaceFile("tests/grading.yml", "suite: sumas"),
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java", "class HiddenTest {}")));
        when(provider.commitCode(any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));
        when(provider.commitBranch(any(), any(), any()))
                .thenReturn(new CommitResult(TESTS_COMMIT_SHA, "tests", Instant.now()));
        when(provider.getRepositoryFiles(any(), any(), eq(COMMIT_SHA))).thenReturn(List.of());

        service.syncTemplate("challenge-1", "professor-1", files, List.of(), "Save content", null, java.util.Map.of("refs/heads/main", "0".repeat(40), "refs/heads/tests", "0".repeat(40)));

        ArgumentCaptor<CommitCommand> mainCommand = ArgumentCaptor.forClass(CommitCommand.class);
        verify(provider).commitCode(any(), any(), mainCommand.capture());
        assertThat(mainCommand.getValue().files()).extracting(WorkspaceFile::path)
                .contains("template/consigna.md");
    }

    @Test
    void commitDerivedStatementReturnsTheCurrentVersionForANonLegacyTemplate() {
        challenge.recordVersionCommitSha(COMMIT_SHA);
        when(provider.getFiles(any(), any(), eq("main"), eq(true)))
                .thenReturn(List.of(new WorkspaceFile("README.md", "# Add two numbers")));

        CommitResult result = service.commitDerivedStatement(challenge, "professor-1", "# New statement");

        assertThat(result.commitSha()).isEqualTo(COMMIT_SHA);
        assertThat(result.branch()).isEqualTo("main");
        verify(provider, never()).commitCode(any(), any(), any());
        verify(provider, never()).commitBranch(any(), any(), any());
    }

    @Test
    void syncTemplateCertifiesTheMainCommitOfAnSqlChallengeLikeAnyOther() {
        // An SQL challenge is inline, but its main template is versioned and certified like the rest.
        org.springframework.test.util.ReflectionTestUtils.setField(challenge, "challengeType",
                ChallengeTypeEntity.builder().id("sql-sql-query-v1").build());
        when(provider.commitBranch(any(), any(), any()))
                .thenReturn(new CommitResult(TESTS_COMMIT_SHA, "tests", Instant.now()));
        when(provider.commitCode(any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));
        when(provider.getRepositoryFiles(any(), any(), eq(COMMIT_SHA))).thenReturn(List.of(
                new WorkspaceFile("README.md", "# Query the table"),
                new WorkspaceFile("solution.sql", "-- write your query here")));
        List<WorkspaceFile> content = List.of(
                new WorkspaceFile("README.md", "# Query the table"),
                new WorkspaceFile("solution.sql", "-- write your query here"),
                new WorkspaceFile("tests/answer-key.yml", """
                        schema_version: 1
                        type: SQL_QUERY
                        kind: QUERY
                        source: solution.sql
                        schema: "CREATE TABLE t (a INT)"
                        datasets:
                          - { id: visible, seed: "INSERT INTO t VALUES (1)" }
                        reference: "SELECT a FROM t"
                        """));

        service.syncTemplate("challenge-1", "professor-1", content, List.of(), "Save content", null, ABSENT_REFS);

        assertThat(challenge.getVersionCommitSha()).isEqualTo(COMMIT_SHA);
        assertThat(challenge.getSanitizedTemplateCommitSha()).isEqualTo(COMMIT_SHA);
    }

    @Test
    void aMainCommitOfAnSqlChallengeThatCarriesTheAnswerKeyIsNeverCertifiedSoItNeverReachesAStudentRepository() {
        when(provider.getRepositoryFiles(any(), any(), eq(COMMIT_SHA))).thenReturn(List.of(
                new WorkspaceFile("README.md", "# Query the table"),
                new WorkspaceFile("solution.sql", "-- write your query here"),
                new WorkspaceFile("tests/answer-key.yml", "reference: SELECT 1")));
        challenge.recordVersionCommitSha(COMMIT_SHA);

        service.certifyFinalizedMainVersion("challenge-1", COMMIT_SHA);

        verify(challengeRepository, never()).certifySanitizedTemplateCommitSha(any(), any());
    }
    @Test
    void aLegacyStatementEditCertifiesTheImmutableCommittedMain() {
        String previousMain = "b".repeat(40);
        challenge.recordVersionCommitSha(previousMain);
        when(provider.getFiles(any(), any(), eq("main"), eq(true))).thenReturn(List.of(
                new WorkspaceFile("template/consigna.md", "# Old statement")));
        when(provider.commitCode(any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));
        when(provider.getRepositoryFiles(any(), any(), eq(COMMIT_SHA))).thenReturn(List.of(
                new WorkspaceFile("template/consigna.md", "# New statement"),
                new WorkspaceFile("template/starter/Main.java", "class Main {}")));
        when(challengeRepository.recordStatementVersion("challenge-1", COMMIT_SHA))
                .thenAnswer(invocation -> {
                    challenge.recordVersionCommitSha(COMMIT_SHA);
                    return 1;
                });

        service.commitDerivedStatement(challenge, "professor-1", "# New statement");

        verify(challengeRepository).recordStatementVersion("challenge-1", COMMIT_SHA);
        verify(provider).getRepositoryFiles(any(), any(), eq(COMMIT_SHA));
        verify(challengeRepository).certifySanitizedTemplateCommitSha("challenge-1", COMMIT_SHA);
    }

    @Test
    void aLegacyStatementEditNeverCertifiesAProtectedReadback() {
        challenge.recordVersionCommitSha("c".repeat(40));
        when(provider.getFiles(any(), any(), eq("main"), eq(true))).thenReturn(List.of(
                new WorkspaceFile("template/consigna.md", "# Old statement")));
        when(provider.commitCode(any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));
        when(provider.getRepositoryFiles(any(), any(), eq(COMMIT_SHA))).thenReturn(List.of(
                new WorkspaceFile("template/consigna.md", "# New statement"),
                new WorkspaceFile("tests/grading.yml", "suite: sumas")));
        when(challengeRepository.recordStatementVersion("challenge-1", COMMIT_SHA))
                .thenAnswer(invocation -> {
                    challenge.recordVersionCommitSha(COMMIT_SHA);
                    return 1;
                });

        service.commitDerivedStatement(challenge, "professor-1", "# New statement");

        verify(challengeRepository, never()).certifySanitizedTemplateCommitSha(any(), any());
    }

    @Test
    void aTruncatedTemplateReadbackIsNeverCertified() {
        challenge.recordVersionCommitSha(COMMIT_SHA);
        when(provider.getRepositoryFiles(any(), any(), eq(COMMIT_SHA)))
                .thenThrow(new ChallengeTemplateNotReadyException(
                        "The repository tree listing is truncated and cannot be read completely"));

        assertThatThrownBy(() -> service.verifySanitizedTemplateMain(courseConfig(),
                "https://git.test/org/challenge-1-template", COMMIT_SHA))
                .isInstanceOf(ChallengeTemplateNotReadyException.class);

        service.certifyFinalizedMainVersion("challenge-1", COMMIT_SHA);

        verify(challengeRepository, never()).certifySanitizedTemplateCommitSha(any(), any());
    }

    @Test
    void syncRejectsAnUnknownAttempt() {
        when(attemptRepository.findByIdWithChallenge("missing")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.sync("missing", STUDENT_ID,
                List.of(new WorkspaceFile("Main.java", "code"))))
                .isInstanceOf(AttemptNotFoundException.class);
        verify(provider, never()).commitCode(any(), any(), any());
    }

    @Test
    void syncFailsWhenTheAttemptVanishesBeforeTheNewHeadIsRecorded() {
        when(provider.commitCode(any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));
        when(attemptRepository.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.sync(ATTEMPT_ID, STUDENT_ID,
                List.of(new WorkspaceFile("Main.java", "code"))))
                .isInstanceOf(AttemptNotFoundException.class);
    }

    private GitCourseConfig courseConfig() {
        return new GitCourseConfig(GitProviderType.GITHUB, "org", "https://api.github.com");
    }

    @Test
    void javascriptLocalTestsReadAuthoritativeVisibleFilesAndHiddenBranchWithoutSolutionFiles() {
        org.springframework.test.util.ReflectionTestUtils.setField(service, "toolchains", new ToolchainRegistry(List.of(
                new JavaToolchainModule(), new ar.edu.utn.frc.tup.p4.engine.toolchain.JavaScriptToolchainModule())));
        when(provider.getFiles(any(), any(), eq("main"), eq(true))).thenReturn(List.of(
                new WorkspaceFile("visible/index.test.js", "visible"), new WorkspaceFile("package.json", "{}"),
                new WorkspaceFile("src/index.js", "solution")));
        when(provider.getRepositoryFiles(any(), any(), eq("tests"))).thenReturn(List.of(
                new WorkspaceFile("tests/hidden/index.spec.js", "hidden")));
        assertThat(service.getLocalTemplateTestFiles("challenge-1",
                ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage.JAVASCRIPT)).extracting(WorkspaceFile::path)
                .containsExactly("visible/index.test.js", "tests/hidden/index.spec.js");
    }

    // suite_to_component: derived from where the hidden tests live, for a challenge with a composition.

    private static final String SELECTED_EVALUATION = """
            {"composition_version":2,"selected_components":["api-a","web-ui"],"components":[]}
            """;

    private static final String GRADING_TWO_SUITES = """
            # Written by the professor
            schemaVersion: 1
            profile: java21-junit
            suites:
              - id: a-basic
                name: A   # keep me
                points: 60
                select: { classes: ["ej4.ABasic"] }
                scoring: proportional
              - id: ui-smoke
                name: UI
                points: 40
                select:
                  classes: [hidden/smoke.test.js]
                scoring: proportional
            """;

    private static final String DERIVED_MAP = "suite_to_component:\n  a-basic: api-a\n  ui-smoke: web-ui\n";

    private static final WorkspaceFile API_TEST = new WorkspaceFile(
            "tests/components/api-a/src/test/java/ej4/ABasic.java", "package ej4; class ABasic {}");

    private static final WorkspaceFile WEB_TEST = new WorkspaceFile(
            "tests/components/web-ui/hidden/smoke.test.js", "test('x', () => {});");

    private static final WorkspaceFile SELECTION = new WorkspaceFile("tests/composition-evaluation.json",
            SELECTED_EVALUATION);

    private static List<WorkspaceFile> composedMain() {
        return List.of(new WorkspaceFile("README.md", "# Add two numbers"),
                new WorkspaceFile("pom.xml", "<project/>"),
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}"));
    }

    private static WorkspaceFile grading(String content) {
        return new WorkspaceFile("tests/grading.yml", content);
    }

    private static java.util.Map<String, String> bothRefs() {
        return java.util.Map.of("refs/heads/main", "0".repeat(40), "refs/heads/tests", "0".repeat(40));
    }

    private void committedTestsBranch(WorkspaceFile... files) {
        when(provider.getFiles(any(), any(), eq("main"), eq(true))).thenReturn(composedMain());
        when(provider.getRepositoryFiles(any(), any(), eq("tests"))).thenReturn(List.of(files));
        when(provider.commitCode(any(), any(), any())).thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));
        when(provider.commitBranch(any(), any(), any())).thenReturn(new CommitResult(COMMIT_SHA, "tests", Instant.now()));
    }

    private void save(WorkspaceFile... files) {
        List<WorkspaceFile> all = new java.util.ArrayList<>(composedMain());
        all.addAll(List.of(files));
        service.syncTemplate("challenge-1", "professor-1", all, List.of(), "Save content", null, bothRefs());
    }

    private CommitCommand testsCommit() {
        ArgumentCaptor<CommitCommand> command = ArgumentCaptor.forClass(CommitCommand.class);
        verify(provider).commitBranch(any(), any(), command.capture());
        return command.getValue();
    }

    private static String gradingOf(CommitCommand command) {
        return command.files().stream().filter(file -> "tests/grading.yml".equals(file.path()))
                .map(WorkspaceFile::content).findFirst().orElseThrow();
    }

    @Test
    void aChallengeWhoseHiddenTestsLiveOnlyInComponentFoldersIsComplete() {
        committedTestsBranch(SELECTION, grading(GRADING_TWO_SUITES + DERIVED_MAP), API_TEST, WEB_TEST);

        save();

        verify(provider).commitCode(any(), any(), any());
        verify(provider, never()).commitBranch(any(), any(), any());
    }

    @Test
    void aSaveDerivesTheMapAndKeepsTheRestOfTheGradingFileByteForByte() {
        committedTestsBranch(SELECTION, API_TEST, WEB_TEST, grading("schemaVersion: 1\n"));

        save(grading(GRADING_TWO_SUITES));

        assertThat(gradingOf(testsCommit())).isEqualTo(GRADING_TWO_SUITES + DERIVED_MAP);
    }

    @Test
    void aSaveThatTouchesOnlyPublicFilesCommitsTheMissingMapWithoutTheEditorSendingTheTestsRef() {
        committedTestsBranch(SELECTION, API_TEST, WEB_TEST, grading(GRADING_TWO_SUITES));

        service.syncTemplate("challenge-1", "professor-1", composedMain(), List.of(), "Save content", null,
                java.util.Map.of("refs/heads/main", "0".repeat(40)));

        CommitCommand command = testsCommit();
        assertThat(command.files()).extracting(WorkspaceFile::path).containsExactly("tests/grading.yml");
        assertThat(gradingOf(command)).isEqualTo(GRADING_TWO_SUITES + DERIVED_MAP);
    }

    @Test
    void aRepeatedOperationIdOfAFinishedSaveAnswersTheStoredResultWithoutWritingAgain() {
        Instant committedAt = Instant.parse("2026-11-10T12:00:00Z");
        when(writeCoordinator.replay(eq("challenge-1"), eq("op-1"), any())).thenReturn(Optional.of(
                new ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateOperationResult(
                        "hash", COMMIT_SHA, committedAt)));

        CommitResult result = service.syncTemplate("challenge-1", "professor-1", completeTemplateContent(),
                List.of(), "Save content", "op-1", ABSENT_REFS);

        assertThat(result).isEqualTo(new CommitResult(COMMIT_SHA, "main", committedAt));
        verify(writeCoordinator, never()).acquire(any(), any(), any());
        verify(provider, never()).commitCode(any(), any(), any());
        verify(provider, never()).prepareCommit(any(), any(), any(), any());
        verify(provider, never()).getFiles(any(), any(), any(), anyBoolean());
    }

    @Test
    void aFirstSaveStillAnswersTheCommitAndRecordsWhatItAnsweredForLaterReplays() {
        List<WorkspaceFile> files = refactoringTemplateContent();
        Instant committedAt = Instant.parse("2026-11-10T12:00:00Z");
        when(provider.getFiles(any(), any(), eq("main"), eq(true))).thenReturn(files);
        when(provider.getRepositoryFiles(any(), any(), eq("tests"))).thenReturn(List.of(
                new WorkspaceFile("tests/grading.yml", "suite: refactoring"),
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/RefactoringTest.java",
                        "class RefactoringTest {}"),
                new WorkspaceFile("tests/refactoring.yml", REFACTORING_POLICY)));
        when(provider.commitCode(any(), any(), any())).thenReturn(new CommitResult(COMMIT_SHA, "main", committedAt));
        when(provider.getRepositoryFiles(any(), any(), eq(COMMIT_SHA)))
                .thenReturn(publicRefactoringTemplateContent(files));

        CommitResult result = service.syncTemplate("challenge-1", "professor-1", files, List.of(), "Save content",
                "op-2", ABSENT_REFS);

        assertThat(result).isEqualTo(new CommitResult(COMMIT_SHA, "main", committedAt));
        ArgumentCaptor<ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteCompletion> completion =
                ArgumentCaptor.forClass(
                        ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteCompletion.class);
        verify(writeCoordinator).complete(any(), completion.capture());
        assertThat(completion.getValue().result().commitSha()).isEqualTo(COMMIT_SHA);
        assertThat(completion.getValue().result().committedAt()).isEqualTo(committedAt);
        assertThat(completion.getValue().result().payloadHash()).isEqualTo(WorkspaceService.templatePayloadHash(
                files, List.of(), "Save content", ABSENT_REFS));
    }

    @Test
    void thePayloadDigestIgnoresOrderAndChangesWithAnyPartOfTheRequest() {
        List<WorkspaceFile> files = composedMain();
        List<WorkspaceFile> reversed = files.reversed();
        String base = WorkspaceService.templatePayloadHash(files, List.of("a", "b"), "msg", ABSENT_REFS);

        assertThat(WorkspaceService.templatePayloadHash(reversed, List.of("b", "a"), "msg", ABSENT_REFS))
                .isEqualTo(base);
        assertThat(WorkspaceService.templatePayloadHash(files, List.of("a", "b"), "other", ABSENT_REFS))
                .isNotEqualTo(base);
        assertThat(WorkspaceService.templatePayloadHash(files, List.of("a"), "msg", ABSENT_REFS)).isNotEqualTo(base);
        List<WorkspaceFile> edited = new java.util.ArrayList<>(files);
        edited.set(0, new WorkspaceFile(files.get(0).path(), "changed"));
        assertThat(WorkspaceService.templatePayloadHash(edited, List.of("a", "b"), "msg", ABSENT_REFS))
                .isNotEqualTo(base);
    }

    @Test
    void aPreparedSaveWritesOnlyTheFilesThatChangedAgainstTheObservedMain() {
        String testsSha = "b".repeat(40);
        String mainSha = "a".repeat(40);
        List<WorkspaceFile> sent = new java.util.ArrayList<>(composedMain());
        sent.set(2, new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main { int changed; }"));
        when(provider.supportsPreparedRefUpdate()).thenReturn(true);
        when(refReader.readBranchRefs(any())).thenReturn(new ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning
                .TemplateRefMap(java.util.Map.of("refs/heads/main", mainSha, "refs/heads/tests", testsSha)));
        when(provider.getFiles(any(), any(), eq(mainSha), eq(true))).thenReturn(composedMain());
        when(provider.getRepositoryFiles(any(), any(), eq(testsSha))).thenReturn(List.of(SELECTION, API_TEST,
                WEB_TEST, grading(GRADING_TWO_SUITES)));
        when(provider.prepareCommit(any(), any(), any(), any())).thenReturn(
                new ar.edu.utn.frc.tup.p4.workspace.domain.PreparedCommit(COMMIT_SHA, mainSha));
        when(provider.updateRefCas(any(), any(), any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));
        when(provider.getRepositoryFiles(any(), any(), eq(COMMIT_SHA))).thenReturn(sent);

        service.syncTemplate("challenge-1", "professor-1", sent, List.of(), "Save content", null,
                java.util.Map.of("refs/heads/main", mainSha));

        ArgumentCaptor<CommitCommand> command = ArgumentCaptor.forClass(CommitCommand.class);
        verify(provider).prepareCommit(any(), any(), eq("main"), command.capture());
        assertThat(command.getValue().files()).extracting(WorkspaceFile::path)
                .containsExactly("src/main/java/ar/edu/utn/Main.java");
    }

    @Test
    void aSaveOnAChallengeStillProvisioningAnswersNotReadyBeforeAnyWrite() {
        org.springframework.test.util.ReflectionTestUtils.setField(challenge, "provisioningStatus",
                ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus.PROVISIONING);

        assertThatThrownBy(() -> service.syncTemplate("challenge-1", "professor-1", completeTemplateContent(),
                List.of(), "Save content", "op-3", ABSENT_REFS))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.workspace.domain.exception.ChallengeProvisioningException.class);

        verify(writeCoordinator, never()).acquire(any(), any(), any());
        verify(professorIdentityProvider, never()).professorIdentityFor(any(), any());
        verify(provider, never()).prepareCommit(any(), any(), any(), any());
    }

    @Test
    void aFinishedSaveStillAnswersItsStoredResultWhileTheChallengeIsProvisioning() {
        org.springframework.test.util.ReflectionTestUtils.setField(challenge, "provisioningStatus",
                ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus.PROVISIONING);
        Instant committedAt = Instant.parse("2026-11-10T12:00:00Z");
        when(writeCoordinator.replay(eq("challenge-1"), eq("op-1"), any())).thenReturn(Optional.of(
                new ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateOperationResult(
                        "hash", COMMIT_SHA, committedAt)));

        CommitResult result = service.syncTemplate("challenge-1", "professor-1", completeTemplateContent(),
                List.of(), "Save content", "op-1", ABSENT_REFS);

        assertThat(result.commitSha()).isEqualTo(COMMIT_SHA);
    }

    @Test
    void aSaveThatFailsAfterTheUpstreamStartedRecordsTheRequestWithoutAnAnsweredCommit() {
        String mainSha = "a".repeat(40);
        List<WorkspaceFile> sent = new java.util.ArrayList<>(composedMain());
        sent.set(2, new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main { int changed; }"));
        when(provider.supportsPreparedRefUpdate()).thenReturn(true);
        when(refReader.readBranchRefs(any())).thenReturn(new ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning
                .TemplateRefMap(java.util.Map.of("refs/heads/main", mainSha, "refs/heads/tests", "b".repeat(40))));
        when(provider.getRepositoryFiles(any(), any(), eq("b".repeat(40)))).thenReturn(List.of(SELECTION, API_TEST,
                WEB_TEST, grading(GRADING_TWO_SUITES)));
        when(provider.getFiles(any(), any(), eq(mainSha), eq(true))).thenReturn(composedMain());
        when(provider.prepareCommit(any(), any(), any(), any())).thenReturn(
                new ar.edu.utn.frc.tup.p4.workspace.domain.PreparedCommit(COMMIT_SHA, mainSha));
        when(provider.updateRefCas(any(), any(), any(), any(), any())).thenThrow(new IllegalStateException("boom"));

        assertThatThrownBy(() -> service.syncTemplate("challenge-1", "professor-1", sent, List.of(), "Save content",
                "op-4", java.util.Map.of("refs/heads/main", mainSha, "refs/heads/tests", "b".repeat(40))))
                .isInstanceOf(IllegalStateException.class);

        ArgumentCaptor<ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteCompletion> completion =
                ArgumentCaptor.forClass(
                        ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteCompletion.class);
        verify(writeCoordinator).complete(any(), completion.capture());
        assertThat(completion.getValue().result().commitSha()).isNull();
        assertThat(completion.getValue().result().payloadHash()).isEqualTo(WorkspaceService.templatePayloadHash(
                sent, List.of(), "Save content",
                java.util.Map.of("refs/heads/main", mainSha, "refs/heads/tests", "b".repeat(40))));
    }

    @Test
    void aSaveWhoseFilesAreAllUnchangedButDeletesAFileStillSendsTheDeletion() {
        String mainSha = "a".repeat(40);
        List<WorkspaceFile> before = new java.util.ArrayList<>(composedMain());
        before.add(new WorkspaceFile("docs/old.md", "old"));
        when(provider.supportsPreparedRefUpdate()).thenReturn(true);
        when(refReader.readBranchRefs(any())).thenReturn(new ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning
                .TemplateRefMap(java.util.Map.of("refs/heads/main", mainSha, "refs/heads/tests", "b".repeat(40))));
        when(provider.getRepositoryFiles(any(), any(), eq("b".repeat(40)))).thenReturn(List.of(SELECTION, API_TEST,
                WEB_TEST, grading(GRADING_TWO_SUITES)));
        when(provider.getFiles(any(), any(), eq(mainSha), eq(true))).thenReturn(before);
        when(provider.prepareCommit(any(), any(), any(), any())).thenReturn(
                new ar.edu.utn.frc.tup.p4.workspace.domain.PreparedCommit(COMMIT_SHA, mainSha));
        when(provider.updateRefCas(any(), any(), any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));
        when(provider.getRepositoryFiles(any(), any(), eq(COMMIT_SHA))).thenReturn(composedMain());

        service.syncTemplate("challenge-1", "professor-1", composedMain(), List.of("docs/old.md"), "Save content",
                null, java.util.Map.of("refs/heads/main", mainSha, "refs/heads/tests", "b".repeat(40)));

        ArgumentCaptor<CommitCommand> command = ArgumentCaptor.forClass(CommitCommand.class);
        verify(provider).prepareCommit(any(), any(), eq("main"), command.capture());
        assertThat(command.getValue().files()).isEmpty();
        assertThat(command.getValue().deletedPaths()).containsExactly("docs/old.md");
    }

    @Test
    void aSaveAgainstALegacyTestsBranchRewritesEveryHiddenFileEvenIfItsContentIsUnchanged() {
        String mainSha = "a".repeat(40);
        String legacySha = "b".repeat(40);
        List<WorkspaceFile> sent = new java.util.ArrayList<>(composedMain());
        sent.set(2, new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main { int changed; }"));
        sent.addAll(List.of(SELECTION, API_TEST, WEB_TEST, grading(GRADING_TWO_SUITES)));
        when(provider.supportsPreparedRefUpdate()).thenReturn(true);
        when(refReader.readBranchRefs(any())).thenReturn(new ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning
                .TemplateRefMap(java.util.Map.of("refs/heads/main", mainSha, "refs/heads/test", legacySha)));
        when(provider.getFiles(any(), any(), eq(mainSha), eq(true))).thenReturn(composedMain());
        when(provider.getRepositoryFiles(any(), any(), eq(legacySha))).thenReturn(List.of(SELECTION, API_TEST,
                WEB_TEST, grading(GRADING_TWO_SUITES)));
        when(provider.prepareCommit(any(), any(), any(), any())).thenReturn(
                new ar.edu.utn.frc.tup.p4.workspace.domain.PreparedCommit(COMMIT_SHA, mainSha));
        when(provider.updateRefCas(any(), any(), any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));
        when(provider.getRepositoryFiles(any(), any(), eq(COMMIT_SHA))).thenReturn(sent.subList(0, 3));

        service.syncTemplate("challenge-1", "professor-1", sent, List.of(), "Save content", null,
                java.util.Map.of("refs/heads/main", mainSha, "refs/heads/tests", "0".repeat(40)));

        ArgumentCaptor<CommitCommand> command = ArgumentCaptor.forClass(CommitCommand.class);
        verify(provider, org.mockito.Mockito.atLeastOnce()).prepareCommit(any(), any(), any(), command.capture());
        CommitCommand hidden = command.getAllValues().stream().filter(c -> "tests".equals(c.branch()))
                .findFirst().orElseThrow();
        assertThat(hidden.files()).extracting(WorkspaceFile::path)
                .contains(API_TEST.path(), WEB_TEST.path(), SELECTION.path());
    }

    @Test
    void anAttemptThatStartsBeforeThePostSaveCertificationCertifiesTheCurrentVersionOnDemand() {
        challenge.recordVersionCommitSha(COMMIT_SHA);
        when(challengeRepository.findById("challenge-1")).thenReturn(Optional.of(challenge));
        when(provider.getRepositoryFiles(any(), any(), eq(COMMIT_SHA))).thenReturn(List.of(
                new WorkspaceFile("template/consigna.md", "# New statement"),
                new WorkspaceFile("template/starter/Main.java", "class Main {}")));
        when(challengeRepository.certifySanitizedTemplateCommitSha("challenge-1", COMMIT_SHA))
                .thenAnswer(invocation -> {
                    challenge.certifySanitizedTemplateCommitSha(COMMIT_SHA);
                    return 1;
                });

        assertThat(service.certifyCurrentVersionOnDemand("challenge-1")).isTrue();

        verify(challengeRepository).certifySanitizedTemplateCommitSha("challenge-1", COMMIT_SHA);
    }

    @Test
    void theOnDemandCertificationReportsFalseWhenTheReadbackFailsSoTheAttemptIsRefusedAsBefore() {
        challenge.recordVersionCommitSha(COMMIT_SHA);
        when(challengeRepository.findById("challenge-1")).thenReturn(Optional.of(challenge));
        when(provider.getRepositoryFiles(any(), any(), eq(COMMIT_SHA))).thenThrow(
                new ChallengeTemplateNotReadyException("The repository tree listing is truncated"));

        assertThat(service.certifyCurrentVersionOnDemand("challenge-1")).isFalse();

        verify(challengeRepository, never()).certifySanitizedTemplateCommitSha(any(), any());
    }

    @Test
    void anAlreadyCertifiedVersionIsNotReadBackByTheOnDemandCertification() {
        challenge.recordVersionCommitSha(COMMIT_SHA);
        challenge.certifySanitizedTemplateCommitSha(COMMIT_SHA);
        when(challengeRepository.findById("challenge-1")).thenReturn(Optional.of(challenge));

        assertThat(service.certifyCurrentVersionOnDemand("challenge-1")).isTrue();

        verify(provider, never()).getRepositoryFiles(any(), any(), any());
    }

    @Test
    void theDerivedMapMovesTheTestsRefFromTheObservedCommitWhenTheEditorSentOnlyMain() {
        String mainSha = "a".repeat(40);
        String testsSha = "b".repeat(40);
        when(provider.supportsPreparedRefUpdate()).thenReturn(true);
        when(refReader.readBranchRefs(any())).thenReturn(new ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning
                .TemplateRefMap(java.util.Map.of("refs/heads/main", mainSha, "refs/heads/tests", testsSha)));
        when(provider.getFiles(any(), any(), eq(mainSha), eq(true))).thenReturn(composedMain());
        when(provider.getRepositoryFiles(any(), any(), eq(testsSha))).thenReturn(List.of(SELECTION, API_TEST, WEB_TEST,
                grading(GRADING_TWO_SUITES)));
        when(provider.prepareCommit(any(), any(), any(), any())).thenReturn(
                new ar.edu.utn.frc.tup.p4.workspace.domain.PreparedCommit(COMMIT_SHA, testsSha));
        when(provider.updateRefCas(any(), any(), any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, "tests", Instant.now()));
        when(provider.getRepositoryFiles(any(), any(), eq(COMMIT_SHA))).thenReturn(composedMain());

        service.syncTemplate("challenge-1", "professor-1", composedMain(), List.of(), "Save content", null,
                java.util.Map.of("refs/heads/main", mainSha));

        ArgumentCaptor<CommitCommand> command = ArgumentCaptor.forClass(CommitCommand.class);
        verify(provider).prepareCommit(any(), any(), eq("tests"), command.capture());
        assertThat(gradingOf(command.getValue())).isEqualTo(GRADING_TWO_SUITES + DERIVED_MAP);
        verify(provider).updateRefCas(any(), any(), eq("tests"), eq(testsSha), eq(COMMIT_SHA));
    }

    @Test
    void anAlreadyCorrectMapWrittenInAnotherOrderDoesNotChangeTheBytesOrCreateATestsCommit() {
        String reordered = GRADING_TWO_SUITES + "suite_to_component: { ui-smoke: web-ui, a-basic: api-a } # ok\n";
        committedTestsBranch(SELECTION, API_TEST, WEB_TEST, grading(reordered));

        save();

        verify(provider, never()).commitBranch(any(), any(), any());
    }

    @Test
    void anUnchangedHiddenSaveKeepsTheBytesTheEditorSent() {
        String mapped = GRADING_TWO_SUITES + DERIVED_MAP;
        committedTestsBranch(SELECTION, API_TEST, WEB_TEST, grading(mapped));

        save(grading(mapped));

        assertThat(gradingOf(testsCommit())).isEqualTo(mapped);
    }

    @Test
    void aWrongMapIsReplacedInPlaceLeavingWhatFollowsItUntouched() {
        String before = "schemaVersion: 1\nsuite_to_component:\n  a-basic: web-ui\n  # stale\n  ui-smoke: api-a\n\n"
                + "# after the map\nprofile: java21-junit\nsuites:\n  - id: a-basic\n    points: 60\n"
                + "    select: { classes: [ej4.ABasic] }\n  - id: ui-smoke\n    points: 40\n"
                + "    select: { classes: [hidden/smoke.test.js] }\n";
        committedTestsBranch(SELECTION, API_TEST, WEB_TEST, grading(before));

        save();

        assertThat(gradingOf(testsCommit())).isEqualTo(before.replace(
                "suite_to_component:\n  a-basic: web-ui\n  # stale\n  ui-smoke: api-a\n", DERIVED_MAP));
    }

    @Test
    void aChallengeWithoutSelectedComponentsSavesExactlyWhatItSentAndNeedsNoMap() {
        committedTestsBranch(new WorkspaceFile("tests/composition-evaluation.json", "{\"composition_version\":2}"),
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java", "class HiddenTest {}"),
                API_TEST, WEB_TEST, grading("rules: {}"));

        save(grading(GRADING_TWO_SUITES));

        assertThat(testsCommit().files()).containsExactly(grading(GRADING_TWO_SUITES));
    }

    @Test
    void aSaveWithoutAnyCompositionSavesExactlyWhatItSent() {
        committedTestsBranch(new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java",
                "class HiddenTest {}"), API_TEST, WEB_TEST, grading("rules: {}"));

        save();
        verify(provider, never()).commitBranch(any(), any(), any());

        save(grading(GRADING_TWO_SUITES));
        assertThat(testsCommit().files()).containsExactly(grading(GRADING_TWO_SUITES));
    }

    @Test
    void aDotNetClassIsFoundByItsNamespaceBecauseThePathDoesNotTellIt() {
        String yaml = "schemaVersion: 1\nprofile: dotnet-mstest\nsuites:\n  - id: back\n    points: 100\n"
                + "    select: { classes: [Exercise.Hidden.AdditionTests] }\n";
        committedTestsBranch(SELECTION, grading(yaml), new WorkspaceFile("tests/components/api-a/anything/File.cs",
                "// namespace Wrong.One;\nnamespace Exercise.Hidden;\npublic class AdditionTests { }\n"),
                new WorkspaceFile("tests/components/web-ui/hidden/Other.cs",
                        "namespace Other { public class AdditionTests { } }"));

        save();

        assertThat(gradingOf(testsCommit())).isEqualTo(yaml + "suite_to_component:\n  back: api-a\n");
    }

    @Test
    void aSuiteThatSelectsMethodsBelongsToTheFolderOfItsClass() {
        String yaml = "schemaVersion: 1\nsuites:\n  - id: back\n    points: 100\n"
                + "    select: { classes: [ej4.ABasic], methods: [adds, subtracts] }\n";
        committedTestsBranch(SELECTION, grading(yaml), API_TEST, WEB_TEST);

        save();

        assertThat(gradingOf(testsCommit())).isEqualTo(yaml + "suite_to_component:\n  back: api-a\n");
    }

    @Test
    void aSuiteWithClassesInTwoComponentsIsRefusedNamingTheSuiteAndBothFolders() {
        String mixed = "schemaVersion: 1\nsuites:\n  - id: mixed-suite\n    points: 100\n"
                + "    select: { classes: [ej4.ABasic, hidden/smoke.test.js] }\n";
        committedTestsBranch(SELECTION, grading(mixed), API_TEST, WEB_TEST);

        assertThatThrownBy(() -> save()).hasMessageContaining("mixed-suite")
                .hasMessageContaining("tests/components/api-a/").hasMessageContaining("tests/components/web-ui/");

        verify(provider, never()).commitBranch(any(), any(), any());
        verify(provider, never()).commitCode(any(), any(), any());
    }

    @Test
    void aSuiteOutsideEveryFolderIsRefusedWhenAnotherSuiteResolves() {
        String partial = "schemaVersion: 1\nsuites:\n  - id: a-basic\n    points: 60\n"
                + "    select: { classes: [ej4.ABasic] }\n  - id: lost-suite\n    points: 40\n"
                + "    select: { classes: [ej4.Nowhere] }\n";
        committedTestsBranch(SELECTION, grading(partial), API_TEST, WEB_TEST);

        assertThatThrownBy(() -> save()).hasMessageContaining("lost-suite")
                .hasMessageContaining("tests/components/");

        verify(provider, never()).commitBranch(any(), any(), any());
    }

    @Test
    void aChallengeOnTheOldLayoutIsLeftUntouchedWhenNoSuiteResolves() {
        committedTestsBranch(SELECTION, new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java",
                "class HiddenTest {}"), grading(GRADING_TWO_SUITES));

        save();

        verify(provider).commitCode(any(), any(), any());
        verify(provider, never()).commitBranch(any(), any(), any());
    }

    @Test
    void aSuiteInASupportComponentIsRefusedWithASpecificMessage() {
        String onSupport = "schemaVersion: 1\nsuites:\n  - id: support-suite\n    points: 100\n"
                + "    select: { classes: [db.Seed] }\n";
        committedTestsBranch(SELECTION, grading(onSupport), API_TEST, new WorkspaceFile(
                "tests/components/db/db/Seed.java", "package db; class Seed {}"));

        assertThatThrownBy(() -> save()).hasMessageContaining("support-suite")
                .hasMessageContaining("tests/components/db/").hasMessageContaining("not selected");

        verify(provider, never()).commitBranch(any(), any(), any());
    }

    @Test
    void aPushMustCarryTheCorrectMapBecauseItCannotBeRewritten() {
        List<WorkspaceFile> main = composedMain();

        assertThat(service.missingContentOf(challenge, main, List.of(SELECTION, API_TEST, WEB_TEST,
                grading(GRADING_TWO_SUITES + DERIVED_MAP)))).isEmpty();
        assertThat(service.missingContentOf(challenge, main, List.of(SELECTION, API_TEST, WEB_TEST,
                grading(GRADING_TWO_SUITES)))).singleElement().asString()
                .contains("suite_to_component").contains("a-basic: api-a").contains("ui-smoke: web-ui");
        assertThat(service.missingContentOf(challenge, main, List.of(SELECTION, API_TEST, WEB_TEST,
                grading(GRADING_TWO_SUITES + "suite_to_component:\n  a-basic: web-ui\n  ui-smoke: api-a\n"))))
                .singleElement().asString().contains("a-basic: api-a").contains("ui-smoke: web-ui");
    }

    @Test
    void aPushWithAMixedSuiteIsRefusedWithTheSameMessageAsASave() {
        String mixed = "schemaVersion: 1\nsuites:\n  - id: mixed-suite\n    points: 100\n"
                + "    select: { classes: [ej4.ABasic, hidden/smoke.test.js] }\n";

        assertThat(service.missingContentOf(challenge, composedMain(), List.of(SELECTION, API_TEST, WEB_TEST,
                grading(mixed)))).singleElement().asString().contains("mixed-suite")
                .contains("tests/components/api-a/").contains("tests/components/web-ui/");
    }

    @Test
    void aPushOnTheOldLayoutIsAcceptedWithoutAMap() {
        assertThat(service.missingContentOf(challenge, composedMain(), List.of(SELECTION, new WorkspaceFile(
                "tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java", "class HiddenTest {}"),
                grading(GRADING_TWO_SUITES)))).isEmpty();
    }

    // A component added to a composition is created with its starter hidden test.

    private static final String WEB_UI_COMPONENT = "{\"id\":\"web-ui\",\"technology_id\":\"javascript\","
            + "\"runtime_ref\":\"javascript\",\"function\":\"FRONTEND\",\"mode\":\"BROWSER_DEV_SERVER\","
            + "\"root\":\"web-ui\",\"tasks\":[{\"id\":\"run\",\"kind\":\"RUN\"}],\"depends_on\":[],\"tests\":[]}";

    private static final String JAVA_API_COMPONENT = "{\"id\":\"api\",\"technology_id\":\"java\","
            + "\"runtime_ref\":\"java\",\"function\":\"BACKEND\",\"mode\":\"CONSOLE\",\"root\":\"components/api\","
            + "\"tasks\":[{\"id\":\"run\",\"kind\":\"RUN\"},{\"id\":\"test\",\"kind\":\"TEST\"}],\"depends_on\":[],"
            + "\"tests\":[]}";

    private static final String CSHARP_API_COMPONENT = "{\"id\":\"api\",\"technology_id\":\"csharp\","
            + "\"runtime_ref\":\"csharp\",\"function\":\"BACKEND\",\"mode\":\"HTTP_SERVICE\","
            + "\"root\":\"components/api\","
            + "\"tasks\":[{\"id\":\"run\",\"kind\":\"RUN\"},{\"id\":\"test\",\"kind\":\"TEST\"}],\"depends_on\":[],"
            + "\"tests\":[]}";

    private static final String JAVA_API_COMPONENT_WITH_A_VISIBLE_TEST = "{\"id\":\"api\",\"technology_id\":\"java\","
            + "\"runtime_ref\":\"java\",\"function\":\"BACKEND\",\"mode\":\"CONSOLE\",\"root\":\"components/api\","
            + "\"tasks\":[{\"id\":\"run\",\"kind\":\"RUN\"},{\"id\":\"test\",\"kind\":\"TEST\"}],\"depends_on\":[],"
            + "\"tests\":[{\"id\":\"visible\",\"task\":\"test\","
            + "\"path\":\"components/api/src/test/java/ar/edu/utn/hidden/ApiStarterTest.java\"}]}";

    private static final String API_STARTER_PATH =
            "tests/components/api/src/test/java/ar/edu/utn/hidden/ApiStarterTest.java";

    private static final String API_STARTER = """
            package ar.edu.utn.hidden;

            import static org.junit.jupiter.api.Assertions.assertTrue;

            import org.junit.jupiter.api.Test;

            class ApiStarterTest {

                @Test
                void theProjectRunsItsTests() {
                    assertTrue(true);
                }
            }
            """;

    private static final WorkspaceFile API_SELECTED = new WorkspaceFile("tests/composition-evaluation.json",
            "{\"composition_version\":2,\"selected_components\":[\"api\",\"web-ui\"],\"components\":[]}");

    private static final String STARTER_SUITE = """
            schemaVersion: 1
            profile: java21-junit
            suites:
              - id: api-starter
                points: 10
                select: { classes: [ar.edu.utn.hidden.ApiStarterTest] }
                scoring: proportional
            """;

    private static String composition(String... components) {
        return "{\"composition_version\":2,\"catalog_version\":1,\"components\":["
                + String.join(",", components) + "]}";
    }

    private void committedComposedMain(String before, WorkspaceFile... testsBranch) {
        List<WorkspaceFile> main = new java.util.ArrayList<>(composedMain());
        main.add(new WorkspaceFile(CompositionDocument.PATH, before));
        when(provider.getFiles(any(), any(), eq("main"), eq(true))).thenReturn(main);
        when(provider.getRepositoryFiles(any(), any(), eq("tests"))).thenReturn(List.of(testsBranch));
        when(provider.commitCode(any(), any(), any())).thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));
        when(provider.commitBranch(any(), any(), any())).thenReturn(new CommitResult(COMMIT_SHA, "tests", Instant.now()));
    }

    private void saveComposed(String after, WorkspaceFile... files) {
        List<WorkspaceFile> all = new java.util.ArrayList<>(composedMain());
        all.add(new WorkspaceFile(CompositionDocument.PATH, after));
        all.addAll(List.of(files));
        service.syncTemplate("challenge-1", "professor-1", all, List.of(), "Save content", null, bothRefs());
    }

    /**
     * The starter the add-component preview proposed reaches the tests branch as the draft carries it, and the save
     * still derives the map entry of its suite from the folders.
     */
    @Test
    void aStarterTheDraftCarriesIsCommittedAsItIsAndItsSuiteBelongsToItsComponent() {
        committedComposedMain(composition(WEB_UI_COMPONENT), API_SELECTED, WEB_TEST);

        saveComposed(composition(WEB_UI_COMPONENT, JAVA_API_COMPONENT), grading(STARTER_SUITE),
                new WorkspaceFile(API_STARTER_PATH, API_STARTER));

        CommitCommand command = testsCommit();
        assertThat(command.files()).filteredOn(file -> API_STARTER_PATH.equals(file.path()))
                .singleElement().extracting(WorkspaceFile::content).isEqualTo(API_STARTER);
        assertThat(command.files()).filteredOn(file -> EvaluationDocument.PATH.equals(file.path())).isEmpty();
        assertThat(gradingOf(command)).isEqualTo(STARTER_SUITE + "suite_to_component:\n  api-starter: api\n");
    }

    @Test
    void aComponentAddedByASaveWithoutItsStarterGetsNoneFromTheSave() {
        committedComposedMain(composition(WEB_UI_COMPONENT), API_SELECTED, WEB_TEST, grading("rules: {}"));

        saveComposed(composition(WEB_UI_COMPONENT, JAVA_API_COMPONENT));

        verify(provider).commitCode(any(), any(), any());
        verify(provider, never()).commitBranch(any(), any(), any());
    }

    @Test
    void aSaveThatAddsNoComponentNeitherRepeatsTheStarterNorCreatesATestsCommit() {
        committedComposedMain(composition(WEB_UI_COMPONENT, JAVA_API_COMPONENT), API_SELECTED, WEB_TEST,
                new WorkspaceFile(API_STARTER_PATH, API_STARTER), grading("rules: {}"));

        saveComposed(composition(WEB_UI_COMPONENT, JAVA_API_COMPONENT));

        verify(provider).commitCode(any(), any(), any());
        verify(provider, never()).commitBranch(any(), any(), any());
    }

    @Test
    void aComponentWhoseVisibleTestOccupiesTheStarterPathGetsNoStarter() {
        committedComposedMain(composition(WEB_UI_COMPONENT), API_SELECTED, WEB_TEST, grading("rules: {}"));

        saveComposed(composition(WEB_UI_COMPONENT, JAVA_API_COMPONENT_WITH_A_VISIBLE_TEST));

        verify(provider, never()).commitBranch(any(), any(), any());
    }

    @Test
    void anAddedCSharpServiceGetsNeitherStarterNorProjectFromTheSave() {
        committedComposedMain(composition(WEB_UI_COMPONENT), API_SELECTED, WEB_TEST, grading("rules: {}"));

        saveComposed(composition(WEB_UI_COMPONENT, CSHARP_API_COMPONENT));

        verify(provider, never()).commitBranch(any(), any(), any());
    }

    @Test
    void aComponentNoRunnerGradesKeepsTheWarningPath() {
        String angular = "{\"id\":\"api\",\"technology_id\":\"angular\",\"runtime_ref\":\"angular\","
                + "\"function\":\"FRONTEND\",\"mode\":\"BROWSER_DEV_SERVER\",\"root\":\"components/api\","
                + "\"tasks\":[{\"id\":\"run\",\"kind\":\"RUN\"}],\"depends_on\":[],\"tests\":[]}";
        committedComposedMain(composition(WEB_UI_COMPONENT), API_SELECTED, WEB_TEST, grading("rules: {}"));

        saveComposed(composition(WEB_UI_COMPONENT, angular));

        verify(provider, never()).commitBranch(any(), any(), any());
    }

    @Test
    void anAddedJavaScriptComponentGetsNoVitestStarterFromTheSave() {
        String javaScript = "{\"id\":\"api\",\"technology_id\":\"javascript\",\"runtime_ref\":\"javascript\","
                + "\"function\":\"BACKEND\",\"mode\":\"CONSOLE\",\"root\":\"components/api\","
                + "\"tasks\":[{\"id\":\"run\",\"kind\":\"RUN\"},{\"id\":\"test\",\"kind\":\"TEST\"}],"
                + "\"depends_on\":[],\"tests\":[]}";
        committedComposedMain(composition(WEB_UI_COMPONENT), API_SELECTED, WEB_TEST, grading("rules: {}"));

        saveComposed(composition(WEB_UI_COMPONENT, javaScript));

        verify(provider, never()).commitBranch(any(), any(), any());
    }
    private static final String MOVED_SELECTION = "{\"composition_version\":2,\"selected_components\":[\"api\"],"
            + "\"components\":[]}";

    private static String movedComponent(String technology, String function) {
        return "{\"id\":\"api\",\"technology_id\":\"" + technology + "\",\"runtime_ref\":\"" + technology
                + "\",\"function\":\"" + function + "\",\"mode\":\"CONSOLE\",\"root\":\"components/api\","
                + "\"tasks\":[{\"id\":\"run\",\"kind\":\"RUN\"},{\"id\":\"test\",\"kind\":\"TEST\"}],"
                + "\"depends_on\":[],\"tests\":[]}";
    }

    private void saveMovedProject(String language, String composition, WorkspaceFile... files) {
        ReflectionTestUtils.setField(challenge, "challengeType", ChallengeTypeEntity.builder().profile(
                ProfileEntity.builder().language(LanguageEntity.builder().name(language).build()).build()).build());
        when(provider.commitCode(any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, "main", Instant.now()));
        when(provider.commitBranch(any(), any(), any()))
                .thenReturn(new CommitResult(COMMIT_SHA, "tests", Instant.now()));
        List<WorkspaceFile> all = new java.util.ArrayList<>(List.of(
                new WorkspaceFile(CompositionDocument.PATH, composition),
                new WorkspaceFile("tests/composition-evaluation.json", MOVED_SELECTION), grading("rules: {}")));
        all.addAll(List.of(files));
        service.syncTemplate("challenge-1", "professor-1", all, List.of(), "Save content", null, bothRefs());
    }

    @Test
    void syncTemplateAcceptsAStacklessJavaProjectMovedOutOfTheRepositoryRoot() {
        saveMovedProject("JAVA", composition(movedComponent("java", "BACKEND"), WEB_UI_COMPONENT),
                new WorkspaceFile("components/api/README.md", "text written in the editor"),
                new WorkspaceFile("components/api/pom.xml", "<project/>"),
                new WorkspaceFile("components/api/src/main/java/ar/edu/utn/Main.java", "class Main {}"),
                new WorkspaceFile("components/api/src/test/java/ar/edu/utn/visible/MainTest.java",
                        "class MainTest {}"),
                new WorkspaceFile("tests/components/api/src/test/java/ar/edu/utn/hidden/HiddenTest.java",
                        "class HiddenTest {}"));

        verify(provider).commitCode(any(), any(), any());
    }

    @Test
    void syncTemplateAcceptsAStandaloneJavaScriptProjectMovedOutOfTheRepositoryRoot() {
        service = new WorkspaceService(providerFactory, courseGitConfigPort, new WorkspaceAttemptGuard(properties),
                properties, new WorkspaceRetryPolicy(2, millis -> { }, () -> 0L), attemptRepository,
                challengeRepository, eventPublisher, transactionTemplate, teachingAccess, challengeAccess,
                new ToolchainRegistry(List.of(new JavaToolchainModule(), new CSharpToolchainModule(),
                        new ar.edu.utn.frc.tup.p4.engine.toolchain.JavaScriptToolchainModule())),
                writeCoordinator, refReader, previewGuard, professorIdentityProvider);
        service.setOrganizationGitRepositoryConfigPort(organizationGitRepositoryConfigPort);
        saveMovedProject("JAVASCRIPT", composition(movedComponent("javascript", "BACKEND"), WEB_UI_COMPONENT),
                new WorkspaceFile("components/api/README.md", "text written in the editor"),
                new WorkspaceFile("components/api/package.json", "{}"),
                new WorkspaceFile("components/api/src/index.js", "export const x = 1;"),
                new WorkspaceFile("components/api/visible/index.test.js", "test('x', () => {});"),
                new WorkspaceFile("tests/components/api/hidden/index.test.js", "test('x', () => {});"));

        verify(provider).commitCode(any(), any(), any());
    }

    @Test
    void syncTemplateAcceptsACSharpProjectMovedOutOfTheRepositoryRoot() {
        saveMovedProject("CSHARP", composition(movedComponent("csharp", "BACKEND"), WEB_UI_COMPONENT),
                new WorkspaceFile("components/api/README.md", "text written in the editor"),
                new WorkspaceFile("components/api/src/Exercise/Exercise.csproj", "<Project/>"),
                new WorkspaceFile("components/api/src/Exercise/Solution.cs", "class Solution {}"),
                new WorkspaceFile("components/api/global.json", "{}"),
                new WorkspaceFile("components/api/NuGet.Config", "<configuration/>"),
                new WorkspaceFile("components/api/src/Exercise/packages.lock.json", "{}"),
                new WorkspaceFile("components/api/visible/VisibleTests.csproj", "<Project/>"),
                new WorkspaceFile("components/api/visible/packages.lock.json", "{}"),
                new WorkspaceFile("tests/components/api/hidden/HiddenTests.csproj", "<Project/>"),
                new WorkspaceFile("tests/components/api/hidden/packages.lock.json", "{}"),
                new WorkspaceFile("tests/components/api/hidden/StudentTests.cs", "class StudentTests {}"));

        verify(provider).commitCode(any(), any(), any());
    }

    @Test
    void syncTemplateStillResolvesTheEditorRootWithoutACompositionAndRefusesAMissingDescriptor() {
        assertThatThrownBy(() -> service.syncTemplate("challenge-1", "professor-1", List.of(
                new WorkspaceFile("README.md", "text written in the editor"),
                new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}"),
                new WorkspaceFile("tests/grading.yml", "suite: sumas"),
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java", "class HiddenTest {}")),
                List.of(), "Save content", null, bothRefs()))
                .isInstanceOf(IncompleteChallengeContentException.class)
                .hasMessageContaining("pom.xml")
                .hasMessageNotContaining("components/api");
    }

    private static String componentJson(String id, String technology, String function, String root) {
        return "{\"id\":\"" + id + "\",\"technology_id\":\"" + technology + "\",\"runtime_ref\":\"" + technology
                + "\",\"function\":\"" + function + "\",\"mode\":\"CONSOLE\",\"root\":\"" + root + "\","
                + "\"tasks\":[{\"id\":\"run\",\"kind\":\"RUN\"},{\"id\":\"test\",\"kind\":\"TEST\"}],"
                + "\"depends_on\":[],\"tests\":[]}";
    }

    private void asAnAngularCsharpChallenge() {
        asAFrontendCsharpChallenge(FrontendKind.ANGULAR);
    }

    private void asAFrontendCsharpChallenge(FrontendKind frontendKind) {
        ChallengeTypeEntity type = ChallengeTypeEntity.builder()
                .frontendKind(frontendKind)
                .profile(ProfileEntity.builder()
                        .language(LanguageEntity.builder().name("CSHARP").build()).build())
                .build();
        ReflectionTestUtils.setField(challenge, "challengeType", type);
        ReflectionTestUtils.setField(challenge, "stackId", "aspnet-core-efcore-sqlite");
    }

    private static List<WorkspaceFile> productionDraftWith(WorkspaceFile... extra) {
        String composition = composition(componentJson("api", "csharp", "BACKEND", "components/api"),
                componentJson("web", "javascript", "FRONTEND", "frontend"),
                componentJson("csharp-backend", "csharp", "BACKEND", "components/csharp-backend"));
        List<WorkspaceFile> files = new java.util.ArrayList<>(List.of(
                new WorkspaceFile(CompositionDocument.PATH, composition),
                new WorkspaceFile("components/csharp-backend/README.md", "text written in the editor"),
                new WorkspaceFile("components/csharp-backend/visible/StudentServiceTests.cs",
                        "class StudentServiceTests {}")));
        files.addAll(List.of(extra));
        return files;
    }

    private static final String MISPLACED_CSHARP_TEST = "components/csharp-backend/src/StudentServiceTests.cs";

    @Test
    void saveRefusalsOfReportsTheMisplacedTestSourceTheSaveWouldRefuse() {
        asAnAngularCsharpChallenge();
        List<WorkspaceFile> draft = productionDraftWith(
                new WorkspaceFile(MISPLACED_CSHARP_TEST, "class StudentServiceTests {}"));

        List<SaveRefusal> refusals = service.saveRefusalsOf(challenge, draft, null);

        assertThat(refusals).hasSize(1);
        assertThat(refusals.get(0).code()).isEqualTo(PracticalErrorCode.PRACTICAL_TEST_SOURCE_MISPLACED);
        assertThat(refusals.get(0).wireCode()).isEqualTo("PRACTICAL_TEST_SOURCE_MISPLACED");
        assertThat(refusals.get(0).message()).contains(MISPLACED_CSHARP_TEST);
        assertThatThrownBy(() -> service.syncTemplate("challenge-1", "professor-1", draft, List.of(),
                "Save content", null, bothRefs()))
                .isInstanceOf(MisplacedTestSourceException.class)
                .hasMessage(refusals.get(0).message());
        verify(provider, never()).commitCode(any(), any(), any());
    }

    @Test
    void saveRefusalsOfIsEmptyForADraftTheSaveAccepts() {
        asAnAngularCsharpChallenge();

        assertThat(service.saveRefusalsOf(challenge, productionDraftWith(), List.of())).isEmpty();
        verify(provider, never()).commitCode(any(), any(), any());
        verify(provider, never()).commitBranch(any(), any(), any());
    }

    @ParameterizedTest
    @EnumSource(value = FrontendKind.class, names = {"ANGULAR", "JAVASCRIPT"})
    void saveRefusalsOfAcceptsAComponentStarterUnderTestsComponentsOnAChallengeWithAFrontend(FrontendKind kind) {
        asAFrontendCsharpChallenge(kind);
        List<WorkspaceFile> draft = productionDraftWith(
                new WorkspaceFile("tests/components/typescript-frontend/tests/hidden/typescript-frontend-starter.test.ts",
                        "test content"),
                new WorkspaceFile("tests/components/javascript-backend/hidden/javascript-backend-starter.test.js",
                        "test content"));

        assertThat(service.saveRefusalsOf(challenge, draft, null)).isEmpty();
    }

    @Test
    void saveRefusalsOfReportsADeletionOutsideTheEditorRoot() {
        List<SaveRefusal> refusals = service.saveRefusalsOf(challenge, List.of(), List.of("../outside.txt"));

        assertThat(refusals).extracting(SaveRefusal::code)
                .containsExactly(PracticalErrorCode.PRACTICAL_WORKSPACE_PATH_INVALID);
        assertThat(refusals.get(0).wireCode()).isEqualTo("PRACTICAL_WORKSPACE_PATH_INVALID");
        assertThat(refusals.get(0).message()).contains("../outside.txt");
    }
}
