package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.AttemptCreateRequest;
import ar.edu.utn.frc.tup.p4.dtos.AttemptExecutionResponse;
import ar.edu.utn.frc.tup.p4.dtos.AttemptResponse;
import ar.edu.utn.frc.tup.p4.dtos.EvaluationRequest;
import ar.edu.utn.frc.tup.p4.dtos.EvaluationResponse;
import ar.edu.utn.frc.tup.p4.dtos.PracticalChallengeRequest;
import ar.edu.utn.frc.tup.p4.dtos.PracticalChallengeResponse;
import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.engine.EngineResultStatus;
import ar.edu.utn.frc.tup.p4.enginestub.EngineStubDataResolver;
import ar.edu.utn.frc.tup.p4.enginestub.StubChallengeEngineClient;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.Difficulty;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.events.kafka.EventPublisher;
import ar.edu.utn.frc.tup.p4.events.kafka.PlatformEventBusProperties;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.sandbox.FileContent;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.application.port.BaseTemplateResolver;
import ar.edu.utn.frc.tup.p4.workspace.application.port.CourseGitConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.application.port.OrganizationGitRepositoryConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.application.port.ResolvedBaseTemplate;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitResult;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.OrganizationGitRepositoryConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceRepository;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.GitProviderFactory;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.users.StudentIdentityProviderConfiguration;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop")
@Import({ar.edu.utn.frc.tup.p4.workspace.support.InlineProvisioningConfiguration.class, ar.edu.utn.frc.tup.p4.services.ChallengeLanguagePolicy.class, PracticalChallengeService.class, ar.edu.utn.frc.tup.p4.services.ChallengeCompositionAvailability.class, PracticalChallengeCatalog.class, AttemptService.class, ChallengePoolDrawService.class,
        ar.edu.utn.frc.tup.p4.services.AttemptReadAccessPolicy.class,
        AttemptTemplateBindingService.class,
        AttemptExecutionService.class, StubChallengeEngineClient.class, EngineStubDataResolver.class,
        WorkspaceService.class, ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceAttemptGuard.class,
        ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry.class,
        ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule.class,
        ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceRetryPolicy.class,
        ar.edu.utn.frc.tup.p4.assessment.access.application.TeachingCourseAccessPolicy.class, ar.edu.utn.frc.tup.p4.services.ChallengeAccessPolicy.class, ar.edu.utn.frc.tup.p4.services.RequestTeachingMemberships.class,
        WorkspaceGitProperties.class, EventPublisher.class, PlatformEventBusProperties.class,
        StudentIdentityProviderConfiguration.class})
class AttemptExecutionServiceTest {

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    private ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineService bugFixBaselines;

    @MockitoBean
    private ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewSaveGuard bugFixPreviewSaveGuard;

    @MockitoBean
    private ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteCoordinator templateWriteCoordinator;

    @MockitoBean
    private ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefReader templateRefReader;

    @MockitoBean
    private EvaluationRubricService rubrics;

    @MockitoBean
    private ar.edu.utn.frc.tup.p4.events.kafka.PlatformEventOutboxService platformEventOutbox;

    @MockitoBean
    private OrganizationGitRepositoryConfigPort organizationGitRepositoryConfigPort;

    @MockitoBean
    private ar.edu.utn.frc.tup.p4.services.RepositoryNamingService namingService;

    @MockitoBean
    private ar.edu.utn.frc.tup.p4.workspace.application.port.ProfessorIdentityProvider professorIdentityProvider;

    private static final String TEMPLATE_REPOSITORY_URL = "https://git.test/org/challenge-template";
    private static final String STUDENT_REPOSITORY_URL = "https://git.test/org/student-repository";
    private static final String CERTIFIED_TEMPLATE_SHA = "certified-main-sha";
    private static final UUID TEST_ORGANIZATION_ID = UUID.fromString("7e570000-0000-4000-8000-000000000001");
    private static final List<WorkspaceFile> CERTIFIED_MAIN_FILES = List.of(
            new WorkspaceFile("template/starter/Main.java", "class Main {}"),
            new WorkspaceFile("template/consigna.md", "Read two numbers and print their sum."));
    private static final List<WorkspaceFile> CERTIFIED_TEST_FILES = List.of(
            new WorkspaceFile("tests/public/MainTest.java", "class MainTest {}"));

    @Autowired
    private PracticalChallengeService challengeService;

    @Autowired
    private AttemptService attemptService;

    @Autowired
    private AttemptExecutionService executionService;

    @Autowired
    private AttemptJpaRepository attemptRepository;

    @MockitoBean
    private EvaluationService evaluationService;

    @MockitoBean
    private PartialCorrectionRedispatcher partialRedispatcher;

    @MockitoBean
    private GitProviderFactory providerFactory;

    @MockitoBean
    private CourseGitConfigPort courseGitConfigPort;

    @MockitoBean
    private BaseTemplateResolver baseTemplateResolver;

    @Autowired
    private WorkspaceService workspaceService;

    @MockitoBean
    private ar.edu.utn.frc.tup.p4.motor.MotorAuthoringVerificationPort motorAuthoringVerifier;

    @MockitoBean
    private ar.edu.utn.frc.tup.p4.motor.MotorAuthoringContextPort motorAuthoringContext;

    @MockitoBean
    private ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort teachingMembership;

    @MockitoBean
    private OrganizationAccess organizationAccess;

    @MockitoBean
    private PoolVariantEvaluationConfigCopier poolVariantEvaluationConfigCopier;

    @BeforeEach
    void stubsTheWorkspaceSeams() {
        when(organizationAccess.organizationForNewChallenge()).thenReturn(TEST_ORGANIZATION_ID);
        when(professorIdentityProvider.professorIdentityFor(any())).thenReturn(
                new ar.edu.utn.frc.tup.p4.workspace.domain.ProfessorIdentity(
                        "teacher-login", "teacher@example.edu"));
        when(professorIdentityProvider.professorIdentityFor(any(), any())).thenReturn(
                new ar.edu.utn.frc.tup.p4.workspace.domain.ProfessorIdentity(
                        "teacher-login", "teacher@example.edu"));
        when(namingService.reserveTemplateName(any(), any(), any()))
                .thenReturn("add-two-numbers-teacher-login");
        when(namingService.reserveAttemptName(any(), any(), any(), any()))
                .thenAnswer(invocation -> new ar.edu.utn.frc.tup.p4.workspace.domain.AttemptRepositoryName(
                        "add-two-numbers-teacher-login-" + invocation.getArgument(3) + "-1", 1));
        when(templateRefReader.readBranchRefs(any())).thenReturn(
                ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefMap.empty());
        when(templateWriteCoordinator.acquire(any(), any(), any())).thenAnswer(invocation ->
                new ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteLease(
                        UUID.randomUUID(), invocation.getArgument(0), invocation.getArgument(1),
                        "token", Instant.now().plusSeconds(300)));
        when(templateWriteCoordinator.renew(any())).thenAnswer(invocation -> invocation.getArgument(0));
        GitProviderPort provider = mock(GitProviderPort.class);
        when(provider.resolveRef(any(), any(), any())).thenAnswer(invocation ->
                new ar.edu.utn.frc.tup.p4.workspace.domain.ResolvedGitRef(
                        "main".equals(invocation.getArgument(2)) ? "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
                                : invocation.getArgument(2), "fixture-tree"));
        when(providerFactory.getProvider(any())).thenReturn(provider);
        when(provider.createTemplateRepository(any(GitCourseConfig.class), any()))
                .thenReturn(new WorkspaceRepository("template-1", TEMPLATE_REPOSITORY_URL, "main", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"));
        when(provider.verifyTemplateSnapshot(any(), any(), any(), any())).thenAnswer(invocation ->
                new ar.edu.utn.frc.tup.p4.workspace.domain.VerifiedTemplateSnapshot(
                        invocation.getArgument(3), invocation.getArgument(3), "fixture-tree"));
        when(provider.commitCode(any(), any(), any())).thenAnswer(invocation -> {
            CommitCommand command = invocation.getArgument(2, CommitCommand.class);
            String sha = command.branch().equals("main") ? CERTIFIED_TEMPLATE_SHA : "tests-sha";
            return new CommitResult(sha, command.branch(), Instant.now());
        });
        when(provider.getRepositoryFiles(any(), any(), eq(CERTIFIED_TEMPLATE_SHA))).thenReturn(CERTIFIED_MAIN_FILES);
        when(provider.getRepositoryFiles(any(), any(), eq("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa")))
                .thenReturn(List.of(new WorkspaceFile("README.md", "Public template scaffold")));
        when(provider.getRepositoryFiles(any(), any(), eq("tests-sha"))).thenReturn(CERTIFIED_TEST_FILES);
        when(provider.getFiles(any(), any(), eq("main"), eq(true))).thenReturn(CERTIFIED_MAIN_FILES);
        when(provider.getFiles(any(), any(), eq("test"), eq(true))).thenReturn(CERTIFIED_TEST_FILES);
        when(provider.getFiles(any(), any(), any(), eq(true))).thenReturn(List.of());
        org.mockito.Mockito.doNothing().when(provider).ensureBranch(any(), any(), any(), any());
        when(courseGitConfigPort.findByCourseId(any())).thenReturn(Optional.of(
                new GitCourseConfig(GitProviderType.GITHUB, "org", "https://api.github.com")));
        when(courseGitConfigPort.findByCohortId(any(), any())).thenReturn(Optional.of(
                new GitCourseConfig(GitProviderType.GITHUB, "org", "https://api.github.com")));
        when(courseGitConfigPort.findByCohortId(any())).thenReturn(Optional.of(
                new GitCourseConfig(GitProviderType.GITHUB, "org", "https://api.github.com")));
        when(baseTemplateResolver.resolve(any(), any(), any(), any(), any(), any()))
                .thenAnswer(invocation -> new ResolvedBaseTemplate(
                        invocation.getArgument(0), invocation.getArgument(1)));
        when(baseTemplateResolver.resolve(any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            String repository = invocation.getArgument(0);
            String commit = invocation.getArgument(1);
            if (STUDENT_REPOSITORY_URL.equals(repository)) {
                return new ResolvedBaseTemplate(TEMPLATE_REPOSITORY_URL, CERTIFIED_TEMPLATE_SHA);
            }
            return new ResolvedBaseTemplate(repository, commit);
        });
        when(organizationGitRepositoryConfigPort.resolve(any())).thenReturn(new OrganizationGitRepositoryConfig(
                GitProviderType.LOCAL, "org", URI.create("local://global"), 1L));
        when(provider.createTemplateRepository(any(OrganizationGitRepositoryConfig.class), any()))
                .thenReturn(new WorkspaceRepository("template-1", TEMPLATE_REPOSITORY_URL, "main",
                        "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"));
        when(provider.getOrCreateStudentRepository(any(), any()))
                .thenReturn(new WorkspaceRepository("student-1", STUDENT_REPOSITORY_URL, "main", "certified-main-sha"));
        when(provider.getOrCreateStudentRepository(any(), any(), any(), any()))
                .thenReturn(new WorkspaceRepository("student-1", STUDENT_REPOSITORY_URL, "main", "certified-main-sha"));
        when(provider.verifyTemplateSnapshot(any(), any(), any(), any(), any())).thenAnswer(invocation ->
                new ar.edu.utn.frc.tup.p4.workspace.domain.VerifiedTemplateSnapshot(
                        invocation.getArgument(4), invocation.getArgument(4), "fixture-tree"));
    }

    @Test
    void delegatesToTheEvaluationEngineUsingTheGivenSubmissionDatetime() {
        String attemptId = startAnAttempt();
        List<FileContent> solutionFiles = List.of(
                FileContent.builder().path("Solution.java").content("solution code").build());
        Instant submissionDatetime = Instant.parse("2026-09-17T12:00:00Z");
        when(evaluationService.evaluate(any(EvaluationRequest.class), eq("student-1"), eq(true)))
                .thenReturn(EvaluationResponse.builder().status(EngineResultStatus.PARTIAL_PENDING).build());

        AttemptExecutionResponse response = executionService.execute(attemptId, solutionFiles, submissionDatetime);

        assertEquals(attemptId, response.getAttemptId());
        assertEquals(EngineResultStatus.PARTIAL_PENDING, response.getStatus());
        assertEquals(submissionDatetime, response.getSubmissionDatetime());

        ArgumentCaptor<EvaluationRequest> captor = ArgumentCaptor.forClass(EvaluationRequest.class);
        verify(evaluationService).evaluate(captor.capture(), eq("student-1"), eq(true));
        EvaluationRequest sent = captor.getValue();
        assertEquals(attemptId, sent.getSubmissionId());
        assertEquals(ProgrammingLanguage.JAVA, sent.getLanguage());
        assertNull(sent.getProfileId());
        assertEquals(1, sent.getFiles().size());
        assertEquals("Solution.java", sent.getFiles().get(0).getPath());
    }

    @Test
    void passesTheEvaluationProfileOfTheChallengeToTheEvaluation() {
        String attemptId = startAnAttempt();
        attemptRepository.findById(attemptId).orElseThrow().getPracticalChallenge().assignEvaluationProfile("advanced");
        attemptRepository.flush();
        when(evaluationService.evaluate(any(EvaluationRequest.class), eq("student-1"), eq(true)))
                .thenReturn(EvaluationResponse.builder().status(EngineResultStatus.PARTIAL_PENDING).build());

        executionService.execute(attemptId,
                List.of(FileContent.builder().path("Solution.java").content("solution code").build()), Instant.now());

        ArgumentCaptor<EvaluationRequest> captor = ArgumentCaptor.forClass(EvaluationRequest.class);
        verify(evaluationService).evaluate(captor.capture(), eq("student-1"), eq(true));
        assertEquals("advanced", captor.getValue().getProfileId());
    }

    @Test
    void aStoredPartialCorrectionWithoutSandboxRunIsCompletedInPlaceInsteadOfEvaluatingAgain() {
        String attemptId = startAnAttempt();
        Instant submissionDatetime = Instant.parse("2026-09-17T12:00:00Z");
        when(partialRedispatcher.redispatch(any(EvaluationRequest.class))).thenReturn(true);

        AttemptExecutionResponse response = executionService.execute(attemptId,
                List.of(FileContent.builder().path("Solution.java").content("solution code").build()),
                submissionDatetime);

        assertEquals(EngineResultStatus.PARTIAL_PENDING, response.getStatus());
        assertEquals(submissionDatetime, response.getSubmissionDatetime());
        verifyNoInteractions(evaluationService);
    }

    @Test
    void rejectsExecutingANonexistentAttempt() {
        assertThrows(AttemptNotFoundException.class,
                () -> executionService.execute("does-not-exist", List.of(), Instant.now()));

        verifyNoInteractions(evaluationService);
    }

    private String startAnAttempt() {
        PracticalChallengeRequest challengeRequest = new PracticalChallengeRequest(
                UUID.randomUUID().toString(),
                "Add two numbers",
                "Read two numbers and print their sum.",
                Difficulty.BASIC,
                ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS,
                ProgrammingLanguage.JAVA,
                UUID.randomUUID().toString()
        );
        PracticalChallengeResponse challenge = challengeService.create(challengeRequest, "teacher-1");
        workspaceService.syncTemplate(challenge.getId(), "teacher-1", List.of(
             new WorkspaceFile("src/main/java/ar/edu/utn/Main.java", "class Main {}"),
                new WorkspaceFile("pom.xml", "<project/>"),
                new WorkspaceFile("README.md", "# Challenge"),
                new WorkspaceFile("tests/grading.yml", "grading: {}"),
                new WorkspaceFile("tests/src/test/java/ar/edu/utn/hidden/MainTest.java", "class MainTest {}")),
                List.of(), "Save content", null, java.util.Map.of(
                        "refs/heads/main", "0".repeat(40), "refs/heads/tests", "0".repeat(40)));
        AttemptResponse started = attemptService.start(
                new AttemptCreateRequest(UUID.randomUUID().toString(), challenge.getId(), "student-1", "0d4680bb-8249-4c33-b468-307b55bd0031", null),
                "student-1");
        attemptRepository.flush();
        return started.getId();
    }

}
