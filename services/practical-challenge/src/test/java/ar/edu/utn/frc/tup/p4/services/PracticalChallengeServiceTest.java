package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.AttemptCreateRequest;
import ar.edu.utn.frc.tup.p4.dtos.AttemptDetailResponse;
import ar.edu.utn.frc.tup.p4.dtos.AttemptResponse;
import ar.edu.utn.frc.tup.p4.dtos.PracticalChallengeRequest;
import ar.edu.utn.frc.tup.p4.dtos.PracticalChallengeResponse;
import ar.edu.utn.frc.tup.p4.dtos.PracticalChallengeSummaryResponse;
import ar.edu.utn.frc.tup.p4.dtos.PracticalChallengeUpdateRequest;
import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.events.kafka.EventPublisher;
import ar.edu.utn.frc.tup.p4.events.kafka.PlatformEventBusProperties;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.Difficulty;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.dtos.ChallengeVariantResponse;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.ChallengeVariantNotAllowedException;
import ar.edu.utn.frc.tup.p4.exceptions.MotorAuthoringContextRejectedException;
import ar.edu.utn.frc.tup.p4.exceptions.MotorAuthoringContextUnavailableException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeEditForbiddenException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.CourseAccessDeniedException;
import ar.edu.utn.frc.tup.p4.exceptions.FrontendKindException;
import ar.edu.utn.frc.tup.p4.exceptions.CompositionException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.enginestub.EngineStubDataResolver;
import ar.edu.utn.frc.tup.p4.enginestub.StubChallengeEngineClient;
import ar.edu.utn.frc.tup.p4.motor.MotorAuthoringContextPort;
import ar.edu.utn.frc.tup.p4.motor.MotorAuthoringContextResponse;
import ar.edu.utn.frc.tup.p4.motor.MotorAuthoringVerificationPort;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.application.port.BaseTemplateResolver;
import ar.edu.utn.frc.tup.p4.workspace.application.port.CourseGitConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.application.port.OrganizationGitRepositoryConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.application.port.ProfessorIdentityProvider;
import ar.edu.utn.frc.tup.p4.workspace.application.port.ResolvedBaseTemplate;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitResult;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.OrganizationGitRepositoryConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProfessorGitNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.ChallengeProvisioningDispatcher;
import ar.edu.utn.frc.tup.p4.workspace.domain.ProfessorIdentity;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceRepository;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.GitProviderFactory;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.users.StudentIdentityProviderConfiguration;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

import org.hibernate.Hibernate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop")
@Import({ar.edu.utn.frc.tup.p4.workspace.support.InlineProvisioningConfiguration.class, PracticalChallengeService.class,
        ChallengeAccessPolicy.class, RequestTeachingMemberships.class, PracticalChallengeCatalog.class, ChallengeLanguagePolicy.class,
        ar.edu.utn.frc.tup.p4.services.ChallengeCompositionAvailability.class,
        AttemptService.class, ChallengePoolDrawService.class,
         ar.edu.utn.frc.tup.p4.services.AttemptReadAccessPolicy.class,
         AttemptTemplateBindingService.class,
         StubChallengeEngineClient.class, EngineStubDataResolver.class, WorkspaceGitProperties.class,
         StudentIdentityProviderConfiguration.class,
         WorkspaceService.class, ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceAttemptGuard.class,
         ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry.class,
         ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule.class,
         ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceRetryPolicy.class,
         ar.edu.utn.frc.tup.p4.assessment.access.application.TeachingCourseAccessPolicy.class,
         EventPublisher.class, PlatformEventBusProperties.class})
class PracticalChallengeServiceTest {

    private static final UUID TEST_ORGANIZATION_ID = UUID.fromString("7e570000-0000-4000-8000-000000000001");

    /** Adds the recorder of template saves to the context. */
    @org.springframework.boot.test.context.TestConfiguration
    static class TemplateCommitsConfiguration {

        @org.springframework.context.annotation.Bean
        TemplateCommits templateCommits(PracticalChallengeJpaRepository challenges) {
            return new TemplateCommits(challenges);
        }
    }

    /** Records the commit each template save announces, as a listener reads it at that moment. */
    static final class TemplateCommits {

        private final PracticalChallengeJpaRepository challenges;

        private final List<String> seen = new java.util.concurrent.CopyOnWriteArrayList<>();

        TemplateCommits(PracticalChallengeJpaRepository challenges) {
            this.challenges = challenges;
        }

        @org.springframework.context.event.EventListener
        public void onTemplateCommitted(ar.edu.utn.frc.tup.p4.workspace.application.TemplateCommittedEvent event) {
            seen.add(challenges.findById(event.challengeId()).map(PracticalChallengeEntity::getVersionCommitSha)
                    .orElse(null));
        }
    }

    @Autowired
    private TemplateCommits templateCommits;

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    private ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineService bugFixBaselines;

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    private ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewSaveGuard bugFixPreviewSaveGuard;

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    private EvaluationRubricService rubrics;

    @MockitoBean
    private ar.edu.utn.frc.tup.p4.events.kafka.PlatformEventOutboxService platformEventOutbox;

    @MockitoBean
    private ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteCoordinator templateWriteCoordinator;

    @MockitoBean
    private ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefReader templateRefReader;

    private static final String TEMPLATE_REPOSITORY_URL = "https://git.test/org/challenge-template";
    private static final String STUDENT_REPOSITORY_URL = "https://git.test/org/student-repository";
    private static final String TEMPLATE_COMMIT_SHA = "certified-main-sha";
    private static final String EDITED_TEMPLATE_COMMIT_SHA = "edited-main-sha";
    private static final String INITIAL_REPOSITORY_SHA = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
    private static final String PINNED_BASE_COMMIT_SHA = "pinned-aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
    private static final String TEACHING_COHORT_ID = "cohort-taught-by-the-professors";

    /** Teacher that seeds the template of a challenge whose creator is removed afterwards. */
    private static final String SEED_TEACHER = "seed-teacher";
    private static final List<WorkspaceFile> CERTIFIED_MAIN_FILES = List.of(
            new WorkspaceFile("template/starter/Main.java", "class Main {}"),
            new WorkspaceFile("template/consigna.md", "Read two numbers and print their sum."));
    private static final List<WorkspaceFile> CERTIFIED_TEST_FILES = List.of(
            new WorkspaceFile("tests/public/MainTest.java", "class MainTest {}"));

    @Autowired
    private PracticalChallengeService service;

    @Autowired
    private PracticalChallengeJpaRepository repository;

    @Autowired
    private PracticalChallengeCatalog catalog;

    @Autowired
    private AttemptService attemptService;

    @Autowired
    private AttemptJpaRepository attemptRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private WorkspaceGitProperties gitProperties;

    @PersistenceContext
    private EntityManager entityManager;

    @MockitoBean
    private GitProviderFactory providerFactory;

    @MockitoBean
    private CourseGitConfigPort courseGitConfigPort;

    @MockitoBean
    private OrganizationGitRepositoryConfigPort organizationGitRepositoryConfigPort;

    @MockitoBean
    private BaseTemplateResolver baseTemplateResolver;

    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean
    private WorkspaceService workspaceService;

    @MockitoBean
    private RepositoryNamingService namingService;

    @MockitoBean
    private ProfessorIdentityProvider professorIdentityProvider;

    @MockitoBean
    private MotorAuthoringVerificationPort motorAuthoringVerifier;

    @MockitoBean
    private MotorAuthoringContextPort motorAuthoringContext;

    @MockitoBean
    private TeachingMembershipPort teachingMembership;

    @MockitoBean
    private OrganizationAccess organizationAccess;

    @MockitoBean
    private ar.edu.utn.frc.tup.p4.config.CohortOwnershipPort cohortOwnership;

    /** Copies the evaluation configuration of the base; its own behavior is covered by its own tests. */
    @MockitoBean
    private PoolVariantEvaluationConfigCopier evaluationConfigCopier;

    private GitProviderPort provider;

    /** Watches the provisioning hand-off, to prove a variant is queued like its base. */
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean
    private ChallengeProvisioningDispatcher provisioningDispatcher;

    /** Watches the Engine client, which a variant must never reach. */
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean
    private ar.edu.utn.frc.tup.p4.enginestub.ChallengeEngineClient engineClient;

    @BeforeEach
    void stubsTheWorkspaceSeams() {
        when(organizationAccess.organizationForNewChallenge()).thenReturn(TEST_ORGANIZATION_ID);
        when(organizationAccess.missingResource(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(professorIdentityProvider.professorIdentityFor(any())).thenReturn(
                new ProfessorIdentity("teacher-login", "teacher@example.edu"));
        when(professorIdentityProvider.professorIdentityFor(any(), any())).thenReturn(
                new ProfessorIdentity("teacher-login", "teacher@example.edu"));
        when(namingService.reserveTemplateName(any(), any(), any()))
                .thenReturn("add-two-numbers-teacher-login");
        when(namingService.reserveAttemptName(any(), any(), any(), any()))
                .thenAnswer(invocation -> new ar.edu.utn.frc.tup.p4.workspace.domain.AttemptRepositoryName(
                        "add-two-numbers-teacher-login-" + invocation.getArgument(3) + "-1", 1));
        provider = mock(GitProviderPort.class);
        when(templateRefReader.readBranchRefs(any())).thenReturn(
                ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefMap.empty());
        when(templateWriteCoordinator.acquire(any(), any(), any())).thenAnswer(invocation ->
                new ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteLease(
                        java.util.UUID.randomUUID(), invocation.getArgument(0), invocation.getArgument(1),
                        "token", Instant.now().plusSeconds(300)));
        when(templateWriteCoordinator.renew(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(provider.resolveRef(any(), any(), any())).thenAnswer(invocation ->
                new ar.edu.utn.frc.tup.p4.workspace.domain.ResolvedGitRef(
                        "main".equals(invocation.getArgument(2)) ? INITIAL_REPOSITORY_SHA
                                : invocation.getArgument(2), "fixture-tree"));
        when(providerFactory.getProvider(any())).thenReturn(provider);
        when(provider.createTemplateRepository(any(OrganizationGitRepositoryConfig.class), any()))
                .thenReturn(new WorkspaceRepository("template-1", TEMPLATE_REPOSITORY_URL, "main", INITIAL_REPOSITORY_SHA));
        when(provider.verifyTemplateSnapshot(any(), any(), any(), any())).thenAnswer(invocation ->
                new ar.edu.utn.frc.tup.p4.workspace.domain.VerifiedTemplateSnapshot(
                        invocation.getArgument(3), invocation.getArgument(3), "fixture-tree"));
        when(provider.verifyTemplateSnapshot(any(), any(), any(), any(), any())).thenAnswer(invocation ->
                new ar.edu.utn.frc.tup.p4.workspace.domain.VerifiedTemplateSnapshot(
                        invocation.getArgument(4), invocation.getArgument(4), "fixture-tree"));
        when(provider.commitCode(any(), any(), any())).thenAnswer(invocation -> {
            CommitCommand command = invocation.getArgument(2, CommitCommand.class);
            String sha = command.branch().equals("main")
                    ? command.files().stream().anyMatch(file -> "Edited statement".equals(file.content()))
                            ? EDITED_TEMPLATE_COMMIT_SHA
                            : command.files().stream().anyMatch(file -> file.path().equals("template/starter/Main.java"))
                                    ? TEMPLATE_COMMIT_SHA : "statement-main-sha"
                    : command.branch().equals("test") ? "tests-sha" : "initial-template-sha";
            return new CommitResult(sha, command.branch(), Instant.now());
        });
        when(provider.getRepositoryFiles(any(), any(), eq(TEMPLATE_COMMIT_SHA))).thenReturn(CERTIFIED_MAIN_FILES);
        when(provider.getRepositoryFiles(any(), any(), eq(EDITED_TEMPLATE_COMMIT_SHA))).thenReturn(List.of(
                new WorkspaceFile("template/starter/Main.java", "class Main {}"),
                new WorkspaceFile("template/consigna.md", "Edited statement")));
        when(provider.getRepositoryFiles(any(), any(), eq("statement-main-sha"))).thenReturn(List.of(
                new WorkspaceFile("template/starter/Main.java", "class Main {}"),
                new WorkspaceFile("template/consigna.md", "Edited statement")));
        when(provider.getRepositoryFiles(any(), any(), eq("test"))).thenReturn(CERTIFIED_TEST_FILES);
        when(provider.getRepositoryFiles(any(), any(), eq("tests-sha"))).thenReturn(CERTIFIED_TEST_FILES);
        when(provider.getRepositoryFiles(any(), any(), eq("edited-tests-sha"))).thenReturn(CERTIFIED_TEST_FILES);
        when(provider.getRepositoryFiles(any(), any(), eq(INITIAL_REPOSITORY_SHA)))
                .thenReturn(List.of(new WorkspaceFile("README.md", "Public template scaffold")));
        when(provider.getFiles(any(), any(), eq("main"), eq(true))).thenAnswer(invocation -> {
            String repositoryUrl = invocation.getArgument(1);
            return TEMPLATE_REPOSITORY_URL.equals(repositoryUrl) ? CERTIFIED_MAIN_FILES : List.of();
        });
        when(provider.getFiles(any(), any(), eq("test"), eq(true))).thenReturn(CERTIFIED_TEST_FILES);
        org.mockito.Mockito.doNothing().when(provider).ensureBranch(any(), any(), any(), any());
        when(courseGitConfigPort.findByCourseId(any())).thenReturn(Optional.of(
                new GitCourseConfig(GitProviderType.GITHUB, "org", "https://api.github.com")));
        when(organizationGitRepositoryConfigPort.resolve(any())).thenReturn(
                new OrganizationGitRepositoryConfig(GitProviderType.GITHUB, "org",
                        java.net.URI.create("https://api.github.com"), 42L));
        when(courseGitConfigPort.findByCohortId(eq("0d4680bb-8249-4c33-b468-307b55bd0031"), any())).thenReturn(Optional.of(
                new GitCourseConfig(GitProviderType.GITHUB, "org", "https://api.github.com")));
        when(courseGitConfigPort.findByCohortId(eq("0d4680bb-8249-4c33-b468-307b55bd0031"))).thenReturn(Optional.of(
                new GitCourseConfig(GitProviderType.GITHUB, "org", "https://api.github.com")));
        // The detail read authorizes the caller before mapping it: every professor
        // caller of this fixture is an assigned teacher of the attempt's cohort.
        when(teachingMembership.teachingMembershipOf(any(), any())).thenReturn(Optional.of(
                new TeachingMembershipPort.TeachingMembership("0d4680bb-8249-4c33-b468-307b55bd0031", "teacher",
                        TeachingMembershipPort.TeachingRole.PROFESSOR)));
        when(baseTemplateResolver.resolve(any(), any(), any(), any(), any(), any()))
                .thenAnswer(invocation -> new ResolvedBaseTemplate(
                        invocation.getArgument(0), invocation.getArgument(1)));
        when(baseTemplateResolver.resolve(any(), any(), any(), any(), any())).thenAnswer(invocation -> {
            String repository = invocation.getArgument(0);
            String commit = invocation.getArgument(1);
            if (STUDENT_REPOSITORY_URL.equals(repository)) {
                return new ResolvedBaseTemplate(TEMPLATE_REPOSITORY_URL, INITIAL_REPOSITORY_SHA);
            }
            return new ResolvedBaseTemplate(repository, commit);
        });
        when(baseTemplateResolver.resolve(eq(TEMPLATE_REPOSITORY_URL), eq(INITIAL_REPOSITORY_SHA), any(), any(), any()))
                .thenReturn(new ResolvedBaseTemplate(TEMPLATE_REPOSITORY_URL, INITIAL_REPOSITORY_SHA));
        when(provider.getOrCreateStudentRepository(any(), any()))
                .thenReturn(new WorkspaceRepository("student-1", STUDENT_REPOSITORY_URL, "main", TEMPLATE_COMMIT_SHA));
        when(provider.getOrCreateStudentRepository(any(), any(), any(), any()))
                .thenReturn(new WorkspaceRepository("student-1", STUDENT_REPOSITORY_URL, "main", TEMPLATE_COMMIT_SHA));
    }

    @Test
    void savesAndRetrievesTheChallengeWithTheCreatedTemplateRepository() {
        PracticalChallengeRequest request = request();

        PracticalChallengeResponse created = service.create(request, "teacher-1");
        assertEquals(TEST_ORGANIZATION_ID, repository.findById(created.getId()).orElseThrow().getOrganizationId());
        certifyTemplate(created.getId(), "teacher-1");
        repository.flush();
        PracticalChallengeResponse recovered = service.findById(created.getId(), "teacher-1", false);

        assertEquals(2, repository.count());
        assertEquals("Add two numbers", recovered.getTitle());
        assertEquals(TEMPLATE_REPOSITORY_URL, recovered.getRepositoryUrl());
        assertEquals(TEMPLATE_COMMIT_SHA, recovered.getVersionCommitSha());
        assertEquals(1, countRows("languages"));
        assertEquals(1, countRows("profiles"));
        assertEquals(1, countRows("challenge_types"));
    }

    @Test
    void createsAnAngularJavaChallengeAndReturnsItsFrontendKind() {
        PracticalChallengeRequest request = request();
        request.setFrontendKind(FrontendKind.ANGULAR);

        PracticalChallengeResponse created = service.create(request, "teacher-1");
        PracticalChallengeEntity saved = repository.findById(created.getId()).orElseThrow();

        assertEquals(FrontendKind.ANGULAR, created.getFrontendKind());
        assertEquals(FrontendKind.ANGULAR, saved.getChallengeType().getFrontendKind());
        verify(baseTemplateResolver, org.mockito.Mockito.times(2)).resolveSelectedFrontend(any(), any(), any(), any(),
                eq(ProgrammingLanguage.JAVA), eq(FrontendKind.ANGULAR));
    }

    @Test
    void defaultsAnOmittedFrontendKindToNone() {
        PracticalChallengeResponse created = service.create(request(), "teacher-1");

        assertEquals(FrontendKind.NONE, created.getFrontendKind());
    }

    @Test
    void acceptsAFrontendForACsharpBackendAndRejectsItForALanguageThatCannotRunOne() {
        assertDoesNotThrow(() -> PracticalChallengeCatalog.requireFrontendSupported(FrontendKind.ANGULAR,
                ProgrammingLanguage.CSHARP));

        PracticalChallengeRequest request = request();
        request.setLanguage(ProgrammingLanguage.TYPESCRIPT);
        request.setFrontendKind(FrontendKind.ANGULAR);

        FrontendKindException exception = assertThrows(FrontendKindException.class,
                () -> service.create(request, "teacher-1"));

        assertEquals(PracticalErrorCode.FRONTEND_KIND_REQUIRES_JAVA, exception.code());
        assertFalse(exception.getMessage().contains("requires language JAVA"));
        verify(organizationGitRepositoryConfigPort, never()).resolve(any());
    }

    @Test
    void rejectsAFrontendKindForACodeInlineChallengeBeforeAnySideEffect() {
        for (ChallengeType type : List.of(ChallengeType.BUG_HUNTING, ChallengeType.CODE_COMPLETION)) {
            PracticalChallengeRequest request = request();
            request.setType(type);
            request.setFrontendKind(FrontendKind.ANGULAR);

            FrontendKindException exception = assertThrows(FrontendKindException.class,
                    () -> service.create(request, "teacher-1"));

            assertEquals(PracticalErrorCode.FRONTEND_KIND_NOT_SUPPORTED, exception.code());
        }
        verify(organizationGitRepositoryConfigPort, never()).resolve(any());
    }

    @Test
    void timesEveryPhaseOfTheChallengeCreation() {
        io.micrometer.core.instrument.simple.SimpleMeterRegistry meters =
                new io.micrometer.core.instrument.simple.SimpleMeterRegistry();
        org.springframework.beans.factory.support.DefaultListableBeanFactory beans =
                new org.springframework.beans.factory.support.DefaultListableBeanFactory();
        beans.registerSingleton("meters", meters);
        service.setProvisioningTimings(new ar.edu.utn.frc.tup.p4.workspace.observability.ProvisioningTimings(
                beans.getBeanProvider(io.micrometer.core.instrument.MeterRegistry.class)));
        try {
            service.create(request(), "teacher-1");
        } finally {
            service.setProvisioningTimings(
                    ar.edu.utn.frc.tup.p4.workspace.observability.ProvisioningTimings.logOnly());
        }

        for (String phase : List.of("total", "engine_register", "save")) {
            org.junit.jupiter.api.Assertions.assertNotNull(meters.find("provisioning.phase")
                    .tags("flow", "challenge_create", "phase", phase, "outcome", "ok").timer(), phase);
        }
    }

    @Test
    void opensTheTestsBranchFromMainOnTheNewTemplateRepository() {
        service.create(request(), "teacher-1");

        verify(provider).ensureBranch(any(), eq(TEMPLATE_REPOSITORY_URL), eq(WorkspaceService.TESTS_BRANCH),
                eq(WorkspaceService.MAIN_BRANCH));
    }

    @Test
    void verifiesTheAuthorshipAgainstMotorAfterRegisteringTheLocalEcho() {
        PracticalChallengeRequest request = request();

        service.create(request, "teacher-1");

        verify(motorAuthoringVerifier).verify(request.getChallengeId(), TEST_ORGANIZATION_ID, "Add two numbers", Difficulty.BASIC);
    }

    @Test
    void anIdenticalReplayAnswersTheExistingChallengeWithoutAnotherRowOrRepository() {
        PracticalChallengeResponse created = service.create(request(), "teacher-1");
        long rows = repository.count();

        PracticalChallengeRequest replay = request();
        replay.setChallengeId(created.getId());
        replay.setStatement("  " + replay.getStatement() + "\r\n");
        PracticalChallengeResponse replayed = service.create(replay, "teacher-1");

        assertEquals(created.getId(), replayed.getId());
        assertEquals(rows, repository.count());
        assertNotNull(repository.findById(created.getId()).orElseThrow().getCreationRequestHash());
        verify(provider, org.mockito.Mockito.times(1)).createTemplateRepository(
                any(OrganizationGitRepositoryConfig.class), any());
    }

    @Test
    void aReplayWithADifferentBodyForTheSameChallengeIdIsAConflict() {
        PracticalChallengeResponse created = service.create(request(), "teacher-1");
        long rows = repository.count();

        PracticalChallengeRequest different = request();
        different.setChallengeId(created.getId());
        different.setStatement("Read three numbers and print their sum.");
        CompositionException conflict = assertThrows(CompositionException.class,
                () -> service.create(different, "teacher-1"));

        assertEquals(PracticalErrorCode.COMPOSITION_CONFLICT, conflict.code());
        assertEquals(rows, repository.count());
    }

    @Test
    void aReplayWithADifferentLanguageNamesTheFieldEvenWhenTheStatementAlsoDiffers() {
        PracticalChallengeResponse created = service.create(request(), "teacher-1");

        PracticalChallengeRequest otherLanguage = request();
        otherLanguage.setChallengeId(created.getId());
        otherLanguage.setLanguage(ProgrammingLanguage.SQL);
        CompositionException languageOnly = assertThrows(CompositionException.class,
                () -> service.create(otherLanguage, "teacher-1"));

        PracticalChallengeRequest both = request();
        both.setChallengeId(created.getId());
        both.setLanguage(ProgrammingLanguage.SQL);
        both.setStatement("Read three numbers and print their sum.");
        CompositionException languageAndStatement = assertThrows(CompositionException.class,
                () -> service.create(both, "teacher-1"));

        assertEquals(PracticalErrorCode.COMPOSITION_CONFLICT, languageOnly.code());
        assertTrue(languageOnly.getMessage().contains("language"));
        assertEquals(PracticalErrorCode.COMPOSITION_CONFLICT, languageAndStatement.code());
        assertTrue(languageAndStatement.getMessage().contains("language"));
    }

    // Runs outside the test transaction, like production, so the losing insert really hits the primary key.
    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void aSimultaneousIdenticalCreateIsAnsweredWithTheRowTheOtherOneInserted() {
        PracticalChallengeRequest first = request();
        PracticalChallengeRequest second = request();
        second.setChallengeId(first.getChallengeId());
        java.util.concurrent.atomic.AtomicBoolean racing = new java.util.concurrent.atomic.AtomicBoolean(true);
        org.mockito.Mockito.doAnswer(invocation -> {
            if (racing.getAndSet(false)) {
                service.create(second, "teacher-1");
            }
            return null;
        }).when(motorAuthoringVerifier).verify(any(), any(), any(), any());

        try {
            PracticalChallengeResponse answered = service.create(first, "teacher-1");

            assertEquals(first.getChallengeId(), answered.getId());
            assertEquals(1, jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM practical_challenges WHERE practical_challenge_id = ?", Integer.class,
                    first.getChallengeId()));
        } finally {
            removeCommittedChallenge(first.getChallengeId());
        }
    }

    private void removeCommittedChallenge(String challengeId) {
        jdbcTemplate.update("DELETE FROM practical_challenges WHERE practical_challenge_id = ?", challengeId);
    }

    // Runs outside the test transaction, like production, so the losing insert really hits the primary key.
    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void aSimultaneousCreateWithADifferentBodyIsAConflict() {
        PracticalChallengeRequest first = request();
        PracticalChallengeRequest second = request();
        second.setChallengeId(first.getChallengeId());
        second.setStatement("Read three numbers and print their sum.");
        java.util.concurrent.atomic.AtomicBoolean racing = new java.util.concurrent.atomic.AtomicBoolean(true);
        org.mockito.Mockito.doAnswer(invocation -> {
            if (racing.getAndSet(false)) {
                service.create(second, "teacher-1");
            }
            return null;
        }).when(motorAuthoringVerifier).verify(any(), any(), any(), any());

        try {
            CompositionException conflict = assertThrows(CompositionException.class,
                    () -> service.create(first, "teacher-1"));

            assertEquals(PracticalErrorCode.COMPOSITION_CONFLICT, conflict.code());
        } finally {
            removeCommittedChallenge(first.getChallengeId());
        }
    }

    @Test
    void creatingAnImportedPracticalOnlyRegistersItWithEngineAndPublishesNothing() {
        PracticalChallengeRequest imported = request();
        imported.setCourseCohortId(null);

        PracticalChallengeResponse created = service.create(imported, "teacher-1");

        verify(engineClient).registerReceivedChallenge(created.getId(), "Add two numbers", Difficulty.BASIC);
        org.mockito.Mockito.verifyNoMoreInteractions(engineClient);
    }

    @Test
    void aRowWithoutAStoredFingerprintKeepsTheLegacyReplay() {
        PracticalChallengeResponse created = service.create(request(), "teacher-1");
        jdbcTemplate.update("UPDATE practical_challenges SET creation_request_hash = NULL WHERE practical_challenge_id = ?",
                created.getId());
        entityManager.clear();

        PracticalChallengeRequest different = request();
        different.setChallengeId(created.getId());
        different.setStatement("Read three numbers and print their sum.");

        assertEquals(created.getId(), service.create(different, "teacher-1").getId());
    }

    @Test
    void aMissingInstitutionGitConfigurationFailsClosedWithoutRowRepositoryOrEngineEcho() {
        when(organizationGitRepositoryConfigPort.resolve(any())).thenThrow(
                new ar.edu.utn.frc.tup.p4.workspace.domain.exception.OrganizationGitRepositoryNotConfiguredException(
                        "No institutional Git integration"));
        long rows = repository.count();
        PracticalChallengeRequest request = request();

        assertThrows(ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException.class,
                () -> service.create(request, "teacher-1"));

        assertEquals(rows, repository.count());
        assertTrue(repository.findById(request.getChallengeId()).isEmpty());
        verify(engineClient, never()).registerReceivedChallenge(any(), any(), any());
        verify(provider, never()).createTemplateRepository(any(OrganizationGitRepositoryConfig.class), any());
    }

    @Test
    void aFailedProvisioningIsDiagnosableAndARetryCompletesItOnTheSameRow(
            @Autowired ar.edu.utn.frc.tup.p4.workspace.provisioning.ChallengeProvisioningService provisioning) {
        when(provider.createTemplateRepository(any(OrganizationGitRepositoryConfig.class), any()))
                .thenThrow(new ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderClientException(
                        "rejected by the provider"))
                .thenReturn(new WorkspaceRepository("template-1", TEMPLATE_REPOSITORY_URL, "main",
                        INITIAL_REPOSITORY_SHA));
        PracticalChallengeResponse created = service.create(request(), "teacher-1");
        entityManager.clear();

        PracticalChallengeEntity failed = repository.findById(created.getId()).orElseThrow();
        assertEquals(ProvisioningStatus.FAILED, failed.getProvisioningStatus());
        assertEquals(PracticalErrorCode.BAD_GATEWAY.code(), failed.getProvisioningErrorCode());

        provisioning.retry(created.getId(), "teacher-1");
        entityManager.clear();

        PracticalChallengeEntity retried = repository.findById(created.getId()).orElseThrow();
        assertEquals(ProvisioningStatus.READY, retried.getProvisioningStatus());
        assertNull(retried.getProvisioningErrorCode());
        assertEquals(failed.getRepositorySlug(), retried.getRepositorySlug());
    }

    // NOT_SUPPORTED suspends @DataJpaTest's own ambient transaction, so this
    // runs with no surrounding session, exactly like PracticalChallengeService
    // create() in production; a class-level @Transactional here would hide
    // the bug resolveType() is meant to fix.
    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void resolvesAnExistingChallengeTypeWithItsProfileAlreadyInitialized() {
        catalog.resolveType(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, ProgrammingLanguage.JAVA);

        ChallengeTypeEntity resolved = catalog.resolveType(
                ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, ProgrammingLanguage.JAVA);

        assertTrue(Hibernate.isInitialized(resolved.getProfile()),
                "the profile must be loaded before the caller can outlive this method's session");
        assertTrue(Hibernate.isInitialized(resolved.getProfile().getLanguage()));
        assertEquals("JAVA", resolved.getProfile().getLanguage().getName());
    }

    @Test
    void persistsTheCourseIdOfTheCreationRequest() {
        PracticalChallengeRequest request = request();
        request.setCourseId("course-42");

        PracticalChallengeResponse created = service.create(request, "teacher-1");
        repository.flush();
        PracticalChallengeEntity saved = repository.findById(created.getId()).orElseThrow();

        assertEquals("course-42", saved.getCourseId());
    }

    @Test
    void persistsTheCourseCohortWithoutRequiringCohortGitForAuthoring() {
        PracticalChallengeRequest request = request();
        request.setCourseId("course-42");
        request.setCourseCohortId("cohort-42");

        PracticalChallengeResponse created = service.create(request, "teacher-1");
        repository.flush();
        PracticalChallengeEntity saved = repository.findById(created.getId()).orElseThrow();

        assertEquals("cohort-42", saved.getCourseCohortId());
        assertEquals("cohort-42", created.getCourseCohortId());
        verify(organizationGitRepositoryConfigPort, org.mockito.Mockito.atLeastOnce()).resolve(any());
        verify(courseGitConfigPort, never()).findByCohortId("cohort-42");
    }

    @Test
    void whenTenantFilteringIsEnforcedTheBodyCohortMustBelongToTheCallerOrganization() {
        when(organizationAccess.isMultiOrgMode()).thenReturn(true);
        PracticalChallengeRequest request = request();
        request.setCourseId("course-42");
        request.setCourseCohortId("cohort-42");

        service.create(request, "teacher-1");

        verify(cohortOwnership).requireOwnedBy("cohort-42", TEST_ORGANIZATION_ID);
    }

    @Test
    void aForeignCohortIsRejectedBeforeAnythingIsRegisteredOrStored() {
        when(organizationAccess.isMultiOrgMode()).thenReturn(true);
        org.mockito.Mockito.doThrow(new ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException())
                .when(cohortOwnership).requireOwnedBy(any(), any());
        PracticalChallengeRequest request = request();
        request.setCourseId("course-42");
        request.setCourseCohortId("foreign-cohort");

        org.junit.jupiter.api.Assertions.assertThrows(ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException.class,
                () -> service.create(request, "teacher-1"));

        assertEquals(0, repository.count());
        verify(organizationGitRepositoryConfigPort, never()).resolve(any());
    }

    @Test
    void theCohortIsNotCheckedWhileTenantFilteringIsNotEnforcedOrWhenTheRequestHasNone() {
        PracticalChallengeRequest request = request();
        request.setCourseId("course-42");
        request.setCourseCohortId("cohort-42");
        service.create(request, "teacher-1");

        when(organizationAccess.isMultiOrgMode()).thenReturn(true);
        PracticalChallengeRequest legacy = request();
        legacy.setChallengeId("66666666-6666-4666-8666-666666666666");
        legacy.setCourseId("course-1");
        service.create(legacy, "teacher-1");

        verify(cohortOwnership, never()).requireOwnedBy(any(), any());
    }

    @Test
    void authorsWithTheGlobalConfigurationEvenWhenTheCohortHasNoGit() {
        PracticalChallengeRequest request = request();
        request.setCourseId("course-1");
        request.setCourseCohortId("unknown-cohort");

        PracticalChallengeResponse created = service.create(request, "teacher-1");

        assertEquals("unknown-cohort", created.getCourseCohortId());
        verify(organizationGitRepositoryConfigPort, org.mockito.Mockito.atLeastOnce()).resolve(any());
        verify(courseGitConfigPort, never()).findByCohortId("unknown-cohort");
    }

    @Test
    void editsTheStatementAndReDerivesTheTemplateFile() {
        PracticalChallengeResponse created = service.create(request(), "teacher-1");
        certifyTemplate(created.getId(), "teacher-1");
        entityManager.flush();
        repository.flush();
        entityManager.clear();
        PracticalChallengeResponse updated = service.update(created.getId(),
                new PracticalChallengeUpdateRequest("Edited statement"), "teacher-1");

        assertEquals("Edited statement", updated.getStatement());
        assertEquals(EDITED_TEMPLATE_COMMIT_SHA, updated.getVersionCommitSha());
        org.mockito.ArgumentCaptor<CommitCommand> commits = org.mockito.ArgumentCaptor.forClass(CommitCommand.class);
        verify(provider, org.mockito.Mockito.times(2)).commitCode(any(), eq(TEMPLATE_REPOSITORY_URL), commits.capture());
        assertEquals("Edited statement", commits.getAllValues().get(1).files().get(0).content());
        PracticalChallengeEntity saved = repository.findById(created.getId()).orElseThrow();
        assertEquals("Edited statement", saved.getStatement());
        assertEquals(EDITED_TEMPLATE_COMMIT_SHA, saved.getVersionCommitSha());
    }

    @Test
    void announcesTheEditedStatementOnlyOnceItsCommitIsRecorded() {
        PracticalChallengeResponse created = service.create(request(), "teacher-1");
        certifyTemplate(created.getId(), "teacher-1");
        entityManager.flush();
        repository.flush();
        entityManager.clear();
        templateCommits.seen.clear();

        service.update(created.getId(), new PracticalChallengeUpdateRequest("Edited statement"), "teacher-1");

        assertEquals(List.of(EDITED_TEMPLATE_COMMIT_SHA), templateCommits.seen);
    }

    @Test
    void aStatementEditCannotRewindANewerVersionPublishedBeforeItsPublication() {
        PracticalChallengeResponse created = service.create(request(), "teacher-1");
        certifyTemplate(created.getId(), "teacher-1");
        entityManager.flush();
        repository.flush();
        entityManager.clear();
        String challengeId = created.getId();
        String editedMain = "edited-main-sha";
        String newerMain = "newer-main-sha";
        org.mockito.Mockito.doAnswer(invocation -> {
            repository.recordTemplateVersionReadModel(challengeId, editedMain, null, null, false);
            // A concurrent writer finalized a newer version before this edit
            // could publish its statement.
            repository.recordTemplateVersionReadModel(challengeId, newerMain, null, newerMain, false);
            repository.updateStatement(challengeId, "Newer statement");
            return new CommitResult(editedMain, WorkspaceService.MAIN_BRANCH, Instant.now());
        }).when(workspaceService).commitDerivedStatement(any(), any(), any(), any(), any());

        assertThrows(ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefConflictException.class,
                () -> service.update(challengeId, new PracticalChallengeUpdateRequest("Edited statement"), "teacher-1"));

        entityManager.clear();
        PracticalChallengeEntity saved = repository.findById(challengeId).orElseThrow();
        assertEquals(newerMain, saved.getVersionCommitSha());
        assertEquals(newerMain, saved.getSanitizedTemplateCommitSha());
        assertEquals("Newer statement", saved.getStatement());
    }

    @Test
    void creationWithoutAProfessorGitIdentityLeavesNoChallengeOrReservation() {
        long before = repository.count();
        org.mockito.Mockito.doThrow(new ProfessorGitNotConfiguredException())
                .when(professorIdentityProvider).professorIdentityFor(any(), any());

        assertThrows(ProfessorGitNotConfiguredException.class,
                () -> service.create(request(), "teacher-1"));

        assertEquals(before, repository.count());
        verify(namingService, never()).reserveTemplateName(any(), any(), any());
        verify(motorAuthoringVerifier, never()).verify(any(), any(), any(), any());
    }

    @Test
    void aSqlCreationAlsoRequiresTheProfessorGitIdentity() {
        PracticalChallengeRequest request = request();
        request.setType(ChallengeType.SQL_QUERY);
        request.setLanguage(ProgrammingLanguage.SQL);
        long before = repository.count();
        org.mockito.Mockito.doThrow(new ProfessorGitNotConfiguredException())
                .when(professorIdentityProvider).professorIdentityFor(any(), any());

        assertThrows(ProfessorGitNotConfiguredException.class,
                () -> service.create(request, "teacher-1"));

        assertEquals(before, repository.count());
        verify(namingService, never()).reserveTemplateName(any(), any(), any());
    }

    @Test
    void aNoOpStatementEditStillRequiresTheCurrentGitIdentity() {
        PracticalChallengeResponse created = service.create(request(), "teacher-1");
        certifyTemplate(created.getId(), "teacher-1");
        entityManager.flush();
        repository.flush();
        entityManager.clear();
        org.mockito.Mockito.doThrow(new ProfessorGitNotConfiguredException())
                .when(professorIdentityProvider).professorIdentityFor(any(), any());

        assertThrows(ProfessorGitNotConfiguredException.class, () -> service.update(created.getId(),
                new PracticalChallengeUpdateRequest("Read two numbers and print their sum."), "teacher-1"));

        verify(workspaceService, never()).commitDerivedStatement(any(), any(), any(), any(), any());
    }

    @Test
    void aDatabaseOnlyStatementEditWhileProvisioningStillRequiresGitIdentity() {
        PracticalChallengeResponse created = service.create(request(), "teacher-1");
        entityManager.flush();
        repository.flush();
        entityManager.clear();
        org.mockito.Mockito.doThrow(new ProfessorGitNotConfiguredException())
                .when(professorIdentityProvider).professorIdentityFor(any(), any());

        assertThrows(ProfessorGitNotConfiguredException.class, () -> service.update(created.getId(),
                new PracticalChallengeUpdateRequest("Another statement"), "teacher-1"));

        entityManager.clear();
        assertEquals("Read two numbers and print their sum.",
                repository.findById(created.getId()).orElseThrow().getStatement());
    }

    @Test
    void trimsTheEditedStatementBeforeCommittingIt() {
        PracticalChallengeResponse created = service.create(request(), "teacher-1");
        certifyTemplate(created.getId(), "teacher-1");
        entityManager.flush();
        repository.flush();
        entityManager.clear();
        PracticalChallengeResponse updated = service.update(created.getId(),
                new PracticalChallengeUpdateRequest("  Edited statement  "), "teacher-1");

        assertEquals("Edited statement", updated.getStatement());
        verify(provider, org.mockito.Mockito.times(2)).commitCode(any(), eq(TEMPLATE_REPOSITORY_URL), any());
    }

    @Test
    void skipsTheTemplateCommitWhenTheStatementIsUnchanged() {
        PracticalChallengeResponse created = service.create(request(), "teacher-1");
        certifyTemplate(created.getId(), "teacher-1");
        entityManager.flush();
        repository.flush();
        entityManager.clear();

        PracticalChallengeResponse updated = service.update(created.getId(),
                new PracticalChallengeUpdateRequest("Read two numbers and print their sum."), "teacher-1");

        assertEquals("Read two numbers and print their sum.", updated.getStatement());
        assertEquals(TEMPLATE_COMMIT_SHA, updated.getVersionCommitSha());
        verify(provider, org.mockito.Mockito.times(1)).commitCode(any(), any(), any());
    }

    @Test
    void anotherProfessorCannotEditTheStatement() {
        PracticalChallengeResponse created = service.create(request(), "teacher-1");
        certifyTemplate(created.getId(), "teacher-1");
        entityManager.flush();
        repository.flush();

        assertThrows(PracticalChallengeNotFoundException.class, () -> service.update(created.getId(),
                new PracticalChallengeUpdateRequest("Edited statement"), "teacher-2"));
        verify(provider, org.mockito.Mockito.times(1)).commitCode(any(), any(), any());
    }

    @Test
    void rejectsEditingANonexistentChallenge() {
        assertThrows(PracticalChallengeNotFoundException.class, () -> service.update("does-not-exist",
                new PracticalChallengeUpdateRequest("Edited statement"), "teacher-1"));
    }

    // NOT_SUPPORTED suspends @DataJpaTest's ambient transaction, so this runs with
    // no surrounding session, exactly like the controller path in production. The
    // response of an edit must be built without relying on a lazy catalog read.
    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void editsTheStatementWithoutASurroundingSession() {
        PracticalChallengeResponse created = service.create(request(), "teacher-1");
        certifyTemplate(created.getId(), "teacher-1");
        PracticalChallengeResponse updated = service.update(created.getId(),
                new PracticalChallengeUpdateRequest("Edited statement"), "teacher-1");

        assertEquals("Edited statement", updated.getStatement());
        assertEquals(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, updated.getType());
        assertEquals(ProgrammingLanguage.JAVA, updated.getLanguage());

        verify(provider, org.mockito.Mockito.times(2)).commitCode(any(), eq(TEMPLATE_REPOSITORY_URL), any());
    }

    @Test
    void forwardsTheConfiguredGlobalBaseTemplateCommitShaToTheResolver() {
        gitProperties.getGithub().setBaseTemplateCommitSha(PINNED_BASE_COMMIT_SHA);
        try {
            service.create(request(), "teacher-1");

            verify(baseTemplateResolver, org.mockito.Mockito.atLeastOnce()).resolve(any(), any(), any(),
                    eq(PINNED_BASE_COMMIT_SHA), eq(ProgrammingLanguage.JAVA), eq(FrontendKind.NONE));
        } finally {
            gitProperties.getGithub().setBaseTemplateCommitSha(null);
        }
    }

    @Test
    void honorsTheTypeAndLanguageChosenByTheTeacher() {
        PracticalChallengeResponse created = service.create(request(), "teacher-1");
        repository.flush();

        PracticalChallengeResponse recovered = service.findById(created.getId(), "teacher-1", false);
        PracticalChallengeEntity saved = repository.findById(created.getId()).orElseThrow();

        assertEquals(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, created.getType());
        assertEquals(ProgrammingLanguage.JAVA, created.getLanguage());
        assertEquals(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, recovered.getType());
        assertEquals(ProgrammingLanguage.JAVA, recovered.getLanguage());
        assertEquals("java", saved.getChallengeType().getProfile().getLanguage().getId());
        assertEquals("java-io-v1", saved.getChallengeType().getProfile().getId());
        assertEquals("java-algorithms-auto-tests-v1", saved.getChallengeType().getId());
    }

    @Test
    void aSqlQueryRequestWithoutLanguageIsReadAsSqlAndStopsAtTheSwitch() {
        PracticalChallengeRequest request = request();
        request.setType(ChallengeType.SQL_QUERY);
        request.setLanguage(null);

        ar.edu.utn.frc.tup.p4.exceptions.UnsupportedLanguageException failure = assertThrows(
                ar.edu.utn.frc.tup.p4.exceptions.UnsupportedLanguageException.class,
                () -> service.create(request, "teacher-1"));

        // Not "null" and not Java: the language was inferred before the policy ran.
        assertEquals("SQL", failure.getLanguage());
        assertEquals(ProgrammingLanguage.SQL, request.getLanguage());
        assertTrue(request.isHandOffOrCompletePayload());
    }

    @Test
    void aLanguageNobodyServesIsRejectedBeforeAnyRowOrRepositoryExists() {
        PracticalChallengeRequest request = request();
        request.setLanguage(ProgrammingLanguage.JAVASCRIPT);

        ar.edu.utn.frc.tup.p4.exceptions.UnsupportedLanguageException failure = assertThrows(
                ar.edu.utn.frc.tup.p4.exceptions.UnsupportedLanguageException.class,
                () -> service.create(request, "teacher-1"));

        assertEquals("JAVASCRIPT", failure.getLanguage());
        assertEquals(java.util.List.of("JAVA"), failure.getEnabledLanguages());
        assertTrue(repository.findById(request.getChallengeId()).isEmpty());
        assertEquals(0, jdbcTemplate.queryForObject("select count(*) from languages where name = 'JAVASCRIPT'",
                Integer.class));
        org.mockito.Mockito.verifyNoInteractions(providerFactory);
    }

    @Test
    void createsEverySupportedTypeAndRejectsTheOthers() {
        int supported = 0;
        for (ChallengeType type : ChallengeType.values()) {
            if (type == ChallengeType.SQL_QUERY) {
                // Needs the SQL language and app.sql.enabled; ChallengeLanguagePolicyTest and SqlFlowIntegrationTest cover it.
                continue;
            }
            PracticalChallengeRequest request = request();
            request.setType(type);

            if (!type.isSupported()) {
                assertThrows(ar.edu.utn.frc.tup.p4.exceptions.UnsupportedChallengeTypeException.class,
                        () -> service.create(request, "teacher-1"));
                continue;
            }
            supported++;
            PracticalChallengeResponse created = service.create(request, "teacher-1");
            PracticalChallengeResponse recovered = service.findById(created.getId(), "teacher-1", false);

            assertEquals(type, created.getType());
            assertEquals(type, recovered.getType());
        }
        repository.flush();

        assertEquals(supported, countRows("challenge_types"));
    }

    @Test
    void reusesTheProfileAndChallengeTypeOfTheSameLanguageAndType() {
        service.create(request(), "teacher-1");
        entityManager.flush();
        service.create(request(), "teacher-2");
        entityManager.flush();
        repository.flush();

        assertEquals(3, repository.count());
        assertEquals(1, countRows("languages"));
        assertEquals(1, countRows("profiles"));
        assertEquals(1, countRows("challenge_types"));
    }

    @Test
    void buildsTheCreationResponseFromTheRequestWhenTheCatalogAlreadyExists() {
        service.create(request(), "teacher-1");
        PracticalChallengeRequest secondRequest = request();

        PracticalChallengeResponse second = service.create(secondRequest, "teacher-2");

        assertEquals(secondRequest.getType(), second.getType());
        assertEquals(secondRequest.getLanguage(), second.getLanguage());
        assertEquals("Add two numbers", second.getTitle());
        assertEquals("Read two numbers and print their sum.", second.getStatement());
        repository.flush();
        entityManager.clear();
        PracticalChallengeEntity stored = repository.findById(second.getId()).orElseThrow();
        assertEquals(TEMPLATE_REPOSITORY_URL, stored.getRepositoryUrl());
        assertEquals(INITIAL_REPOSITORY_SHA, stored.getVersionCommitSha());
        assertEquals(1, countRows("languages"));
        assertEquals(1, countRows("profiles"));
        assertEquals(1, countRows("challenge_types"));
    }

    @Test
    void createsAndListsAttemptsWithoutRunningTheChallenge() {
        PracticalChallengeResponse challenge = service.create(request(), "teacher-1");
        certifyTemplate(challenge.getId(), "teacher-1");

        AttemptResponse started = attemptService.start(
                new AttemptCreateRequest(UUID.randomUUID().toString(), challenge.getId(), "student-1", "0d4680bb-8249-4c33-b468-307b55bd0031", null),
                null);
        attemptRepository.flush();
        List<AttemptResponse> attempts = attemptService.findAll(null);

        assertEquals("STARTED", started.getStatus());
        assertEquals(challenge.getId(), started.getPracticalChallengeId());
        assertEquals(1, attempts.size());
        assertEquals("Add two numbers", attempts.get(0).getChallengeTitle());
        assertEquals(1, countRows("attempts"));
    }

    @Test
    void returnsTheDetailOfAnAttempt() {
        PracticalChallengeResponse challenge = service.create(request(), "teacher-1");
        certifyTemplate(challenge.getId(), "teacher-1");
        AttemptResponse started = attemptService.start(
                new AttemptCreateRequest(UUID.randomUUID().toString(), challenge.getId(), "student-1", "0d4680bb-8249-4c33-b468-307b55bd0031", null),
                null);
        attemptRepository.flush();

        AttemptDetailResponse detail = attemptService.findById(started.getId(), "teacher-1", false, false);

        assertEquals(started.getId(), detail.getId());
        assertEquals(challenge.getId(), detail.getPracticalChallengeId());
        assertEquals("Add two numbers", detail.getChallengeTitle());
        assertEquals("Read two numbers and print their sum.", detail.getStatement());
        assertEquals(TEMPLATE_REPOSITORY_URL, detail.getChallengeRepositoryUrl());
        assertEquals(TEMPLATE_COMMIT_SHA, detail.getChallengeVersionCommitSha());
        assertEquals("STARTED", detail.getStatus());
    }

    @Test
    void theChallengeCreatorSeesTheTwoContentReferencesInTheDetail() {
        String attemptId = startAttemptOnAChallengeOf("teacher-1");

        AttemptDetailResponse detail = attemptService.findById(attemptId, "teacher-1", false, false);

        assertEquals(TEMPLATE_REPOSITORY_URL, detail.getChallengeRepositoryUrl());
        assertEquals(TEMPLATE_COMMIT_SHA, detail.getChallengeVersionCommitSha());
    }

    @Test
    void anyoneButTheCreatorGetsNoContentReferencesInTheDetail() {
        String attemptId = startAttemptOnAChallengeOf("teacher-1");

        AttemptDetailResponse asOwner = attemptService.findById(attemptId, "student-1", true, false);
        AttemptDetailResponse asTeacher = attemptService.findById(attemptId, "teacher-2", false, false);

        for (AttemptDetailResponse detail : new AttemptDetailResponse[] {asOwner, asTeacher}) {
            assertEquals("Add two numbers", detail.getChallengeTitle());
            assertEquals("Read two numbers and print their sum.", detail.getStatement());
            assertNull(detail.getChallengeRepositoryUrl());
            assertNull(detail.getChallengeVersionCommitSha());
        }
    }

    @Test
    void anotherStudentCannotReadTheDetailOfAForeignAttempt() {
        String attemptId = startAttemptOnAChallengeOf("teacher-1");

        assertThrows(ar.edu.utn.frc.tup.p4.assessment.session.domain.exception
                .AssessmentAccessDeniedException.class,
                () -> attemptService.findById(attemptId, "student-2", true, false));
    }

    @Test
    void aChallengeWithoutCreatorShowsNoContentReferencesToAnyone() {
        String attemptId = startAttemptOnAChallengeOf(null);

        assertNull(attemptService.findById(attemptId, "student-1", true, false).getChallengeRepositoryUrl());
        assertNull(attemptService.findById(attemptId, "teacher-1", false, false).getChallengeRepositoryUrl());
    }

    @Test
    void rejectsQueryingANonexistentAttempt() {
        assertThrows(AttemptNotFoundException.class,
                () -> attemptService.findById("does-not-exist", "teacher-1", false, false));
    }

    @Test
    void filtersChallengesByTheAuthenticatedCreator() {
        service.create(request(), "teacher-1");
        entityManager.flush();
        service.create(request(), "teacher-2");
        entityManager.flush();

        List<PracticalChallengeSummaryResponse> ownChallenges = service.findAll("teacher-1");

        assertEquals(2, ownChallenges.size());
        assertEquals("Add two numbers", ownChallenges.get(0).getTitle());
        assertNull(ownChallenges.get(0).getTestCount());
    }

    @Test
    void requiresACreatorToListChallenges() {
        assertThrows(NullPointerException.class, () -> service.findAll(null));
    }

    @Test
    void theCreatorSeesTheContentReferenceEvenWithTheStudentRoleToo() {
        PracticalChallengeResponse created = createAndReload("teacher-1");

        PracticalChallengeResponse asProfessor = service.findById(created.getId(), "teacher-1", false);
        PracticalChallengeResponse asBoth = service.findById(created.getId(), "teacher-1", true);

        assertEquals(TEMPLATE_REPOSITORY_URL, asProfessor.getRepositoryUrl());
        assertEquals(TEMPLATE_COMMIT_SHA, asProfessor.getVersionCommitSha());
        assertEquals(TEMPLATE_REPOSITORY_URL, asBoth.getRepositoryUrl());
        assertEquals(TEMPLATE_COMMIT_SHA, asBoth.getVersionCommitSha());
    }

    @Test
    void aStudentSeesTheChallengeWithoutTheContentReference() {
        PracticalChallengeResponse created = createAndReload("teacher-1");

        PracticalChallengeResponse detail = service.findById(created.getId(), "student-1", true);

        assertEquals("Add two numbers", detail.getTitle());
        assertEquals("Read two numbers and print their sum.", detail.getStatement());
        assertNull(detail.getRepositoryUrl());
        assertNull(detail.getVersionCommitSha());
    }

    @Test
    void aCallerWithBothRolesWhoDoesNotOwnTheChallengeGetsTheStudentView() {
        PracticalChallengeResponse created = createAndReload("teacher-1");

        PracticalChallengeResponse detail = service.findById(created.getId(), "teacher-2", true);

        assertNull(detail.getRepositoryUrl());
        assertNull(detail.getVersionCommitSha());
    }

    @Test
    void anotherProfessorGetsTheSameErrorAsForAnUnknownChallenge() {
        PracticalChallengeResponse created = createAndReload("teacher-1");

        assertThrows(PracticalChallengeNotFoundException.class,
                () -> service.findById(created.getId(), "teacher-2", false));
        assertThrows(PracticalChallengeNotFoundException.class,
                () -> service.findById("does-not-exist", "teacher-2", false));
    }

    @Test
    void aChallengeWithoutOwnerIsHiddenFromProfessorsButNotFromStudents() {
        PracticalChallengeResponse created = createAndReload(null);

        assertThrows(PracticalChallengeNotFoundException.class,
                () -> service.findById(created.getId(), "teacher-1", false));
        assertNull(service.findById(created.getId(), "student-1", true).getRepositoryUrl());
    }

    @Test
    void aVariantRowTakesItsTitleFromTheEngineDataOfTheMotorId() {
        PracticalChallengeResponse base = service.create(request(), "teacher-1");

        PracticalChallengeEntity variant = PracticalChallengeEntity.builder()
                .id(UUID.randomUUID().toString())
                .challengeId(base.getId())
                .challengeType(catalog.resolveType(
                        ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, ProgrammingLanguage.JAVA))
                .statement("Variant statement")
                .repositoryUrl("https://git.test/org/variant")
                .versionCommitSha("def456")
                .userCreatorId("teacher-1")
                .creationDatetime(Instant.now())
                .version(1)
                .build();
        repository.save(variant);
        repository.flush();

        PracticalChallengeResponse detail = service.findById(variant.getId(), "teacher-1", false);
        List<PracticalChallengeSummaryResponse> summaries = service.findAll("teacher-1");
        PracticalChallengeSummaryResponse summary = summaries.stream()
                .filter(row -> row.getId().equals(base.getId()))
                .findFirst()
                .orElseThrow();

        assertEquals(variant.getId(), detail.getId());
        assertEquals(base.getTitle(), detail.getTitle());
        assertEquals(base.getTitle(), summary.getTitle());
        assertTrue(summaries.stream().noneMatch(row -> row.getId().equals(variant.getId())));
    }

    @Test
    void listingHidesVariantRowsAndCountsTheRowsOfEachPool() {
        PracticalChallengeResponse base = service.create(request(), "teacher-1");
        PracticalChallengeResponse plain = service.create(request(), "teacher-1");
        String firstVariant = saveVariant(base.getId());
        String secondVariant = saveVariant(base.getId());

        List<PracticalChallengeSummaryResponse> summaries = service.findAll("teacher-1");

        assertTrue(summaries.stream().noneMatch(row -> row.getId().equals(firstVariant)));
        assertTrue(summaries.stream().noneMatch(row -> row.getId().equals(secondVariant)));
        assertEquals(3, summaryOf(summaries, base.getId()).getVariantCount());
        assertEquals(1, summaryOf(summaries, plain.getId()).getVariantCount());
    }

    private PracticalChallengeSummaryResponse summaryOf(List<PracticalChallengeSummaryResponse> summaries,
            String id) {
        return summaries.stream().filter(row -> row.getId().equals(id)).findFirst().orElseThrow();
    }

    private String saveVariant(String motorChallengeId) {
        String id = UUID.randomUUID().toString();
        repository.save(PracticalChallengeEntity.builder()
                .id(id)
                .organizationId(TEST_ORGANIZATION_ID)
                .challengeId(motorChallengeId)
                .challengeType(catalog.resolveType(
                        ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, ProgrammingLanguage.JAVA))
                .statement("Variant statement")
                .repositoryUrl("https://git.test/org/variant-" + UUID.randomUUID())
                .versionCommitSha("def456")
                .userCreatorId("teacher-1")
                .creationDatetime(Instant.now())
                .version(1)
                .build());
        repository.flush();
        return id;
    }

    @Test
    void degradesARowWithoutEngineDataInTheListingInsteadOfTakingItAllDown() {
        service.create(request(), "teacher-1");

        PracticalChallengeEntity challengeWithoutEngineData = PracticalChallengeEntity.builder()
                .id(UUID.randomUUID().toString())
                .organizationId(TEST_ORGANIZATION_ID)
                .challengeType(catalog.resolveType(
                        ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, ProgrammingLanguage.JAVA))
                .statement("Challenge without a row in the Engine stub")
                .repositoryUrl("https://git.test/org/challenge-2")
                .versionCommitSha("ghi789")
                .userCreatorId("teacher-1")
                .creationDatetime(Instant.now())
                .version(1)
                .build();
        repository.save(challengeWithoutEngineData);
        repository.flush();

        List<PracticalChallengeSummaryResponse> summaries = service.findAll("teacher-1");

        assertEquals(3, summaries.size());
        PracticalChallengeSummaryResponse degraded = summaries.stream()
                .filter(summary -> summary.getId().equals(challengeWithoutEngineData.getId()))
                .findFirst()
                .orElseThrow();
        assertEquals(EngineStubDataResolver.FALLBACK_TITLE, degraded.getTitle());
        assertNull(degraded.getDifficulty());
    }

    @Test
    void createsTheTablesOfTheG05SectorOfTheDiagram() {
        Set<String> tables = Set.copyOf(jdbcTemplate.queryForList(
                "select table_name from information_schema.tables where table_schema = 'PUBLIC'",
                String.class
        ));

        assertTrue(tables.containsAll(Set.of(
                "LANGUAGES",
                "PROFILES",
                "CHALLENGE_TYPES",
                "PRACTICAL_CHALLENGES",
                "ATTEMPTS",
                "EXECUTIONS",
                "TEST_EXECUTIONS",
                "TEACHER_CORRECTIONS",
                "LLM_CORRECTIONS",
                "ENGINE_CORRECTIONS",
                "EVALUATION_PROFILES",
                "PROFILE_DIMENSION_WEIGHTS",
                "CORRECTION_DIMENSIONS",
                "ORIGINALITY_ALERTS"
        )));
    }

    @Test
    void createsTheChallengeMotorOwnsFromTheHandOffWhenItIsUnknownHere() {
        String challengeId = UUID.randomUUID().toString();
        when(motorAuthoringContext.fetch(eq(challengeId), any())).thenReturn(Optional.of(
                motorContext("teacher-1", "PRACTICAL")));

        PracticalChallengeResponse created = service.create(handOffRequest(challengeId), "teacher-1");

        assertEquals(challengeId, created.getId());
        assertEquals("Add two numbers", created.getTitle());
        assertEquals("", created.getStatement());
        assertEquals(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS, created.getType());
        assertEquals(ProgrammingLanguage.JAVA, created.getLanguage());
        repository.flush();
        entityManager.clear();
        assertEquals(TEMPLATE_REPOSITORY_URL, repository.findById(challengeId).orElseThrow().getRepositoryUrl());
        assertTrue(repository.existsById(challengeId));
        verify(organizationGitRepositoryConfigPort, org.mockito.Mockito.atLeastOnce()).resolve(any());
    }

    @Test
    void handOffHonorsTheTypeChosenByTheProfessorAndDefaultsTheLanguageToJava() {
        String challengeId = UUID.randomUUID().toString();
        when(motorAuthoringContext.fetch(eq(challengeId), any())).thenReturn(Optional.of(
                motorContext("teacher-1", "PRACTICAL")));

        PracticalChallengeRequest request = handOffRequest(challengeId);
        request.setType(ChallengeType.BUG_HUNTING);

        PracticalChallengeResponse created = service.create(request, "teacher-1");

        assertEquals(ChallengeType.BUG_HUNTING, created.getType());
        assertEquals(ProgrammingLanguage.JAVA, created.getLanguage());
        PracticalChallengeEntity saved = repository.findById(challengeId).orElseThrow();
        assertEquals("JAVA", saved.getChallengeType().getProfile().getLanguage().getName());
    }

    @Test
    void rejectsATypeWithoutAFlowBeforeCreatingAnyRepository() {
        PracticalChallengeRequest request = request();
        request.setType(ChallengeType.TIMED_HACKATHON);

        assertThrows(ar.edu.utn.frc.tup.p4.exceptions.UnsupportedChallengeTypeException.class,
                () -> service.create(request, "teacher-1"));

        verify(provider, never()).createTemplateRepository(any(OrganizationGitRepositoryConfig.class), any());
        verify(organizationGitRepositoryConfigPort, never()).resolve(any());
        assertFalse(repository.existsById(request.getChallengeId()));
    }

    @Test
    void rejectsAnUnsupportedTypeChosenInTheMotorHandOff() {
        String challengeId = UUID.randomUUID().toString();
        when(motorAuthoringContext.fetch(eq(challengeId), any())).thenReturn(Optional.of(
                motorContext("teacher-1", "PRACTICAL")));
        PracticalChallengeRequest request = handOffRequest(challengeId);
        request.setType(ChallengeType.TIMED_HACKATHON);

        assertThrows(ar.edu.utn.frc.tup.p4.exceptions.UnsupportedChallengeTypeException.class,
                () -> service.create(request, "teacher-1"));

        verify(provider, never()).createTemplateRepository(any(OrganizationGitRepositoryConfig.class), any());
    }

    @Test
    void theHandOffCreateIsIdempotentAndDoesNotAskMotorWhenTheChallengeAlreadyExists() {
        String challengeId = UUID.randomUUID().toString();
        service.create(challengeRequest(challengeId), "teacher-1");
        repository.flush();
        entityManager.clear();

        PracticalChallengeResponse created = service.create(handOffRequest(challengeId), "teacher-1");

        assertEquals(challengeId, created.getId());
        verify(motorAuthoringContext, never()).fetch(any(), any());
    }

    @Test
    void theHandOffOfAnExistingChallengeOfAnotherProfessorAnswersNotFound() {
        String challengeId = UUID.randomUUID().toString();
        service.create(challengeRequest(challengeId), "teacher-1");
        repository.flush();
        entityManager.clear();

        assertThrows(PracticalChallengeNotFoundException.class,
                () -> service.create(handOffRequest(challengeId), "teacher-2"));
        verify(motorAuthoringContext, never()).fetch(any(), any());
    }

    @Test
    void rejectsAHandOffOfAChallengeAuthoredByAnotherProfessor() {
        String challengeId = UUID.randomUUID().toString();
        when(motorAuthoringContext.fetch(eq(challengeId), any())).thenReturn(Optional.of(
                motorContext("teacher-2", "PRACTICAL")));

        assertThrows(MotorAuthoringContextRejectedException.class,
                () -> service.create(handOffRequest(challengeId), "teacher-1"));
    }

    @Test
    void rejectsAHandOffOfAChallengeThatIsNotPractical() {
        String challengeId = UUID.randomUUID().toString();
        when(motorAuthoringContext.fetch(eq(challengeId), any())).thenReturn(Optional.of(
                motorContext("teacher-1", "THEORETICAL")));

        assertThrows(MotorAuthoringContextRejectedException.class,
                () -> service.create(handOffRequest(challengeId), "teacher-1"));
    }

    @Test
    void failsWhenMotorDoesNotAnswerTheAuthoringContextOfAHandOff() {
        String challengeId = UUID.randomUUID().toString();
        when(motorAuthoringContext.fetch(eq(challengeId), any())).thenReturn(Optional.empty());

        assertThrows(MotorAuthoringContextUnavailableException.class,
                () -> service.create(handOffRequest(challengeId), "teacher-1"));
    }

    private MotorAuthoringContextResponse motorContext(String authorId, String type) {
        return MotorAuthoringContextResponse.builder()
                .authorId(authorId)
                .type(type)
                .title("Add two numbers")
                .difficulty(Difficulty.BASIC)
                .build();
    }

    private MotorAuthoringContextResponse motorContextOfCohort(String authorId, String type, String cohortId) {
        return MotorAuthoringContextResponse.builder()
                .authorId(authorId)
                .courseCohortId(cohortId)
                .type(type)
                .title("Add two numbers")
                .difficulty(Difficulty.BASIC)
                .build();
    }

    @Test
    void createsAVariantOfThePoolBaseWithItsOwnIdAndTheMotorIdOfTheBase() {
        PracticalChallengeResponse base = service.create(request(), "teacher-1");
        when(namingService.reserveTemplateName(any(), any(), any())).thenReturn("add-two-numbers-teacher-login-2");
        org.mockito.Mockito.clearInvocations(engineClient, motorAuthoringVerifier, provisioningDispatcher);

        PracticalChallengeResponse variant = service.createVariant(base.getId(), "teacher-1", null);
        entityManager.flush();

        PracticalChallengeEntity row = repository.findById(variant.getId()).orElseThrow();
        assertFalse(base.getId().equals(variant.getId()));
        assertEquals(base.getId(), row.getChallengeId());
        assertEquals(base.getId(), row.motorChallengeId());
        assertEquals("Read two numbers and print their sum.", row.getStatement());
        assertEquals("course-1", row.getCourseId());
        assertEquals("teacher-1", row.getUserCreatorId());
        assertEquals("add-two-numbers-teacher-login-2", row.getRepositorySlug());
        assertEquals(1, row.getVersion());
        verify(provisioningDispatcher).submitAfterCommit(variant.getId());
        verify(evaluationConfigCopier).copy(argThat(source -> base.getId().equals(source.getId())),
                argThat(copied -> variant.getId().equals(copied.getId())));
        org.mockito.Mockito.verifyNoInteractions(engineClient, motorAuthoringVerifier);
    }

    @Test
    void aVariantReceivesTheComponentsLayoutOfItsPoolBase() {
        PracticalChallengeResponse base = service.create(request(), "teacher-1");
        PracticalChallengeEntity baseRow = repository.findById(base.getId()).orElseThrow();
        org.springframework.test.util.ReflectionTestUtils.setField(baseRow, "componentsLayout", true);
        entityManager.flush();
        when(namingService.reserveTemplateName(any(), any(), any())).thenReturn("add-two-numbers-teacher-login-3");

        PracticalChallengeResponse variant = service.createVariant(base.getId(), "teacher-1", null);
        entityManager.flush();

        // A variant never decides its layout: it receives the tree of its base, so it receives its folder too.
        assertTrue(repository.findById(variant.getId()).orElseThrow().isComponentsLayout());
    }

    @Test
    void persistsTheIdeTutorialMarkOfTheRequestAndDefaultsToFalse() {
        PracticalChallengeRequest tutorial = request();
        tutorial.setIdeTutorial(true);
        PracticalChallengeResponse marked = service.create(tutorial, "teacher-1");
        PracticalChallengeResponse normal = service.create(request(), "teacher-1");
        repository.flush();
        entityManager.clear();

        assertTrue(repository.findById(marked.getId()).orElseThrow().isIdeTutorial());
        assertFalse(repository.findById(normal.getId()).orElseThrow().isIdeTutorial());
    }

    @Test
    void theHandOffTakesTheIdeTutorialMarkFromMotorAndNotFromTheRequest() {
        String tutorialId = UUID.randomUUID().toString();
        MotorAuthoringContextResponse fromMotor = motorContext("teacher-1", "PRACTICAL");
        fromMotor.setIdeTutorial(true);
        when(motorAuthoringContext.fetch(eq(tutorialId), any())).thenReturn(Optional.of(fromMotor));
        service.create(handOffRequest(tutorialId), "teacher-1");

        // The request says tutorial but Motor says normal: Motor owns the mark.
        String normalId = UUID.randomUUID().toString();
        when(motorAuthoringContext.fetch(eq(normalId), any())).thenReturn(Optional.of(
                motorContext("teacher-1", "PRACTICAL")));
        PracticalChallengeRequest claimed = handOffRequest(normalId);
        claimed.setIdeTutorial(true);
        service.create(claimed, "teacher-1");
        repository.flush();
        entityManager.clear();

        assertTrue(repository.findById(tutorialId).orElseThrow().isIdeTutorial());
        assertFalse(repository.findById(normalId).orElseThrow().isIdeTutorial());
    }

    @Test
    void aVariantInheritsTheIdeTutorialMarkOfItsBaseAndANormalOneStaysNormal() {
        PracticalChallengeRequest tutorial = request();
        tutorial.setIdeTutorial(true);
        PracticalChallengeResponse tutorialBase = service.create(tutorial, "teacher-1");
        PracticalChallengeResponse normalBase = service.create(request(), "teacher-1");
        when(namingService.reserveTemplateName(any(), any(), any())).thenReturn("variant-name-1", "variant-name-2");

        PracticalChallengeResponse ofTutorial = service.createVariant(tutorialBase.getId(), "teacher-1", null);
        PracticalChallengeResponse ofNormal = service.createVariant(normalBase.getId(), "teacher-1", null);
        entityManager.flush();

        assertTrue(repository.findById(ofTutorial.getId()).orElseThrow().isIdeTutorial());
        assertFalse(repository.findById(ofNormal.getId()).orElseThrow().isIdeTutorial());
    }

    @Test
    void aVariantOfAnotherTeachersChallengeOrAnUnknownOneIsNotFound() {
        PracticalChallengeResponse base = service.create(request(), "teacher-1");

        assertThrows(PracticalChallengeNotFoundException.class,
                () -> service.createVariant(base.getId(), "teacher-2", null));
        assertThrows(PracticalChallengeNotFoundException.class,
                () -> service.createVariant("missing-challenge", "teacher-1", null));
    }

    @Test
    void aVariantCannotBeTheBaseOfAnotherVariant() {
        PracticalChallengeResponse base = service.create(request(), "teacher-1");
        when(namingService.reserveTemplateName(any(), any(), any())).thenReturn("add-two-numbers-teacher-login-2");
        PracticalChallengeResponse variant = service.createVariant(base.getId(), "teacher-1", null);

        assertThrows(ChallengeVariantNotAllowedException.class,
                () -> service.createVariant(variant.getId(), "teacher-1", null));
    }

    @Test
    void aPublishedChallengeGetsNoPoolVariant() {
        PracticalChallengeResponse base = service.create(request(), "teacher-1");
        ar.edu.utn.frc.tup.p4.publication.application.PublicationStore store =
                org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.publication.application.PublicationStore.class);
        when(store.findLatest(base.getId())).thenReturn(java.util.Optional.of(
                org.mockito.Mockito.mock(
                        ar.edu.utn.frc.tup.p4.publication.application.PublicationStore.StoredPublication.class)));
        service.setPublications(store);
        long rowsBefore = repository.count();

        ChallengeVariantNotAllowedException rejected = assertThrows(ChallengeVariantNotAllowedException.class,
                () -> service.createVariant(base.getId(), "teacher-1", null));
        assertEquals("A published challenge cannot get pool variants: publications do not cover pools yet",
                rejected.getMessage());
        assertEquals(rowsBefore, repository.count());
    }

    @Test
    void aVariantWaitsForThePoolBaseToBeReadyWithItsVersionCommits() {
        PracticalChallengeResponse base = service.create(request(), "teacher-1");
        markPoolBaseNotReady(base.getId());
        long rowsBefore = repository.count();

        ChallengeVariantNotAllowedException rejected = assertThrows(ChallengeVariantNotAllowedException.class,
                () -> service.createVariant(base.getId(), "teacher-1", null));
        assertEquals("The pool base must be ready before variants can be created", rejected.getMessage());
        assertEquals(rowsBefore, repository.count());
    }

    @Test
    void aSokobanChallengeHasNoVariants() {
        PracticalChallengeResponse sokoban = service.create(new PracticalChallengeRequest(
                UUID.randomUUID().toString(), "Push the box", "Move the box to the target.", Difficulty.BASIC,
                ChallengeType.SOKOBAN_CODE_GATES, ProgrammingLanguage.JAVA, "course-1"), "teacher-1");

        ChallengeVariantNotAllowedException rejected = assertThrows(ChallengeVariantNotAllowedException.class,
                () -> service.createVariant(sokoban.getId(), "teacher-1", null));
        assertEquals("Sokoban challenges do not support variants", rejected.getMessage());
    }

    @Test
    void aVariantNamedLikeItsBaseIsRefusedBeforeAnyRowIsInserted() {
        PracticalChallengeResponse base = service.create(request(), "teacher-1");
        String baseSlug = repository.findById(base.getId()).orElseThrow().getRepositorySlug();
        when(namingService.reserveTemplateName(any(), any(), any())).thenReturn(baseSlug);
        long rowsBefore = repository.count();

        assertThrows(RepositoryConflictException.class,
                () -> service.createVariant(base.getId(), "teacher-1", null));
        assertEquals(rowsBefore, repository.count());
    }

    @Test
    void aFailedVariantIsLogicallyRemovedAndThePoolStopsListingIt() {
        PracticalChallengeResponse base = service.create(request(), "teacher-1");
        when(namingService.reserveTemplateName(any(), any(), any())).thenReturn("add-two-numbers-teacher-login-2");
        PracticalChallengeResponse variant = service.createVariant(base.getId(), "teacher-1", null);
        PracticalChallengeEntity row = repository.findById(variant.getId()).orElseThrow();
        org.springframework.test.util.ReflectionTestUtils.setField(row, "provisioningStatus",
                ProvisioningStatus.FAILED);
        entityManager.flush();

        service.removeVariant(base.getId(), variant.getId(), "teacher-1");
        entityManager.flush();

        PracticalChallengeEntity removed = repository.findById(variant.getId()).orElseThrow();
        assertNotNull(removed.getRemovedAt());
        assertEquals("teacher-1", removed.getRemovedBy());
        assertTrue(service.findVariants(base.getId(), "teacher-1").stream()
                .noneMatch(candidate -> candidate.getId().equals(variant.getId())));
        assertTrue(repository.findByIdWithCatalog(variant.getId()).isEmpty());
    }

    @Test
    void onlyAFailedVariantOfTheBaseCanBeRemoved() {
        PracticalChallengeResponse base = service.create(request(), "teacher-1");
        when(namingService.reserveTemplateName(any(), any(), any())).thenReturn("add-two-numbers-teacher-login-2");
        PracticalChallengeResponse variant = service.createVariant(base.getId(), "teacher-1", null);

        assertThrows(ChallengeVariantNotAllowedException.class,
                () -> service.removeVariant(base.getId(), variant.getId(), "teacher-1"));
        assertThrows(PracticalChallengeNotFoundException.class,
                () -> service.removeVariant(base.getId(), variant.getId(), "teacher-2"));
    }

    @Test
    void aVariantKeepsTheTrimmedNameItWasGivenAndTheListShowsIt() {
        PracticalChallengeResponse base = service.create(request(), "teacher-1");
        when(namingService.reserveTemplateName(any(), any(), any())).thenReturn("add-two-numbers-teacher-login-2");
        PracticalChallengeResponse named = service.createVariant(base.getId(), "teacher-1", "  With recursion ");
        when(namingService.reserveTemplateName(any(), any(), any())).thenReturn("add-two-numbers-teacher-login-3");
        PracticalChallengeResponse blank = service.createVariant(base.getId(), "teacher-1", "   ");
        entityManager.flush();

        List<ChallengeVariantResponse> pool = service.findVariants(base.getId(), "teacher-1");

        assertEquals("With recursion", repository.findById(named.getId()).orElseThrow().getVariantName());
        assertNull(repository.findById(blank.getId()).orElseThrow().getVariantName());
        assertNull(pool.get(0).getName());
        assertEquals("With recursion", pool.stream()
                .filter(row -> named.getId().equals(row.getId())).findFirst().orElseThrow().getName());
        assertNull(pool.stream()
                .filter(row -> blank.getId().equals(row.getId())).findFirst().orElseThrow().getName());
    }

    @Test
    void listsThePoolWithTheBaseFirstAndItsVariantsToTheCreatorOnly() {
        PracticalChallengeResponse base = service.create(request(), "teacher-1");
        when(namingService.reserveTemplateName(any(), any(), any())).thenReturn("add-two-numbers-teacher-login-2");
        PracticalChallengeResponse first = service.createVariant(base.getId(), "teacher-1", null);
        when(namingService.reserveTemplateName(any(), any(), any())).thenReturn("add-two-numbers-teacher-login-3");
        PracticalChallengeResponse second = service.createVariant(base.getId(), "teacher-1", null);
        entityManager.flush();

        List<ChallengeVariantResponse> pool = service.findVariants(first.getId(), "teacher-1");

        assertEquals(3, pool.size());
        assertEquals(base.getId(), pool.get(0).getId());
        assertEquals(Set.of(first.getId(), second.getId()),
                Set.of(pool.get(1).getId(), pool.get(2).getId()));
        assertTrue(pool.stream().allMatch(row -> base.getId().equals(row.getChallengeId())));
        assertThrows(PracticalChallengeNotFoundException.class,
                () -> service.findVariants(base.getId(), "teacher-2"));
    }

    @Test
    void anActiveTeacherOfTheCourseCreatesAVariantInTheirOwnName() {
        PracticalChallengeResponse base = service.create(cohortRequest(), "teacher-1");
        teachesTheCourse("teacher-2");
        when(namingService.reserveTemplateName(any(), any(), any())).thenReturn("add-two-numbers-teacher-2");

        PracticalChallengeResponse variant = service.createVariant(base.getId(), "teacher-2", null);
        entityManager.flush();

        PracticalChallengeEntity row = repository.findById(variant.getId()).orElseThrow();
        assertEquals("teacher-2", row.getUserCreatorId());
        assertEquals(base.getId(), row.motorChallengeId());
        assertEquals(TEACHING_COHORT_ID, row.getCourseCohortId());
    }

    @Test
    void aReadOnlyTeacherOfTheCourseListsThePoolButCannotCreateVariants() {
        PracticalChallengeResponse base = service.create(cohortRequest(), "teacher-1");
        when(teachingMembership.teachingMembershipOf(TEACHING_COHORT_ID, "teacher-2")).thenReturn(Optional.of(
                new TeachingMembershipPort.TeachingMembership(TEACHING_COHORT_ID, "teacher-2",
                        TeachingMembershipPort.TeachingRole.PROFESSOR_READ_ONLY)));
        long rowsBefore = repository.count();

        assertThrows(PracticalChallengeEditForbiddenException.class,
                () -> service.createVariant(base.getId(), "teacher-2", null));
        assertEquals(rowsBefore, repository.count());
        assertEquals(List.of(base.getId()), service.findVariants(base.getId(), "teacher-2").stream()
                .map(ChallengeVariantResponse::getId).toList());
    }

    @Test
    void theCreatorOfAPoolBaseCreatesVariantsOnlyWhileTeachingTheCourse() {
        PracticalChallengeResponse base = service.create(cohortRequest(), "teacher-1");
        when(teachingMembership.teachingMembershipOf(TEACHING_COHORT_ID, "teacher-1")).thenReturn(Optional.empty());

        assertThrows(PracticalChallengeNotFoundException.class,
                () -> service.createVariant(base.getId(), "teacher-1", null));

        teachesTheCourse("teacher-1");
        when(namingService.reserveTemplateName(any(), any(), any())).thenReturn("add-two-numbers-teacher-1-2");
        PracticalChallengeResponse variant = service.createVariant(base.getId(), "teacher-1", null);
        entityManager.flush();

        assertEquals("teacher-1", repository.findById(variant.getId()).orElseThrow().getUserCreatorId());
    }

    @Test
    void aProfessorOfTheCourseWhoDidNotCreateItSeesEditsAndCreatesVariants() {
        PracticalChallengeResponse created = service.create(cohortRequest(), "teacher-1");
        certifyTemplate(created.getId(), "teacher-1");
        repository.flush();
        entityManager.clear();
        teachesTheCourse("teacher-2");

        PracticalChallengeResponse detail = service.findById(created.getId(), "teacher-2", false);
        PracticalChallengeResponse updated = service.update(created.getId(),
                new PracticalChallengeUpdateRequest("Edited statement"), "teacher-2");
        when(namingService.reserveTemplateName(any(), any(), any())).thenReturn("add-two-numbers-teacher-2");
        PracticalChallengeResponse variant = service.createVariant(created.getId(), "teacher-2", null);
        entityManager.flush();

        assertEquals(TEMPLATE_REPOSITORY_URL, detail.getRepositoryUrl());
        assertEquals("Edited statement", updated.getStatement());
        assertEquals("teacher-2", repository.findById(variant.getId()).orElseThrow().getUserCreatorId());
    }

    @Test
    void aReadOnlyTeacherSeesTheChallengeWithoutItsRepositoryAndCannotEditIt() {
        PracticalChallengeResponse created = service.create(cohortRequest(), "teacher-1");
        when(teachingMembership.teachingMembershipOf(TEACHING_COHORT_ID, "teacher-2")).thenReturn(Optional.of(
                new TeachingMembershipPort.TeachingMembership(TEACHING_COHORT_ID, "teacher-2",
                        TeachingMembershipPort.TeachingRole.PROFESSOR_READ_ONLY)));

        PracticalChallengeResponse detail = service.findById(created.getId(), "teacher-2", false);

        assertNull(detail.getRepositoryUrl());
        assertThrows(PracticalChallengeEditForbiddenException.class, () -> service.update(created.getId(),
                new PracticalChallengeUpdateRequest("Edited statement"), "teacher-2"));
    }

    @Test
    void aCallerWhoDoesNotTeachTheCohortGetsNotFoundOnEveryAction() {
        PracticalChallengeResponse created = service.create(cohortRequest(), "teacher-1");
        when(teachingMembership.teachingMembershipOf(TEACHING_COHORT_ID, "outsider")).thenReturn(Optional.empty());

        assertThrows(PracticalChallengeNotFoundException.class,
                () -> service.findById(created.getId(), "outsider", false));
        assertThrows(PracticalChallengeNotFoundException.class, () -> service.update(created.getId(),
                new PracticalChallengeUpdateRequest("Edited statement"), "outsider"));
        assertThrows(PracticalChallengeNotFoundException.class,
                () -> service.createVariant(created.getId(), "outsider", null));
        assertThrows(PracticalChallengeNotFoundException.class,
                () -> service.findVariants(created.getId(), "outsider"));
    }

    @Test
    void theCohortListingShowsTheChallengesOfEveryCreatorToATeacherOfTheCohort() {
        PracticalChallengeResponse byTeacherOne = service.create(cohortRequest(), "teacher-1");
        teachesTheCourse("teacher-2");
        PracticalChallengeResponse byTeacherTwo = service.create(cohortRequest(), "teacher-2");
        entityManager.flush();
        when(teachingMembership.teachingMembershipOf(TEACHING_COHORT_ID, "outsider")).thenReturn(Optional.empty());

        List<String> listed = service.findAllOfCourse(TEACHING_COHORT_ID, "teacher-2").stream()
                .map(PracticalChallengeSummaryResponse::getId).toList();

        assertEquals(Set.of(byTeacherOne.getId(), byTeacherTwo.getId()), Set.copyOf(listed));
        assertEquals(2, listed.size());
        assertThrows(CourseAccessDeniedException.class,
                () -> service.findAllOfCourse(TEACHING_COHORT_ID, "outsider"));
    }

    @Test
    void pagedListingFiltersPoolBasesInDatabaseBeforeLimitingAndCalculatesTotalElements() {
        String teacher = "paged-teacher-" + UUID.randomUUID();
        PracticalChallengeResponse base1 = service.create(request(), teacher);
        PracticalChallengeResponse base2 = service.create(request(), teacher);
        PracticalChallengeResponse base3 = service.create(request(), teacher);
        saveVariant(base1.getId());
        saveVariant(base1.getId());
        saveVariant(base2.getId());

        ar.edu.utn.frc.tup.p4.dtos.PracticalChallengePagedResponse page0 =
                service.findPaged(teacher, 0, 2);

        assertEquals(2, page0.getContent().size());
        assertEquals(0, page0.getPage());
        assertEquals(2, page0.getSize());
        assertEquals(3L, page0.getTotalElements());
        assertEquals(2, page0.getTotalPages());
        assertFalse(page0.isLast());

        ar.edu.utn.frc.tup.p4.dtos.PracticalChallengePagedResponse page1 =
                service.findPaged(teacher, 1, 2);

        assertEquals(1, page1.getContent().size());
        assertEquals(1, page1.getPage());
        assertEquals(2, page1.getSize());
        assertEquals(3L, page1.getTotalElements());
        assertEquals(2, page1.getTotalPages());
        assertTrue(page1.isLast());

        // Verify variant counts are computed for page elements
        var summaryBase1 = page0.getContent().stream()
                .filter(s -> s.getId().equals(base1.getId()))
                .findFirst()
                .or(() -> page1.getContent().stream().filter(s -> s.getId().equals(base1.getId())).findFirst())
                .orElseThrow();
        assertEquals(3, summaryBase1.getVariantCount());
    }

    @Test
    void pagedListingOfCourseCohortChecksAccessAndFiltersPoolBases() {
        teachesTheCourse("teacher-2");
        PracticalChallengeResponse c1 = service.create(cohortRequest(), "teacher-1");
        PracticalChallengeResponse c2 = service.create(cohortRequest(), "teacher-2");
        saveVariant(c1.getId());
        entityManager.flush();
        when(teachingMembership.teachingMembershipOf(TEACHING_COHORT_ID, "outsider")).thenReturn(Optional.empty());

        assertThrows(CourseAccessDeniedException.class,
                () -> service.findPagedOfCourse(TEACHING_COHORT_ID, "outsider", 0, 10));

        ar.edu.utn.frc.tup.p4.dtos.PracticalChallengePagedResponse response =
                service.findPagedOfCourse(TEACHING_COHORT_ID, "teacher-2", 0, 10);

        assertEquals(2, response.getContent().size());
        assertEquals(2L, response.getTotalElements());
        assertEquals(1, response.getTotalPages());
        assertTrue(response.isLast());
    }

    @Test
    void pagedListingBeyondAvailablePagesReturnsEmptyContent() {
        String teacher = "paged-empty-" + UUID.randomUUID();
        service.create(request(), teacher);

        ar.edu.utn.frc.tup.p4.dtos.PracticalChallengePagedResponse emptyPage =
                service.findPaged(teacher, 5, 10);

        assertTrue(emptyPage.getContent().isEmpty());
        assertEquals(5, emptyPage.getPage());
        assertEquals(10, emptyPage.getSize());
        assertEquals(1L, emptyPage.getTotalElements());
        assertEquals(1, emptyPage.getTotalPages());
        assertTrue(emptyPage.isLast());
    }

    @Test
    void aStudentNeverGetsTheContentReferenceOfACohortChallengeAndTheCourseIsNotAsked() {
        PracticalChallengeResponse created = service.create(cohortRequest(), "teacher-1");
        org.mockito.Mockito.clearInvocations(teachingMembership);

        PracticalChallengeResponse detail = service.findById(created.getId(), "student-1", true);

        assertNull(detail.getRepositoryUrl());
        assertNull(detail.getVersionCommitSha());
        verify(teachingMembership, never()).teachingMembershipOf(any(), any());
    }

    @Test
    void aCohortChallengeCannotBeCreatedByACallerWhoOnlyReadsTheCohort() {
        when(teachingMembership.teachingMembershipOf(TEACHING_COHORT_ID, "teacher-3")).thenReturn(Optional.of(
                new TeachingMembershipPort.TeachingMembership(TEACHING_COHORT_ID, "teacher-3",
                        TeachingMembershipPort.TeachingRole.PROFESSOR_READ_ONLY)));
        long rowsBefore = repository.count();

        assertThrows(MotorAuthoringContextRejectedException.class,
                () -> service.create(cohortRequest(), "teacher-3"));
        assertEquals(rowsBefore, repository.count());
    }

    @Test
    void aHandOffToACohortAcceptsACoTeacherWhoEditsIt() {
        String challengeId = UUID.randomUUID().toString();
        when(motorAuthoringContext.fetch(eq(challengeId), any())).thenReturn(Optional.of(
                motorContextOfCohort("teacher-1", "PRACTICAL", TEACHING_COHORT_ID)));
        teachesTheCourse("teacher-2");

        PracticalChallengeResponse created = service.create(handOffRequest(challengeId), "teacher-2");
        entityManager.flush();

        PracticalChallengeEntity row = repository.findById(created.getId()).orElseThrow();
        assertEquals("teacher-2", row.getUserCreatorId());
        assertEquals(TEACHING_COHORT_ID, row.getCourseCohortId());
    }

    @Test
    void aHandOffTakesTheCohortOfMotorsContextWhenTheRequestNamesNone() {
        String challengeId = UUID.randomUUID().toString();
        when(motorAuthoringContext.fetch(eq(challengeId), any())).thenReturn(Optional.of(
                motorContextOfCohort("teacher-1", "PRACTICAL", TEACHING_COHORT_ID)));
        teachesTheCourse("teacher-1");

        PracticalChallengeResponse created = service.create(handOffRequest(challengeId), "teacher-1");
        entityManager.flush();

        assertEquals(TEACHING_COHORT_ID, repository.findById(created.getId()).orElseThrow().getCourseCohortId());
    }

    @Test
    void aHandOffRejectsARequestNamingAnotherCohortThanMotorsContext() {
        String challengeId = UUID.randomUUID().toString();
        when(motorAuthoringContext.fetch(eq(challengeId), any())).thenReturn(Optional.of(
                motorContextOfCohort("teacher-1", "PRACTICAL", TEACHING_COHORT_ID)));
        teachesTheCourse("teacher-1");
        PracticalChallengeRequest request = handOffRequest(challengeId);
        request.setCourseCohortId("another-cohort");

        assertThrows(MotorAuthoringContextRejectedException.class, () -> service.create(request, "teacher-1"));
    }

    @Test
    void aHandOffToACohortIsRefusedToAReadOnlyTeacher() {
        String challengeId = UUID.randomUUID().toString();
        when(motorAuthoringContext.fetch(eq(challengeId), any())).thenReturn(Optional.of(
                motorContextOfCohort("teacher-1", "PRACTICAL", TEACHING_COHORT_ID)));
        when(teachingMembership.teachingMembershipOf(TEACHING_COHORT_ID, "teacher-2")).thenReturn(Optional.of(
                new TeachingMembershipPort.TeachingMembership(TEACHING_COHORT_ID, "teacher-2",
                        TeachingMembershipPort.TeachingRole.PROFESSOR_READ_ONLY)));

        assertThrows(MotorAuthoringContextRejectedException.class,
                () -> service.create(handOffRequest(challengeId), "teacher-2"));
        assertFalse(repository.existsById(challengeId));
    }

    @Test
    void aCallerWhoNeitherCreatedNorTeachesTheCourseGetsNotFoundForVariants() {
        PracticalChallengeResponse base = service.create(cohortRequest(), "teacher-1");
        when(teachingMembership.teachingMembershipOf(TEACHING_COHORT_ID, "teacher-3")).thenReturn(Optional.empty());
        long rowsBefore = repository.count();

        assertThrows(PracticalChallengeNotFoundException.class,
                () -> service.createVariant(base.getId(), "teacher-3", null));
        assertThrows(PracticalChallengeNotFoundException.class,
                () -> service.findVariants(base.getId(), "teacher-3"));
        assertEquals(rowsBefore, repository.count());
    }

    @Test
    void aBaseOfAnotherOrganizationAnswersTheNormalNotFoundForVariants() {
        PracticalChallengeResponse base = service.create(request(), "teacher-1");
        org.mockito.Mockito.doThrow(new ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException())
                .when(organizationAccess).requireChallenge(any());
        long rowsBefore = repository.count();

        assertThrows(ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException.class,
                () -> service.createVariant(base.getId(), "teacher-1", null));
        assertThrows(ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException.class,
                () -> service.findVariants(base.getId(), "teacher-1"));
        assertEquals(rowsBefore, repository.count());
    }

    @Test
    void aVariantTakesTheOrganizationOfItsPersistedBase() {
        PracticalChallengeResponse base = service.create(request(), "teacher-1");
        when(namingService.reserveTemplateName(any(), any(), any())).thenReturn("add-two-numbers-teacher-login-3");

        PracticalChallengeResponse variant = service.createVariant(base.getId(), "teacher-1", null);
        entityManager.flush();

        assertEquals(TEST_ORGANIZATION_ID, repository.findById(variant.getId()).orElseThrow().getOrganizationId());
    }

    @Test
    void anActiveTeacherOfTheCourseListsThePoolWithTheVariantsOfEveryTeacher() {
        PracticalChallengeResponse base = service.create(cohortRequest(), "teacher-1");
        teachesTheCourse("teacher-2");
        when(namingService.reserveTemplateName(any(), any(), any())).thenReturn("add-two-numbers-teacher-2");
        PracticalChallengeResponse variant = service.createVariant(base.getId(), "teacher-2", null);
        entityManager.flush();

        List<String> fromBase = service.findVariants(base.getId(), "teacher-2").stream()
                .map(ChallengeVariantResponse::getId).toList();
        List<String> fromVariant = service.findVariants(variant.getId(), "teacher-1").stream()
                .map(ChallengeVariantResponse::getId).toList();

        assertEquals(List.of(base.getId(), variant.getId()), fromBase);
        assertEquals(fromBase, fromVariant);
    }

    @Test
    void variantCountIncludesTheVariantsCreatedByOtherTeachersOfTheCourse() {
        PracticalChallengeResponse base = service.create(cohortRequest(), "teacher-1");
        teachesTheCourse("teacher-2");
        when(namingService.reserveTemplateName(any(), any(), any())).thenReturn("add-two-numbers-teacher-2");
        service.createVariant(base.getId(), "teacher-2", null);
        entityManager.flush();

        List<PracticalChallengeSummaryResponse> summaries = service.findAll("teacher-1");

        assertEquals(2, summaryOf(summaries, base.getId()).getVariantCount());
        assertTrue(service.findAll("teacher-2").isEmpty());
    }

    /** Makes the caller an active professor of the teaching cohort. */
    private void teachesTheCourse(String callerId) {
        when(teachingMembership.teachingMembershipOf(TEACHING_COHORT_ID, callerId)).thenReturn(Optional.of(
                new TeachingMembershipPort.TeachingMembership(TEACHING_COHORT_ID, callerId,
                        TeachingMembershipPort.TeachingRole.PROFESSOR)));
    }

    private PracticalChallengeRequest cohortRequest() {
        PracticalChallengeRequest request = request();
        request.setCourseCohortId(TEACHING_COHORT_ID);
        return request;
    }

    private PracticalChallengeRequest challengeRequest(String challengeId) {
        return new PracticalChallengeRequest(
                challengeId,
                "Add two numbers",
                "Read two numbers and print their sum.",
                Difficulty.BASIC,
                ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS,
                ProgrammingLanguage.JAVA,
                "course-1"
        );
    }

    private PracticalChallengeRequest handOffRequest(String challengeId) {
        return PracticalChallengeRequest.builder()
                .challengeId(challengeId)
                .courseId("course-1")
                .build();
    }

    private PracticalChallengeRequest request() {
        return new PracticalChallengeRequest(
                UUID.randomUUID().toString(),
                "Add two numbers",
                "Read two numbers and print their sum.",
                Difficulty.BASIC,
                ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS,
                ProgrammingLanguage.JAVA,
                "course-1"
        );
    }

    private String startAttemptOnAChallengeOf(String creatorId) {
        String seeder = creatorId == null ? SEED_TEACHER : creatorId;
        PracticalChallengeResponse challenge = service.create(request(), seeder);
        certifyTemplate(challenge.getId(), seeder);
        if (creatorId == null) {
            removeCreator(challenge.getId());
        }
        AttemptResponse started = attemptService.start(
                new AttemptCreateRequest(UUID.randomUUID().toString(), challenge.getId(), "student-1", "0d4680bb-8249-4c33-b468-307b55bd0031", null),
                null);
        attemptRepository.flush();
        entityManager.clear();
        return started.getId();
    }

    private void certifyTemplate(String challengeId, String creatorId) {
        workspaceService.syncTemplate(challengeId, creatorId,
                List.of(new WorkspaceFile("template/starter/Main.java", "class Main {}"),
                        new WorkspaceFile("template/tests/public/MainTest.java", "class MainTest {}")),
                List.of(), "Save content", null, java.util.Map.of("refs/heads/main", "0".repeat(40),
                        "refs/heads/tests", "0".repeat(40)));
    }

    private PracticalChallengeResponse createAndReload(String creatorId) {
        String seeder = creatorId == null ? SEED_TEACHER : creatorId;
        PracticalChallengeResponse created = service.create(request(), seeder);
        certifyTemplate(created.getId(), seeder);
        if (creatorId == null) {
            removeCreator(created.getId());
        }
        repository.flush();
        entityManager.clear();
        return created;
    }

    /** Leaves a challenge without creator, so it has no owner; only the seeding writes need an editor. */
    private void removeCreator(String challengeId) {
        entityManager.flush();
        entityManager.createQuery("update PracticalChallengeEntity c set c.userCreatorId = null where c.id = :id")
                .setParameter("id", challengeId)
                .executeUpdate();
        entityManager.clear();
    }

    /** Puts a pool base back in PROVISIONING, without the version commits a finished run records. */
    private void markPoolBaseNotReady(String challengeId) {
        entityManager.createQuery("update PracticalChallengeEntity c set c.provisioningStatus = :status, "
                        + "c.versionCommitSha = null, c.testsVersionCommitSha = null where c.id = :id")
                .setParameter("status", ProvisioningStatus.PROVISIONING)
                .setParameter("id", challengeId)
                .executeUpdate();
        entityManager.flush();
        entityManager.clear();
    }

    private int countRows(String table) {
        Integer count = jdbcTemplate.queryForObject("select count(*) from " + table, Integer.class);
        return count == null ? 0 : count;
    }
}
