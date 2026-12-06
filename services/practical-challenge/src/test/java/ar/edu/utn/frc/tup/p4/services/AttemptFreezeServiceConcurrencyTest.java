package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.AttemptCreateRequest;
import ar.edu.utn.frc.tup.p4.dtos.AttemptResponse;
import ar.edu.utn.frc.tup.p4.dtos.PracticalChallengeRequest;
import ar.edu.utn.frc.tup.p4.dtos.PracticalChallengeResponse;
import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.enginestub.EngineStubDataResolver;
import ar.edu.utn.frc.tup.p4.enginestub.StubChallengeEngineClient;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.Difficulty;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.events.kafka.EventPublisher;
import ar.edu.utn.frc.tup.p4.events.kafka.PlatformEventBusProperties;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptAlreadyExecutedException;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.assessment.access.application.TeachingCourseAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceAttemptGuard;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceRetryPolicy;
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
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceRetryPolicy;
import ar.edu.utn.frc.tup.p4.assessment.access.application.TeachingCourseAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.GitProviderFactory;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.users.StudentIdentityProviderConfiguration;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Proves {@link AttemptFreezeService#freeze} is atomic under real
 * concurrency: two threads racing to freeze the same attempt against a real
 * datasource must not both succeed.
 */
@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop")
@Import({ar.edu.utn.frc.tup.p4.workspace.support.InlineProvisioningConfiguration.class, ar.edu.utn.frc.tup.p4.services.ChallengeLanguagePolicy.class, PracticalChallengeService.class, ar.edu.utn.frc.tup.p4.services.ChallengeCompositionAvailability.class,
        PracticalChallengeCatalog.class, AttemptService.class, ChallengePoolDrawService.class,
        ar.edu.utn.frc.tup.p4.services.AttemptReadAccessPolicy.class,
        AttemptTemplateBindingService.class,
        AttemptFreezeService.class, StubChallengeEngineClient.class, EngineStubDataResolver.class,
        WorkspaceGitProperties.class, WorkspaceAttemptGuard.class, WorkspaceRetryPolicy.class,
        TeachingCourseAccessPolicy.class, ar.edu.utn.frc.tup.p4.services.ChallengeAccessPolicy.class, ar.edu.utn.frc.tup.p4.services.RequestTeachingMemberships.class, WorkspaceService.class,
        ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry.class,
        ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule.class,
        EventPublisher.class, PlatformEventBusProperties.class,
        StudentIdentityProviderConfiguration.class})
class AttemptFreezeServiceConcurrencyTest {

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    private ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewSaveGuard previewGuard;

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    private ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineService bugFixBaselines;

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

    private static final long TIMEOUT_SECONDS = 10L;
    private static final String CERTIFIED_TEMPLATE_SHA = "certified-template-sha";
    private static final UUID TEST_ORGANIZATION_ID = UUID.fromString("7e570000-0000-4000-8000-000000000001");
    private static final List<WorkspaceFile> CERTIFIED_MAIN_FILES = List.of(
            new WorkspaceFile("template/starter/Main.java", "class Main {}"),
            new WorkspaceFile("template/consigna.md", "Read two numbers and print their sum."));
    private static final List<WorkspaceFile> CERTIFIED_TEST_FILES = List.of(
            new WorkspaceFile("template/tests/public/MainTest.java", "class MainTest {}"));

    @Autowired
    private PracticalChallengeService challengeService;

    @Autowired
    private AttemptService attemptService;

    @Autowired
    private AttemptFreezeService freezeService;

    @Autowired
    private AttemptJpaRepository attemptRepository;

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
    private OrganizationAccess organizationAccess;

    @MockitoBean
    private TeachingMembershipPort teachingMembership;

    @MockitoBean
    private PoolVariantEvaluationConfigCopier poolVariantEvaluationConfigCopier;

    private GitProviderPort provider;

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
        provider = mock(GitProviderPort.class);
        when(provider.resolveRef(any(), any(), any())).thenAnswer(invocation ->
                new ar.edu.utn.frc.tup.p4.workspace.domain.ResolvedGitRef(
                        "main".equals(invocation.getArgument(2)) ? "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
                                : invocation.getArgument(2), "fixture-tree"));
        when(providerFactory.getProvider(any())).thenReturn(provider);
        when(provider.createTemplateRepository(any(GitCourseConfig.class), any()))
                .thenReturn(new WorkspaceRepository("template-1", "https://git.test/org/template", "main", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"));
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
        when(organizationGitRepositoryConfigPort.resolve(any())).thenReturn(new OrganizationGitRepositoryConfig(
                GitProviderType.LOCAL, "org", URI.create("local://global"), 1L));
        when(provider.createTemplateRepository(any(OrganizationGitRepositoryConfig.class), any()))
                .thenReturn(new WorkspaceRepository("template-1", "https://git.test/org/challenge-template",
                        "main", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"));
        when(provider.getOrCreateStudentRepository(any(), any()))
                .thenReturn(new WorkspaceRepository("student-1", "https://git.test/org/student", "main",
                        "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"));
        when(provider.getOrCreateStudentRepository(any(), any(), any(), any()))
                .thenReturn(new WorkspaceRepository("student-1", "https://git.test/org/student", "main",
                        "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"));
        when(provider.verifyTemplateSnapshot(any(), any(), any(), any(), any())).thenAnswer(invocation ->
                new ar.edu.utn.frc.tup.p4.workspace.domain.VerifiedTemplateSnapshot(
                        invocation.getArgument(4), invocation.getArgument(4), "fixture-tree"));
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
        when(baseTemplateResolver.resolve(any(), any(), any(), any(), any()))
                .thenAnswer(invocation -> new ResolvedBaseTemplate(invocation.getArgument(0), CERTIFIED_TEMPLATE_SHA));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void onlyOneOfTwoConcurrentFreezesSucceeds() throws Exception {
        String attemptId = startAnAttempt();
        CyclicBarrier bothReady = new CyclicBarrier(2);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Callable<String> freezeA = raceToFreeze(attemptId, "sha-A", bothReady);
            Callable<String> freezeB = raceToFreeze(attemptId, "sha-B", bothReady);
            Future<String> resultA = pool.submit(freezeA);
            Future<String> resultB = pool.submit(freezeB);

            String outcomeA = resultA.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            String outcomeB = resultB.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);

            List<String> outcomes = List.of(outcomeA, outcomeB);
            assertThat(outcomes).containsExactlyInAnyOrder("frozen", "rejected");

            AttemptEntity persisted = attemptRepository.findById(attemptId).orElseThrow();
            assertThat(persisted.getSubmittedSha()).isIn("sha-A", "sha-B");
        } finally {
            pool.shutdownNow();
        }
    }

    private Callable<String> raceToFreeze(String attemptId, String commitSha, CyclicBarrier bothReady) {
        return () -> {
            bothReady.await(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            try {
                freezeService.freeze(attemptId, commitSha);
                return "frozen";
            } catch (AttemptAlreadyExecutedException ex) {
                return "rejected";
            }
        };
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
                new AttemptCreateRequest(UUID.randomUUID().toString(), challenge.getId(), "student-1",
                        "0d4680bb-8249-4c33-b468-307b55bd0031", CERTIFIED_TEMPLATE_SHA),
                "student-1");
        attemptRepository.flush();
        return started.getId();
    }

}
