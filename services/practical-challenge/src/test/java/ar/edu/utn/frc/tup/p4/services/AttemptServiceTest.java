package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.AiPolicy;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.StudentKeyMode;
import ar.edu.utn.frc.tup.p4.assistant.domain.StudentKeyModeSource;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptMode;
import ar.edu.utn.frc.tup.p4.assessment.access.application.TeachingCourseAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineException;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineService;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringBaselineException;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringBaselineService;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import org.springframework.http.HttpStatus;
import ar.edu.utn.frc.tup.p4.assessment.session.application.AttemptIdentityFenceService;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AttemptTechnicallyAbortedException;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AttemptAbortFenceEntity;
import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.dtos.AttemptCreateRequest;
import ar.edu.utn.frc.tup.p4.dtos.AttemptDetailResponse;
import ar.edu.utn.frc.tup.p4.dtos.AttemptFinalizedResponse;
import ar.edu.utn.frc.tup.p4.dtos.AttemptProvisioningStatusResponse;
import ar.edu.utn.frc.tup.p4.dtos.AttemptResponse;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.InlineGradingVersionEntity;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enginestub.EngineStubDataResolver;
import ar.edu.utn.frc.tup.p4.enginestub.StubEngineChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.inline.application.InlineGradingVersionService;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidAttemptCohortException;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.AttemptTemplateBindingJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ChallengePoolDrawJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ReferenceSolutionJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.application.port.BaseTemplateResolver;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;
import ar.edu.utn.frc.tup.p4.workspace.application.port.CourseGitConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.application.port.StudentIdentityProvider;
import ar.edu.utn.frc.tup.p4.workspace.domain.AttemptRepositoryName;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.StudentIdentity;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ChallengeTemplateNotReadyException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.StudentGitNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.StudentIdentityUnavailableException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.AttemptProvisioningDispatcher;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.AttemptProvisioningProperties;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.AttemptProvisioningWaiter;

import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AttemptServiceTest {

    private static final String STUDENT_ID = "student-in-payload";
    private static final String CALLER_ID = "attempts-microservice";
    private static final String MOTOR_COURSE_ID = "0d4680bb-8249-4c33-b468-307b55bd0031";
    private static final String EXPLICIT_COHORT_ID = "b1e2c3d4-0003-4a00-8000-000000000003";
    private static final String REPOSITORY_URL ="https://git.test/org/student-repository";
    private static final String TEMPLATE_REPOSITORY = "https://git.test/org/challenge-template";
    private static final String VERSION_SHA = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb";

    private static final UUID ORGANIZATION_ID = UUID.fromString("7e570000-0000-4000-8000-000000000001");

    private AttemptJpaRepository attemptRepository;
    private PracticalChallengeJpaRepository challengeRepository;
    private EngineStubDataResolver engineStubResolver;
    private CourseGitConfigPort courseGitConfigPort;
    private BaseTemplateResolver baseTemplateResolver;
    private GitCourseConfig courseConfig;
    private AttemptService service;
    private AttemptProvisioningWaiter waiter;
    private AttemptProvisioningDispatcher dispatcher;
    private StudentIdentityProvider studentIdentityProvider;
    private final Map<String, AttemptEntity> stored = new HashMap<>();
    private AttemptTemplateBindingService templateBindings;
    private RepositoryNamingService namingService;
    private TeachingCourseAccessPolicy teachingAccess;
    private LlmGradingVersionService llmGradingVersions;
    private TeachingMembershipPort teachingMemberships;

    @BeforeEach
    void setUp() {
        attemptRepository = mock(AttemptJpaRepository.class);
        challengeRepository = mock(PracticalChallengeJpaRepository.class);
        engineStubResolver = mock(EngineStubDataResolver.class);
        when(engineStubResolver.resolveFromBatchOrFallback(any(), any())).thenReturn(
                StubEngineChallengeEntity.builder().id("challenge-1").title("Add two numbers").build());
        courseGitConfigPort = mock(CourseGitConfigPort.class);
        baseTemplateResolver = new BaseTemplateResolver();
        templateBindings = mock(AttemptTemplateBindingService.class);
        org.mockito.Mockito.lenient().when(templateBindings.sourceFor(any(), any()))
                .thenReturn(AttemptTemplateBindingService.AttemptTemplateSource.CURRENT);
        namingService = mock(RepositoryNamingService.class);
        when(namingService.reserveAttemptName(any(), any(), any(), any())).thenReturn(
                new AttemptRepositoryName("add-two-numbers-professor-12345678-1", 1));
        waiter = mock(AttemptProvisioningWaiter.class);
        when(waiter.await(any())).thenReturn(new AttemptProvisioningWaiter.Outcome(
                ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus.READY, null));
        stored.clear();
        teachingAccess = mock(TeachingCourseAccessPolicy.class);
        teachingMemberships = mock(TeachingMembershipPort.class);
        llmGradingVersions = mock(LlmGradingVersionService.class);
        when(llmGradingVersions.persistNewAttempt(any())).thenAnswer(invocation -> attemptRepository.save(invocation.getArgument(0)));
        when(llmGradingVersions.persistNewAttempt(any(), any())).thenAnswer(invocation -> attemptRepository.save(invocation.getArgument(0)));
        when(llmGradingVersions.persistNewInlineAttempt(any(), any()))
                .thenAnswer(invocation -> attemptRepository.saveAndFlush(invocation.getArgument(0)));
        dispatcher = mock(AttemptProvisioningDispatcher.class);
        studentIdentityProvider = mock(StudentIdentityProvider.class);
        when(studentIdentityProvider.studentIdentityFor(any(), any())).thenAnswer(invocation ->
                StudentIdentity.of("12345678", invocation.getArgument(0), "student@example.edu", "42"));
        when(templateBindings.templateVersion(any())).thenAnswer(invocation ->
                ((AttemptEntity) invocation.getArgument(0)).getPracticalChallenge().getVersionCommitSha());
        service = new AttemptService(attemptRepository, challengeRepository, engineStubResolver,
                courseGitConfigPort, baseTemplateResolver, new WorkspaceGitProperties(), templateBindings,
                namingService, studentIdentityProvider, new AttemptReadAccessPolicy(teachingAccess),
                new TransactionTemplate(mock(PlatformTransactionManager.class)),
                dispatcher, waiter, new AttemptProvisioningProperties(), llmGradingVersions,
                new ChallengePoolDrawService(challengeRepository, attemptRepository,
                    mock(ChallengePoolDrawJpaRepository.class), completeContent(),
                    mock(ObjectProvider.class), mock(ObjectProvider.class),
                    mock(PlatformTransactionManager.class),
                    new Random(0)),
                new ChallengeAccessPolicy(new RequestTeachingMemberships(teachingMemberships)));

        courseConfig = new GitCourseConfig(GitProviderType.GITHUB, "org", "https://api.github.com");
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder()
                .id("challenge-1")
                .organizationId(ORGANIZATION_ID)
                .courseId("course-1")
                .challengeType(ChallengeTypeEntity.builder().id("type-1").build())
                .repositoryUrl("https://git.test/org/challenge-template")
                .versionCommitSha("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa")
                .sanitizedTemplateCommitSha("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa")
                .statement("statement")
                .creationDatetime(Instant.now())
                .version(1)
                .build();
        when(challengeRepository.findByIdWithType("challenge-1")).thenReturn(Optional.of(challenge));
        when(courseGitConfigPort.findByCourseId("course-1")).thenReturn(Optional.of(courseConfig));
        when(courseGitConfigPort.findByCohortId(any(), any())).thenReturn(Optional.of(courseConfig));
        when(courseGitConfigPort.findByCohortId(any())).thenReturn(Optional.of(courseConfig));
        when(attemptRepository.save(any())).thenAnswer(invocation -> {
            AttemptEntity attempt = invocation.getArgument(0);
            stored.put(attempt.getId(), attempt);
            return attempt;
        });
        when(attemptRepository.findByIdWithChallenge(any())).thenAnswer(invocation -> Optional
                .ofNullable(stored.get(invocation.<String>getArgument(0))));
        when(engineStubResolver.resolveOrThrow("challenge-1")).thenReturn(
                StubEngineChallengeEntity.builder().id("challenge-1").title("Add two numbers").build());
    }

    @Test
    void anAbortedAttemptReplayIsReportedAndNeverRequeued() {
        AttemptEntity existing = AttemptEntity.builder()
                .id("attempt-aborted")
                .practicalChallenge(PracticalChallengeEntity.builder().id("challenge-1").courseId("course-1").build())
                .studentId(STUDENT_ID)
                .courseCohortId("cohort-1")
                .creationDatetime(Instant.now())
                .provisioningStatus(ProvisioningStatus.FAILED)
                .build();
        existing.recordTechnicalAbort("abort-key", "PREPARATION_TIMEOUT", Instant.now(), "technical-abort");
        stored.put("attempt-aborted", existing);

        assertThatThrownBy(() -> service.start(new AttemptCreateRequest("attempt-aborted", "challenge-1", STUDENT_ID,
                "cohort-1"), CALLER_ID)).isInstanceOf(AttemptTechnicallyAbortedException.class);
        verify(attemptRepository, never()).requeueFailed(any(), any(), any(), any());
    }

    @Test
    void newAttemptIsBoundToTheDrawnVariantAndValidatesIt() {
        PracticalChallengeEntity base = pooledRow("pool-base", null);
        PracticalChallengeEntity variant = pooledRow("pool-variant-1", "pool-base");
        when(challengeRepository.findByIdWithType("pool-base")).thenReturn(Optional.of(base));
        when(challengeRepository.findPoolCandidates("pool-base", "cohort-1", "type-1",
                ProvisioningStatus.READY, ORGANIZATION_ID)).thenReturn(List.of(variant));
        when(engineStubResolver.resolveOrThrow("pool-base")).thenReturn(
                StubEngineChallengeEntity.builder().id("pool-base").title("Pool").build());

        service.start(new AttemptCreateRequest("attempt-pool-1", "pool-base", STUDENT_ID,
                MOTOR_COURSE_ID, null), CALLER_ID);

        AttemptEntity saved = stored.get("attempt-pool-1");
        assertThat(saved.getPracticalChallenge()).isSameAs(variant);
        assertThat(saved.motorChallengeId()).isEqualTo("pool-base");
        assertThat(saved.getDrawnFromChallengeId()).isEqualTo("pool-base");
        assertThat(saved.getDrawnAt()).isNotNull();
        assertThat(saved.getPoolRevision()).isEqualTo("pool-variant-1");
        assertThat(saved.getStatementAtStart()).isEqualTo("statement");
        assertThat(saved.getChallengeShaAtStart()).isEqualTo("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa");
        verify(templateBindings).prepare(eq(variant), any(), any());
        verify(templateBindings, never()).prepare(eq(base), any(), any());
    }

    @Test
    void aReplayOfAnExistingAttemptDoesNotDrawAgain() {
        PracticalChallengeEntity base = pooledRow("pool-base", null);
        PracticalChallengeEntity variant = pooledRow("pool-variant-1", "pool-base");
        AttemptEntity existing = AttemptEntity.builder()
                .id("attempt-pool-2")
                .practicalChallenge(variant)
                .studentId(STUDENT_ID)
                .courseCohortId("cohort-1")
                .creationDatetime(Instant.now())
                .drawnFromChallengeId("pool-base")
                .drawnAt(Instant.now())
                .poolRevision("pool-variant-1")
                .build();
        stored.put("attempt-pool-2", existing);
        when(challengeRepository.findByIdWithType("pool-base")).thenReturn(Optional.of(base));
        when(engineStubResolver.resolveOrThrow("pool-base")).thenReturn(
                StubEngineChallengeEntity.builder().id("pool-base").title("Pool").build());

        service.start(new AttemptCreateRequest("attempt-pool-2", "pool-base", STUDENT_ID,
                MOTOR_COURSE_ID, null), CALLER_ID);

        assertThat(stored.get("attempt-pool-2")).isSameAs(existing);
        verify(challengeRepository, never()).findPoolCandidates(any(), any(), any(), any(), any());
        verify(templateBindings, never()).prepare(any(), any(), any());
    }

    /** A provider whose workspace reports every authoring content as complete. */
    @SuppressWarnings("unchecked")
    private static ObjectProvider<WorkspaceService> completeContent() {
        WorkspaceService workspace = mock(WorkspaceService.class);
        when(workspace.isContentComplete(any())).thenReturn(true);
        ObjectProvider<WorkspaceService> provider = mock(ObjectProvider.class);
        when(provider.getObject()).thenReturn(workspace);
        return provider;
    }

    private static PracticalChallengeEntity pooledRow(String id, String motorChallengeId) {
        return PracticalChallengeEntity.builder()
                .id(id)
                .organizationId(ORGANIZATION_ID)
                .challengeId(motorChallengeId)
                .courseId("course-1")
                .courseCohortId("cohort-1")
                .challengeType(ChallengeTypeEntity.builder().id("type-1").build())
                .repositoryUrl("https://git.test/org/" + id + "-template")
                .versionCommitSha("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa")
                .sanitizedTemplateCommitSha("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa")
                .statement("statement")
                .creationDatetime(Instant.now())
                .version(1)
                .build();
    }

    @Test
    void startsAnInlineAttemptWithoutARepositoryAndPinsItsGradingVersion() {
        PracticalChallengeEntity bugHunting = PracticalChallengeEntity.builder().id("challenge-2").courseId("course-1")
                .challengeType(ChallengeTypeEntity.builder().id("java-bug-hunting-v1").build())
                .repositoryUrl("https://git.test/org/bug-template").versionCommitSha("bug-sha").statement("Find it")
                .creationDatetime(Instant.now()).version(1).build();
        when(challengeRepository.findByIdWithType("challenge-2")).thenReturn(Optional.of(bugHunting));
        when(engineStubResolver.resolveOrThrow("challenge-2")).thenReturn(
                StubEngineChallengeEntity.builder().id("challenge-2").title("Find the bug").build());
        when(attemptRepository.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
        ar.edu.utn.frc.tup.p4.inline.application.InlineGradingVersionService versions =
                mock(ar.edu.utn.frc.tup.p4.inline.application.InlineGradingVersionService.class);
        java.util.UUID versionId = java.util.UUID.randomUUID();
        when(versions.resolve(bugHunting, ar.edu.utn.frc.tup.p4.enums.ChallengeType.BUG_HUNTING)).thenReturn(
                ar.edu.utn.frc.tup.p4.entities.InlineGradingVersionEntity.builder().id(versionId).build());
        service.setInlineGradingVersions(versions);

        AttemptResponse response = service.start(new AttemptCreateRequest("attempt-9", "challenge-2", STUDENT_ID,
                MOTOR_COURSE_ID, null), CALLER_ID);

        assertThat(response.getId()).isEqualTo("attempt-9");
        ArgumentCaptor<AttemptEntity> saved = ArgumentCaptor.forClass(AttemptEntity.class);
        verify(attemptRepository).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getRepositoryUrl()).isNull();
        assertThat(saved.getValue().getInlineGradingVersionId()).isEqualTo(versionId);
        assertThat(saved.getValue().answersInDatabase()).isTrue();
        assertThat(saved.getValue().getStatementAtStart()).isEqualTo("Find it");
        assertThat(saved.getValue().getChallengeShaAtStart()).isEqualTo("bug-sha");
        // The synchronous opening does not opt in: the attempt is open at once, as before.
        assertThat(saved.getValue().requiresActivation()).isFalse();
        assertThat(saved.getValue().getAbsoluteDeadline()).isNull();
        verify(templateBindings, never()).prepare(any(), any(), any());
    }

    @Test
    void anInlineAttemptTheMotorOpensAsynchronouslyWaitsForItsActivation() {
        PracticalChallengeEntity bugHunting = PracticalChallengeEntity.builder().id("challenge-2").courseId("course-1")
                .challengeType(ChallengeTypeEntity.builder().id("java-bug-hunting-v1").build())
                .repositoryUrl("https://git.test/org/bug-template").versionCommitSha("bug-sha").statement("Find it")
                .creationDatetime(Instant.now()).version(1).build();
        when(challengeRepository.findByIdWithType("challenge-2")).thenReturn(Optional.of(bugHunting));
        when(engineStubResolver.resolveOrThrow("challenge-2")).thenReturn(
                StubEngineChallengeEntity.builder().id("challenge-2").title("Find the bug").build());
        when(attemptRepository.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
        InlineGradingVersionService versions = mock(InlineGradingVersionService.class);
        when(versions.resolve(bugHunting, ar.edu.utn.frc.tup.p4.enums.ChallengeType.BUG_HUNTING)).thenReturn(
                InlineGradingVersionEntity.builder().id(UUID.randomUUID()).build());
        service.setInlineGradingVersions(versions);
        Instant absoluteDeadline = Instant.now().plus(Duration.ofDays(3));

        service.start(AttemptCreateRequest.builder().attemptId("attempt-async-inline")
                .practicalChallengeId("challenge-2").studentId(STUDENT_ID).courseCohortId(MOTOR_COURSE_ID)
                .activationRequired(true).absoluteDeadline(absoluteDeadline).build(), CALLER_ID);

        ArgumentCaptor<AttemptEntity> saved = ArgumentCaptor.forClass(AttemptEntity.class);
        verify(attemptRepository).saveAndFlush(saved.capture());
        AttemptEntity attempt = saved.getValue();
        assertThat(attempt.answersInDatabase()).isTrue();
        assertThat(attempt.requiresActivation()).isTrue();
        assertThat(attempt.awaitsActivation()).isTrue();
        assertThat(attempt.getAbsoluteDeadline()).isEqualTo(absoluteDeadline);
        // The academic deadline is not known before the activation the Motor sends.
        assertThat(attempt.getDeadline()).isNull();
    }

    @Test
    void persistsTheCourseSectionPerAttemptAndLeavesItNullWhenAbsent() {
        service.start(AttemptCreateRequest.builder().attemptId("attempt-section")
                .practicalChallengeId("challenge-1").studentId(STUDENT_ID).courseCohortId(MOTOR_COURSE_ID)
                .courseSectionId("9a1d3c52-7f10-4b8e-a2c4-5d6e7f809102").build(), CALLER_ID);
        service.start(AttemptCreateRequest.builder().attemptId("attempt-no-section")
                .practicalChallengeId("challenge-1").studentId(STUDENT_ID).courseCohortId(MOTOR_COURSE_ID)
                .build(), CALLER_ID);

        assertThat(stored.get("attempt-section").getCourseSectionId()).isEqualTo("9a1d3c52-7f10-4b8e-a2c4-5d6e7f809102");
        assertThat(stored.get("attempt-no-section").getCourseSectionId()).isNull();
    }

    @Test
    void repositoryAttemptPropagatesAiRolesAndDoesNotDeriveLlmAllowed() {
        service.start(AttemptCreateRequest.builder().attemptId("attempt-roles")
                .practicalChallengeId("challenge-1").studentId(STUDENT_ID).courseCohortId(MOTOR_COURSE_ID)
                .aiRoles(List.of("CORRECTOR")).build(), CALLER_ID);
        service.start(AttemptCreateRequest.builder().attemptId("attempt-roles-allowed")
                .practicalChallengeId("challenge-1").studentId(STUDENT_ID).courseCohortId(MOTOR_COURSE_ID)
                .llmAllowed(true).aiRoles(List.of("TUTOR")).build(), CALLER_ID);

        verify(llmGradingVersions).persistNewAttempt(any(), eq(List.of("CORRECTOR")));
        verify(llmGradingVersions).persistNewAttempt(any(), eq(List.of("TUTOR")));
        assertThat(stored.get("attempt-roles").isLlmAllowed()).isFalse();
        assertThat(stored.get("attempt-roles-allowed").isLlmAllowed()).isTrue();
    }

    @Test
    void inlineAttemptWithAiRolesPersistsWithoutThrowingAndStaysInternal() {
        PracticalChallengeEntity bugHunting = PracticalChallengeEntity.builder().id("challenge-2").courseId("course-1")
                .challengeType(ChallengeTypeEntity.builder().id("java-bug-hunting-v1").build())
                .repositoryUrl("https://git.test/org/bug-template").versionCommitSha("bug-sha").statement("Find it")
                .creationDatetime(Instant.now()).version(1).build();
        when(challengeRepository.findByIdWithType("challenge-2")).thenReturn(Optional.of(bugHunting));
        when(engineStubResolver.resolveOrThrow("challenge-2")).thenReturn(
                StubEngineChallengeEntity.builder().id("challenge-2").title("Find the bug").build());
        when(attemptRepository.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
        InlineGradingVersionService versions = mock(InlineGradingVersionService.class);
        when(versions.resolve(bugHunting, ChallengeType.BUG_HUNTING)).thenReturn(
                InlineGradingVersionEntity.builder().id(UUID.randomUUID()).build());
        service.setInlineGradingVersions(versions);

        for (List<String> roles : List.<List<String>>of(List.of("CORRECTOR"), List.of(), List.of("TUTOR"))) {
            service.start(AttemptCreateRequest.builder().attemptId("attempt-inline-" + roles.hashCode())
                    .practicalChallengeId("challenge-2").studentId(STUDENT_ID).courseId(MOTOR_COURSE_ID)
                    .aiRoles(roles).build(), CALLER_ID);
        }

        ArgumentCaptor<AttemptEntity> saved = ArgumentCaptor.forClass(AttemptEntity.class);
        verify(llmGradingVersions, times(3)).persistNewInlineAttempt(saved.capture(), any());
        assertThat(saved.getAllValues()).allSatisfy(attempt -> {
            assertThat(attempt.answersInDatabase()).isTrue();
            assertThat(attempt.getGradingEvaluator()).isEqualTo(
                    ar.edu.utn.frc.tup.p4.enums.GradingEvaluator.INTERNAL);
            assertThat(attempt.isLlmAllowed()).isFalse();
        });
    }

    private PracticalChallengeEntity sqlChallenge() {
        PracticalChallengeEntity sql = PracticalChallengeEntity.builder().id("challenge-sql").courseId("course-1")
                .challengeType(ChallengeTypeEntity.builder().id("sql-sql-query-v1").build())
                .organizationId(ORGANIZATION_ID).repositoryUrl("https://git.test/org/sql-template")
                .versionCommitSha("b".repeat(40)).sanitizedTemplateCommitSha("b".repeat(40)).statement("Query it")
                .creationDatetime(Instant.now()).version(1).build();
        when(challengeRepository.findByIdWithType("challenge-sql")).thenReturn(Optional.of(sql));
        when(engineStubResolver.resolveOrThrow("challenge-sql")).thenReturn(
                StubEngineChallengeEntity.builder().id("challenge-sql").title("Query").build());
        return sql;
    }

    @Test
    void anSqlAttemptAnsweredInGitIsProvisionedAndPinsTheAnswerKey() {
        PracticalChallengeEntity sql = sqlChallenge();
        java.util.UUID versionId = java.util.UUID.randomUUID();
        ar.edu.utn.frc.tup.p4.sql.git.SqlGitAttemptPlanner planner =
                mock(ar.edu.utn.frc.tup.p4.sql.git.SqlGitAttemptPlanner.class);
        when(planner.bindingFor(sql, ar.edu.utn.frc.tup.p4.enums.ChallengeType.SQL_QUERY)).thenReturn(Optional.of(
                new ar.edu.utn.frc.tup.p4.sql.git.SqlGitBinding(versionId, "solution.sql")));
        service.setSqlGitAttempts(planner);

        service.start(new AttemptCreateRequest("attempt-sql", "challenge-sql", STUDENT_ID, MOTOR_COURSE_ID, null),
                CALLER_ID, true);

        AttemptEntity started = stored.get("attempt-sql");
        assertThat(started.getProvisioningStatus()).isEqualTo(ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus.PROVISIONING);
        assertThat(started.getInlineGradingVersionId()).isEqualTo(versionId);
        assertThat(started.getAnswerSource()).isEqualTo(ar.edu.utn.frc.tup.p4.enums.AttemptAnswerSource.GIT);
        assertThat(started.getOrganizationId()).isEqualTo(ORGANIZATION_ID);
        assertThat(started.answersInGitWithPinnedKey()).isTrue();
        assertThat(started.answersInDatabase()).isFalse();
        verify(templateBindings).prepare(any(), any(), any());
        verify(attemptRepository, never()).saveAndFlush(any(AttemptEntity.class));
    }

    @Test
    void anSqlAttemptThePlannerLeavesInlineKeepsTheBrowserFlow() {
        PracticalChallengeEntity sql = sqlChallenge();
        ar.edu.utn.frc.tup.p4.sql.git.SqlGitAttemptPlanner planner =
                mock(ar.edu.utn.frc.tup.p4.sql.git.SqlGitAttemptPlanner.class);
        when(planner.bindingFor(sql, ar.edu.utn.frc.tup.p4.enums.ChallengeType.SQL_QUERY)).thenReturn(Optional.empty());
        service.setSqlGitAttempts(planner);
        when(attemptRepository.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
        ar.edu.utn.frc.tup.p4.inline.application.InlineGradingVersionService versions =
                mock(ar.edu.utn.frc.tup.p4.inline.application.InlineGradingVersionService.class);
        when(versions.resolve(sql, ar.edu.utn.frc.tup.p4.enums.ChallengeType.SQL_QUERY)).thenReturn(
                ar.edu.utn.frc.tup.p4.entities.InlineGradingVersionEntity.builder().id(java.util.UUID.randomUUID())
                        .build());
        service.setInlineGradingVersions(versions);

        service.start(new AttemptCreateRequest("attempt-sql", "challenge-sql", STUDENT_ID, MOTOR_COURSE_ID, null),
                CALLER_ID);

        ArgumentCaptor<AttemptEntity> saved = ArgumentCaptor.forClass(AttemptEntity.class);
        verify(attemptRepository).saveAndFlush(saved.capture());
        assertThat(saved.getValue().answersInDatabase()).isTrue();
        assertThat(saved.getValue().getAnswerSource()).isEqualTo(ar.edu.utn.frc.tup.p4.enums.AttemptAnswerSource.INLINE);
        verify(templateBindings, never()).prepare(any(), any(), any());
    }

    @Test
    void answersAContextRaceThatFailedWhileWaitingAsAContextChange() {
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder().id("challenge-context")
                .courseId("course-1")
                .challengeType(ChallengeTypeEntity.builder().id("java-algorithms-auto-tests-v1").build())
                .statement("statement")
                .repositoryUrl("https://git.test/org/challenge-context")
                .versionCommitSha("a".repeat(40))
                .sanitizedTemplateCommitSha("a".repeat(40))
                .creationDatetime(Instant.now()).version(1).build();
        when(challengeRepository.findByIdWithType("challenge-context")).thenReturn(Optional.of(challenge));
        when(waiter.await(any())).thenReturn(new AttemptProvisioningWaiter.Outcome(
                ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus.FAILED,
                ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode.PRACTICAL_ATTEMPT_CONTEXT_CHANGED.code()));

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.start(new AttemptCreateRequest(
                "attempt-context", "challenge-context", STUDENT_ID, MOTOR_COURSE_ID, null), CALLER_ID))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.exceptions.AttemptContextChangedException.class);
    }

    @Test
    void refusesAnInlineAttemptWhenTheInlineModuleIsAbsent() {
        PracticalChallengeEntity completion = PracticalChallengeEntity.builder().id("challenge-3").courseId("course-1")
                .challengeType(ChallengeTypeEntity.builder().id("java-code-completion-v1").build())
                .statement("Complete it").creationDatetime(Instant.now()).version(1).build();
        when(challengeRepository.findByIdWithType("challenge-3")).thenReturn(Optional.of(completion));

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.start(new AttemptCreateRequest("attempt-8",
                "challenge-3", STUDENT_ID, MOTOR_COURSE_ID, null), CALLER_ID)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void startUsesTheStudentIdOfThePayloadAndTheProvisionedRepositoryUrl() {
        AttemptCreateRequest request = new AttemptCreateRequest("attempt-1", "challenge-1", STUDENT_ID,
                "0d4680bb-8249-4c33-b468-307b55bd0031", "requested-sha-1");

        AttemptResponse response = service.start(request, CALLER_ID);

        assertThat(response.getId()).isEqualTo("attempt-1");
        AttemptEntity startedAttempt = stored.get("attempt-1");
        assertThat(startedAttempt.getRepositoryName()).isEqualTo("add-two-numbers-professor-12345678-1");
        assertThat(startedAttempt.getAttemptOrdinal()).isOne();
        assertThat(response.getVersionCommitSha()).isEqualTo("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa");
        assertThat(response.getRequestedCourseId()).isEqualTo("0d4680bb-8249-4c33-b468-307b55bd0031");
        assertThat(response.getRequestedTemplateCommitSha()).isEqualTo("requested-sha-1");

        ArgumentCaptor<AttemptEntity> savedAttempt = ArgumentCaptor.forClass(AttemptEntity.class);
        verify(attemptRepository).save(savedAttempt.capture());
        assertThat(savedAttempt.getValue().getStudentId()).isEqualTo(STUDENT_ID);
        assertThat(savedAttempt.getValue().getOrganizationId()).isEqualTo(ORGANIZATION_ID);
        assertThat(savedAttempt.getValue().getRepositoryUrl()).isNull();
        assertThat(savedAttempt.getValue().getRequestedCourseId()).isEqualTo("0d4680bb-8249-4c33-b468-307b55bd0031");
        assertThat(savedAttempt.getValue().getRequestedTemplateCommitSha()).isEqualTo("requested-sha-1");

        assertThat(savedAttempt.getValue().getStudentLegajo()).isEqualTo("12345678");
    }

    @Test
    void refusesAWorkspaceAttemptTheBugFixRunDoesNotAllow() {
        BugFixBaselineService baselines = mock(BugFixBaselineService.class);
        service.setBugFixBaselines(baselines);
        BugFixBaselineException notReady = new BugFixBaselineException(HttpStatus.CONFLICT,
                PracticalErrorCode.PRACTICAL_BUG_FIX_BASELINE_NOT_READY, "still running");
        doThrow(notReady).when(baselines).requireReadyFor(any(), any(), any());
        AttemptCreateRequest request = new AttemptCreateRequest("attempt-1", "challenge-1", STUDENT_ID,
                "0d4680bb-8249-4c33-b468-307b55bd0031", "requested-sha-1");

        assertThatThrownBy(() -> service.start(request, CALLER_ID)).isSameAs(notReady);
        verify(attemptRepository, never()).save(any(AttemptEntity.class));
    }

    @Test
    void refusesAWorkspaceAttemptTheRefactoringRunDoesNotAllow() {
        RefactoringBaselineService baselines = mock(RefactoringBaselineService.class);
        service.setRefactoringBaselines(baselines);
        RefactoringBaselineException notReady = new RefactoringBaselineException(HttpStatus.CONFLICT,
                PracticalErrorCode.PRACTICAL_REFACTORING_BASELINE_NOT_READY, "still running");
        doThrow(notReady).when(baselines).requireReadyFor(any(), any(), any());
        AttemptCreateRequest request = new AttemptCreateRequest("attempt-1", "challenge-1", STUDENT_ID,
                "0d4680bb-8249-4c33-b468-307b55bd0031", "requested-sha-1");

        assertThatThrownBy(() -> service.start(request, CALLER_ID)).isSameAs(notReady);
        verify(attemptRepository, never()).save(any(AttemptEntity.class));
    }

    @Test
    void startsAWorkspaceAttemptTheRefactoringRunAllows() {
        RefactoringBaselineService baselines = mock(RefactoringBaselineService.class);
        service.setRefactoringBaselines(baselines);
        AttemptCreateRequest request = new AttemptCreateRequest("attempt-1", "challenge-1", STUDENT_ID,
                "0d4680bb-8249-4c33-b468-307b55bd0031", "requested-sha-1");

        assertThat(service.start(request, CALLER_ID).getId()).isEqualTo("attempt-1");
        verify(baselines).requireReadyFor(any(), any(), any());
    }

    @Test
    void startsAWorkspaceAttemptTheBugFixRunAllows() {
        BugFixBaselineService baselines = mock(BugFixBaselineService.class);
        service.setBugFixBaselines(baselines);
        AttemptCreateRequest request = new AttemptCreateRequest("attempt-1", "challenge-1", STUDENT_ID,
                "0d4680bb-8249-4c33-b468-307b55bd0031", "requested-sha-1");

        assertThat(service.start(request, CALLER_ID).getId()).isEqualTo("attempt-1");
        verify(baselines).requireReadyFor(any(), any(), any());
    }

    @Test
    void startKeepsTheDeadlineMotorSentAndNoneWhenItSentNone() {
        Instant deadline = Instant.parse("2999-01-01T12:00:00Z");
        AttemptCreateRequest withDeadline = AttemptCreateRequest.builder().attemptId("attempt-1")
                .practicalChallengeId("challenge-1").studentId(STUDENT_ID).courseId(MOTOR_COURSE_ID).deadline(deadline).build();

        service.start(withDeadline, CALLER_ID);
        service.start(new AttemptCreateRequest("attempt-2", "challenge-1", STUDENT_ID, MOTOR_COURSE_ID, null), CALLER_ID);

        ArgumentCaptor<AttemptEntity> saved = ArgumentCaptor.forClass(AttemptEntity.class);
        verify(attemptRepository, times(2)).save(saved.capture());
        assertThat(saved.getAllValues().get(0).getDeadline()).isEqualTo(deadline);
        assertThat(saved.getAllValues().get(1).getDeadline()).isNull();
    }

    @Test
    void startAcceptsAnAttemptWithoutARequestedReference() {
        AttemptCreateRequest request = new AttemptCreateRequest("attempt-1", "challenge-1", STUDENT_ID, MOTOR_COURSE_ID);

        AttemptResponse response = service.start(request, CALLER_ID);

        assertThat(response.getRequestedCourseId()).isNull();
        assertThat(response.getRequestedTemplateCommitSha()).isNull();
    }

    @Test
    void listsOnlyTheCallersOrganizationWhenMultiOrgModeIsEnabled() {
        OrganizationAccess organizationAccess = mock(OrganizationAccess.class);
        when(organizationAccess.isMultiOrgMode()).thenReturn(true);
        when(organizationAccess.currentPersonOrganization()).thenReturn(ORGANIZATION_ID);
        when(attemptRepository.findAllByStudentIdAndOrganizationIdOrderByCreationDatetimeDesc(
                STUDENT_ID, ORGANIZATION_ID)).thenReturn(List.of());
        when(engineStubResolver.resolveBatch(List.of())).thenReturn(Map.of());
        service.setOrganizationAccess(organizationAccess);

        assertThat(service.findAll(STUDENT_ID, true, false)).isEmpty();

        verify(attemptRepository).findAllByStudentIdAndOrganizationIdOrderByCreationDatetimeDesc(
                STUDENT_ID, ORGANIZATION_ID);
        verify(attemptRepository, never()).findAllByStudentIdOrderByCreationDatetimeDesc(STUDENT_ID);
    }

    @Test
    void aProfessorListsForeignAttemptsWhenMultiOrgIsOff() {
        when(attemptRepository.findAllByOrderByCreationDatetimeDesc())
                .thenReturn(List.of(attemptOf("attempt-foreign", "another-student", "cohort-1")));
        when(engineStubResolver.resolveBatch(any())).thenReturn(Map.of());

        List<AttemptResponse> attempts = service.findAll("teacher-1", false, false);

        assertThat(attempts).extracting(AttemptResponse::getId).containsExactly("attempt-foreign");
        verify(attemptRepository).findAllByOrderByCreationDatetimeDesc();
        verify(attemptRepository, never()).findAllByStudentIdOrderByCreationDatetimeDesc("teacher-1");
    }

    @Test
    void aShadowProfessorKeepsTheLegacyFullListing() {
        OrganizationAccess organizationAccess = mock(OrganizationAccess.class);
        when(organizationAccess.isMultiOrgMode()).thenReturn(false);
        service.setOrganizationAccess(organizationAccess);
        when(attemptRepository.findAllByOrderByCreationDatetimeDesc())
                .thenReturn(List.of(attemptOf("attempt-foreign", "another-student", "cohort-1")));
        when(engineStubResolver.resolveBatch(any())).thenReturn(Map.of());

        List<AttemptResponse> attempts = service.findAll("teacher-1", false, false);

        assertThat(attempts).extracting(AttemptResponse::getId).containsExactly("attempt-foreign");
        verify(organizationAccess, never()).currentPersonOrganization();
        verify(attemptRepository, never()).findAllByStudentIdOrderByCreationDatetimeDesc("teacher-1");
    }

    @Test
    void aStudentOnlyCallerListsOnlyTheirOwnAttemptsWhenMultiOrgIsOff() {
        when(attemptRepository.findAllByStudentIdOrderByCreationDatetimeDesc(STUDENT_ID))
                .thenReturn(List.of(attemptOf("attempt-own", STUDENT_ID, "cohort-1")));
        when(engineStubResolver.resolveBatch(any())).thenReturn(Map.of());

        List<AttemptResponse> attempts = service.findAll(STUDENT_ID, true, false);

        assertThat(attempts).extracting(AttemptResponse::getId).containsExactly("attempt-own");
        verify(attemptRepository, never()).findAllByOrderByCreationDatetimeDesc();
    }

    @Test
    void aServiceCallerListsEveryAttemptWithoutATenantLookup() {
        OrganizationAccess organizationAccess = mock(OrganizationAccess.class);
        when(organizationAccess.isMultiOrgMode()).thenReturn(true);
        service.setOrganizationAccess(organizationAccess);
        when(attemptRepository.findAllByOrderByCreationDatetimeDesc())
                .thenReturn(List.of(attemptOf("attempt-any", "another-student", "cohort-1")));
        when(engineStubResolver.resolveBatch(any())).thenReturn(Map.of());

        List<AttemptResponse> attempts = service.findAll(CALLER_ID, false, true);

        assertThat(attempts).extracting(AttemptResponse::getId).containsExactly("attempt-any");
        verify(organizationAccess, never()).currentPersonOrganization();
    }

    @Test
    void aProfessorOnMultiOrgListsOnlyAttemptsHeTeaches() {
        OrganizationAccess organizationAccess = mock(OrganizationAccess.class);
        when(organizationAccess.isMultiOrgMode()).thenReturn(true);
        when(organizationAccess.currentPersonOrganization()).thenReturn(ORGANIZATION_ID);
        AttemptEntity taught = attemptOf("attempt-taught", "another-student", "cohort-taught");
        AttemptEntity alsoTaught = attemptOf("attempt-also-taught", "third-student", "cohort-taught");
        when(attemptRepository.findDistinctCohortsByOrganizationId(ORGANIZATION_ID))
                .thenReturn(List.of("cohort-taught", "cohort-foreign"));
        when(attemptRepository.findTeacherAttempts(ORGANIZATION_ID, List.of("cohort-taught")))
                .thenReturn(List.of(taught, alsoTaught));
        when(teachingAccess.isActiveTeacherOf("teacher-1", "cohort-taught")).thenReturn(true);
        when(teachingAccess.isActiveTeacherOf("teacher-1", "cohort-foreign")).thenReturn(false);
        when(engineStubResolver.resolveBatch(any())).thenReturn(Map.of());
        service.setOrganizationAccess(organizationAccess);

        List<AttemptResponse> attempts = service.findAll("teacher-1", false, false);

        assertThat(attempts).extracting(AttemptResponse::getId).containsExactly("attempt-taught", "attempt-also-taught");
        verify(teachingAccess).isActiveTeacherOf("teacher-1", "cohort-taught");
        verify(teachingAccess).isActiveTeacherOf("teacher-1", "cohort-foreign");
        verify(attemptRepository, never()).findAllByOrganizationIdOrderByCreationDatetimeDesc(ORGANIZATION_ID);
    }

    @Test
    void startDerivesTheCohortFromMotorsCourseIdWhenNoCohortIsSent() {
        AttemptCreateRequest motorRequest = AttemptCreateRequest.builder().attemptId("attempt-1")
                .practicalChallengeId("challenge-1").studentId(STUDENT_ID).courseId(MOTOR_COURSE_ID).build();

        AttemptResponse response = service.start(motorRequest, CALLER_ID);

        assertThat(response.getRequestedCourseId()).isEqualTo(MOTOR_COURSE_ID);
        ArgumentCaptor<AttemptEntity> saved = ArgumentCaptor.forClass(AttemptEntity.class);
        verify(attemptRepository).save(saved.capture());
        assertThat(saved.getValue().getCourseCohortId()).isEqualTo(MOTOR_COURSE_ID);
        assertThat(saved.getValue().getRequestedCourseId()).isEqualTo(MOTOR_COURSE_ID);
    }

    @Test
    void startKeepsTheExplicitCohortOverMotorsCourseId() {
        AttemptCreateRequest request = AttemptCreateRequest.builder().attemptId("attempt-1")
                .practicalChallengeId("challenge-1").studentId(STUDENT_ID)
                .courseCohortId(EXPLICIT_COHORT_ID).courseId(MOTOR_COURSE_ID).build();

        service.start(request, CALLER_ID);

        ArgumentCaptor<AttemptEntity> saved = ArgumentCaptor.forClass(AttemptEntity.class);
        verify(attemptRepository).save(saved.capture());
        assertThat(saved.getValue().getCourseCohortId()).isEqualTo(EXPLICIT_COHORT_ID);
        assertThat(saved.getValue().getRequestedCourseId()).isEqualTo(MOTOR_COURSE_ID);
    }

    @Test
    void startRejectsACourseIdThatIsNotAUuidWhenThereIsNoCohort() {
        AttemptCreateRequest request = new AttemptCreateRequest("attempt-1", "challenge-1", STUDENT_ID,
                "requested-course-1", null);

        assertThatThrownBy(() -> service.start(request, CALLER_ID))
                .isInstanceOf(InvalidAttemptCohortException.class);

        verifyNoInteractions(challengeRepository, templateBindings);
        verify(attemptRepository, never()).save(any(AttemptEntity.class));
    }

    @Test
    void startRejectsARequestWithNeitherCohortNorCourseId() {
        AttemptCreateRequest request = new AttemptCreateRequest("attempt-1", "challenge-1", STUDENT_ID);

        assertThatThrownBy(() -> service.start(request, CALLER_ID))
                .isInstanceOf(InvalidAttemptCohortException.class);

        verifyNoInteractions(challengeRepository, templateBindings);
        verify(attemptRepository, never()).save(any(AttemptEntity.class));
    }

    @Test
    void startResolvesTheGitConfigurationByTheAttemptCohortWhenTheChallengeHasNone() {
        when(courseGitConfigPort.findByCourseId("course-1")).thenReturn(Optional.empty());
        AttemptCreateRequest motorRequest = AttemptCreateRequest.builder().attemptId("attempt-1")
                .practicalChallengeId("challenge-1").studentId(STUDENT_ID).courseId(MOTOR_COURSE_ID).build();

        service.start(motorRequest, CALLER_ID);

        verify(courseGitConfigPort).findByCohortId(eq(MOTOR_COURSE_ID), eq(ORGANIZATION_ID));
    }

    @Test
    void resolvesTheCourseGitConfigurationBeforeTheStudentIdentity() {
        service.start(new AttemptCreateRequest("attempt-1", "challenge-1", STUDENT_ID, MOTOR_COURSE_ID, null),
                CALLER_ID);

        InOrder order = inOrder(courseGitConfigPort, studentIdentityProvider);
        order.verify(courseGitConfigPort).findByCohortId(eq(MOTOR_COURSE_ID), any());
        order.verify(studentIdentityProvider).studentIdentityFor(eq(STUDENT_ID), any());
    }

    @Test
    void refusesAStudentWithoutTheCourseProviderGitAccountBeforeAnyWrite() {
        when(studentIdentityProvider.studentIdentityFor(eq(STUDENT_ID), any()))
                .thenReturn(new StudentIdentity("12345678", null, null, null));

        assertThatThrownBy(() -> service.start(
                new AttemptCreateRequest("attempt-1", "challenge-1", STUDENT_ID, MOTOR_COURSE_ID, null), CALLER_ID))
                .isInstanceOfSatisfying(StudentGitNotConfiguredException.class, exception -> {
                    assertThat(exception.providerType()).isEqualTo(GitProviderType.GITHUB);
                    assertThat(exception.providerSlug()).isEqualTo("github");
                });

        verify(attemptRepository, never()).save(any(AttemptEntity.class));
        verify(dispatcher, never()).submitAfterCommit(any());
        verify(templateBindings, never()).ensureCertified(any());
        verify(templateBindings, never()).prepare(any(), any(), any());
    }

    @Test
    void refusesAnAttemptWithoutACertifiedSanitizedTemplateBeforeAnyWrite() {
        when(challengeRepository.findByIdWithType("challenge-1"))
                .thenReturn(Optional.of(challengeWith("version-sha", null)));

        assertThatThrownBy(() -> serviceWithRealBindings(new BaseTemplateResolver()).start(
                new AttemptCreateRequest("attempt-1", "challenge-1", STUDENT_ID, MOTOR_COURSE_ID, null), CALLER_ID))
                .isInstanceOf(ChallengeTemplateNotReadyException.class);

        verify(attemptRepository, never()).save(any(AttemptEntity.class));
        verify(llmGradingVersions, never()).persistNewAttempt(any());
        verify(dispatcher, never()).submitAfterCommit(any());
    }

    @Test
    void refusesAnAttemptWhoseSanitizedCertificateIsStaleBeforeAnyWrite() {
        when(challengeRepository.findByIdWithType("challenge-1"))
                .thenReturn(Optional.of(challengeWith("version-sha", "stale-sanitized-sha")));

        assertThatThrownBy(() -> serviceWithRealBindings(new BaseTemplateResolver()).start(
                new AttemptCreateRequest("attempt-1", "challenge-1", STUDENT_ID, MOTOR_COURSE_ID, null), CALLER_ID))
                .isInstanceOf(ChallengeTemplateNotReadyException.class);

        verify(attemptRepository, never()).save(any(AttemptEntity.class));
        verify(llmGradingVersions, never()).persistNewAttempt(any());
        verify(dispatcher, never()).submitAfterCommit(any());
    }

    @Test
    void resolvesTheCertifiedSanitizedCommitOnTheRequestThread() {
        when(challengeRepository.findByIdWithType("challenge-1"))
                .thenReturn(Optional.of(challengeWith("certified-sha", "certified-sha")));
        BaseTemplateResolver resolver = spy(new BaseTemplateResolver());

        serviceWithRealBindings(resolver).start(
                new AttemptCreateRequest("attempt-1", "challenge-1", STUDENT_ID, MOTOR_COURSE_ID, null), CALLER_ID);

        verify(resolver).resolve(eq("https://git.test/org/challenge-template"), eq("certified-sha"),
                any(), any(), any());
        verify(attemptRepository).save(any());
    }

    @Test
    void reportsTheMissingCourseGitConfigurationBeforeTheStudentIdentity() {
        when(courseGitConfigPort.findByCohortId(any(), any())).thenReturn(Optional.empty());
        when(courseGitConfigPort.findByCohortId(any())).thenReturn(Optional.empty());
        when(courseGitConfigPort.findByCourseId(any())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.start(
                new AttemptCreateRequest("attempt-1", "challenge-1", STUDENT_ID, MOTOR_COURSE_ID, null), CALLER_ID))
                .isInstanceOf(WorkspaceNotConfiguredException.class);

        verifyNoInteractions(studentIdentityProvider);
        verify(templateBindings, never()).ensureCertified(any());
        verify(templateBindings, never()).prepare(any(), any(), any());
        verify(attemptRepository, never()).save(any(AttemptEntity.class));
        verify(dispatcher, never()).submitAfterCommit(any());
    }

    @Test
    void keepsAUsersDependencyFailureApartFromAMissingStudentAccount() {
        when(studentIdentityProvider.studentIdentityFor(eq(STUDENT_ID), any()))
                .thenThrow(new StudentIdentityUnavailableException("The Users student identity is unavailable"));

        assertThatThrownBy(() -> service.start(
                new AttemptCreateRequest("attempt-1", "challenge-1", STUDENT_ID, MOTOR_COURSE_ID, null), CALLER_ID))
                .isInstanceOf(StudentIdentityUnavailableException.class);

        verify(attemptRepository, never()).save(any(AttemptEntity.class));
        verify(dispatcher, never()).submitAfterCommit(any());
    }

    @Test
    void aNewWorkspaceAttemptDeniesLlmWhenTheRequestOmitsThePermission() {
        AttemptCreateRequest request = AttemptCreateRequest.builder().attemptId("attempt-1")
                .practicalChallengeId("challenge-1").studentId(STUDENT_ID).courseId(MOTOR_COURSE_ID).build();

        service.start(request, CALLER_ID);

        ArgumentCaptor<AttemptEntity> saved = ArgumentCaptor.forClass(AttemptEntity.class);
        verify(attemptRepository).save(saved.capture());
        assertThat(saved.getValue().isLlmAllowed()).isFalse();
    }

    @Test
    void aNewWorkspaceAttemptHonorsExplicitTrueAndFalse() {
        service.start(AttemptCreateRequest.builder().attemptId("attempt-true")
                .practicalChallengeId("challenge-1").studentId(STUDENT_ID).courseId(MOTOR_COURSE_ID)
                .llmAllowed(true).build(), CALLER_ID);
        service.start(AttemptCreateRequest.builder().attemptId("attempt-false")
                .practicalChallengeId("challenge-1").studentId(STUDENT_ID).courseId(MOTOR_COURSE_ID)
                .llmAllowed(false).build(), CALLER_ID);

        ArgumentCaptor<AttemptEntity> saved = ArgumentCaptor.forClass(AttemptEntity.class);
        verify(attemptRepository, times(2)).save(saved.capture());
        assertThat(saved.getAllValues().get(0).isLlmAllowed()).isTrue();
        assertThat(saved.getAllValues().get(1).isLlmAllowed()).isFalse();
    }

    @Test
    void anEngineThatSendsAgentAndAssessmentFreezesBothInTheAttemptAndTheExchangeReturnsThem() {
        service.start(AttemptCreateRequest.builder().attemptId("attempt-agent")
                .practicalChallengeId("challenge-1").studentId(STUDENT_ID).courseId(MOTOR_COURSE_ID)
                .llmAllowed(true).aiPolicy("AGENT").attemptMode("ASSESSMENT").build(), CALLER_ID);

        ArgumentCaptor<AttemptEntity> saved = ArgumentCaptor.forClass(AttemptEntity.class);
        verify(attemptRepository).save(saved.capture());
        AttemptEntity attempt = saved.getValue();
        assertThat(attempt.getAiPolicy()).isEqualTo("AGENT");
        assertThat(attempt.getAttemptMode()).isEqualTo("ASSESSMENT");
        assertThat(AiPolicy.of(attempt)).isEqualTo("AGENT");
        assertThat(AttemptMode.of(attempt.getAttemptMode())).isEqualTo(AttemptMode.ASSESSMENT);
    }

    @Test
    void anOldEngineWithoutThePolicyDerivesItFromLlmAllowedAndIsPractice() {
        service.start(AttemptCreateRequest.builder().attemptId("attempt-old-true")
                .practicalChallengeId("challenge-1").studentId(STUDENT_ID).courseId(MOTOR_COURSE_ID)
                .llmAllowed(true).build(), CALLER_ID);
        service.start(AttemptCreateRequest.builder().attemptId("attempt-old-false")
                .practicalChallengeId("challenge-1").studentId(STUDENT_ID).courseId(MOTOR_COURSE_ID)
                .llmAllowed(false).build(), CALLER_ID);

        ArgumentCaptor<AttemptEntity> saved = ArgumentCaptor.forClass(AttemptEntity.class);
        verify(attemptRepository, times(2)).save(saved.capture());
        assertThat(saved.getAllValues().get(0).getAiPolicy()).isEqualTo("SOCRATIC_TUTOR");
        assertThat(saved.getAllValues().get(1).getAiPolicy()).isEqualTo("NONE");
        assertThat(saved.getAllValues()).extracting(AttemptEntity::getAttemptMode).containsOnly("PRACTICE");
    }

    @Test
    void anUnknownPolicyFailsClosedAndAPolicyIsCappedWhenTheLlmIsNotAllowed() {
        service.start(AttemptCreateRequest.builder().attemptId("attempt-unknown")
                .practicalChallengeId("challenge-1").studentId(STUDENT_ID).courseId(MOTOR_COURSE_ID)
                .llmAllowed(true).aiPolicy("SUPERVISOR").attemptMode("EXAM").build(), CALLER_ID);
        service.start(AttemptCreateRequest.builder().attemptId("attempt-capped")
                .practicalChallengeId("challenge-1").studentId(STUDENT_ID).courseId(MOTOR_COURSE_ID)
                .llmAllowed(false).aiPolicy("AGENT").build(), CALLER_ID);

        ArgumentCaptor<AttemptEntity> saved = ArgumentCaptor.forClass(AttemptEntity.class);
        verify(attemptRepository, times(2)).save(saved.capture());
        assertThat(saved.getAllValues().get(0).getAiPolicy()).isEqualTo("NONE");
        assertThat(saved.getAllValues().get(0).getAttemptMode()).isEqualTo("ASSESSMENT");
        assertThat(saved.getAllValues().get(1).getAiPolicy()).isEqualTo("NONE");
    }

    private AttemptEntity startWithStudentKey(String policy, String mode, StudentKeyModeSource source) {
        service.setStudentKeyModes(source);
        service.start(AttemptCreateRequest.builder().attemptId("attempt-byok-" + policy + mode)
                .practicalChallengeId("challenge-1").studentId(STUDENT_ID).courseId(MOTOR_COURSE_ID)
                .courseCohortId(EXPLICIT_COHORT_ID).llmAllowed(true).aiPolicy(policy).attemptMode(mode).build(),
                CALLER_ID);
        ArgumentCaptor<AttemptEntity> saved = ArgumentCaptor.forClass(AttemptEntity.class);
        verify(attemptRepository).save(saved.capture());
        return saved.getValue();
    }

    @Test
    void aPracticeAttemptWithAnAssistantFreezesTheStudentKeyModeOfTheCourse() {
        StudentKeyModeSource source = mock(StudentKeyModeSource.class);
        when(source.practiceMode(ORGANIZATION_ID, EXPLICIT_COHORT_ID)).thenReturn(StudentKeyMode.STUDENT_ONLY);

        AttemptEntity attempt = startWithStudentKey("ASSISTED", "PRACTICE", source);

        assertThat(attempt.getStudentKeyMode()).isEqualTo("STUDENT_ONLY");
        verify(source).practiceMode(ORGANIZATION_ID, EXPLICIT_COHORT_ID);
    }

    @Test
    void anAssessmentOrAPolicyWithoutAnAssistantNeverAsksTheCourseAndStaysSystemOnly() {
        StudentKeyModeSource source = mock(StudentKeyModeSource.class);
        when(source.practiceMode(any(), any())).thenReturn(StudentKeyMode.STUDENT_ONLY);

        assertThat(startWithStudentKey("AGENT", "ASSESSMENT", source).getStudentKeyMode())
                .isEqualTo("SYSTEM_ONLY");
        verify(source, never()).practiceMode(any(), any());
    }

    @Test
    void aSocraticTutorPracticeAttemptNeverAsksTheCourse() {
        StudentKeyModeSource source = mock(StudentKeyModeSource.class);
        when(source.practiceMode(any(), any())).thenReturn(StudentKeyMode.STUDENT_ONLY);

        assertThat(startWithStudentKey("SOCRATIC_TUTOR", "PRACTICE", source).getStudentKeyMode())
                .isEqualTo("SYSTEM_ONLY");
        verify(source, never()).practiceMode(any(), any());
    }

    @Test
    void aFailureOfTheCourseQueryStillOpensTheAttemptUnresolved() {
        StudentKeyModeSource source = mock(StudentKeyModeSource.class);
        when(source.practiceMode(any(), any())).thenThrow(new IllegalStateException("llm down"));

        AttemptEntity attempt = startWithStudentKey("ASSISTED", "PRACTICE", source);

        assertThat(attempt.getStudentKeyMode()).isEqualTo("UNRESOLVED");
    }

    @Test
    void anAttemptWithoutTheCourseQueryWiredStaysUnresolved() {
        assertThat(startWithStudentKey("ASSISTED", "PRACTICE", null).getStudentKeyMode()).isEqualTo("UNRESOLVED");
    }

    @Test
    void anAttemptWithoutAnExplicitModeNeverQueriesTheCourse() {
        StudentKeyModeSource source = mock(StudentKeyModeSource.class);
        assertThat(startWithStudentKey("ASSISTED", null, source).getStudentKeyMode()).isEqualTo("SYSTEM_ONLY");
        verify(source, never()).practiceMode(any(), any());
    }

    @Test
    void openingCapturesCapsIndependentlyOfLaterChallengeChanges() {
        PracticalChallengeEntity challenge = challengeRepository.findByIdWithType("challenge-1").orElseThrow();
        challenge.updateAssistantTokenCaps(100, 200, 300, "author", java.time.Instant.now());
        AttemptEntity attempt = startWithStudentKey("ASSISTED", "PRACTICE", null);
        challenge.updateAssistantTokenCaps(400, 500, 600, "author", java.time.Instant.now());
        assertThat(attempt.getSocraticTutorMaxTokens()).isEqualTo(100);
        assertThat(attempt.getAssistedMaxTokens()).isEqualTo(200);
        assertThat(attempt.getAgentMaxTokens()).isEqualTo(300);
    }

    @Test
    void openingFreezesTheUsageBudgetOfAWorkspaceAttemptAndLaterChallengeChangesDoNotReachIt() {
        PracticalChallengeEntity challenge = challengeRepository.findByIdWithType("challenge-1").orElseThrow();
        challenge.updateAssistantUsageBudget(5, "author", java.time.Instant.now());
        AttemptEntity attempt = startWithStudentKey("ASSISTED", "PRACTICE", null);
        challenge.updateAssistantUsageBudget(9, "author", java.time.Instant.now());
        assertThat(attempt.getAssistantMaxTurns()).isEqualTo(5);
    }

    @Test
    void aChallengeWithoutBudgetOpensAWorkspaceAttemptWithoutOne() {
        AttemptEntity attempt = startWithStudentKey("ASSISTED", "PRACTICE", null);
        assertThat(attempt.getAssistantMaxTurns()).isNull();
    }

    @Test
    void openingFreezesTheUsageBudgetOfAnInlineAttempt() {
        PracticalChallengeEntity bugHunting = PracticalChallengeEntity.builder().id("challenge-2").courseId("course-1")
                .challengeType(ChallengeTypeEntity.builder().id("java-bug-hunting-v1").build())
                .repositoryUrl("https://git.test/org/bug-template").versionCommitSha("bug-sha").statement("Find it")
                .creationDatetime(Instant.now()).version(1).build();
        bugHunting.updateAssistantUsageBudget(3, "author", Instant.now());
        when(challengeRepository.findByIdWithType("challenge-2")).thenReturn(Optional.of(bugHunting));
        when(engineStubResolver.resolveOrThrow("challenge-2")).thenReturn(
                StubEngineChallengeEntity.builder().id("challenge-2").title("Find the bug").build());
        when(attemptRepository.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
        InlineGradingVersionService versions = mock(InlineGradingVersionService.class);
        when(versions.resolve(bugHunting, ar.edu.utn.frc.tup.p4.enums.ChallengeType.BUG_HUNTING)).thenReturn(
                InlineGradingVersionEntity.builder().id(UUID.randomUUID()).build());
        service.setInlineGradingVersions(versions);

        service.start(new AttemptCreateRequest("attempt-budget-inline", "challenge-2", STUDENT_ID, MOTOR_COURSE_ID,
                null), CALLER_ID);

        ArgumentCaptor<AttemptEntity> saved = ArgumentCaptor.forClass(AttemptEntity.class);
        verify(attemptRepository).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getAssistantMaxTurns()).isEqualTo(3);
    }

    @Test
    void openingFreezesTheUsageBudgetOfAVpcrAttempt() {
        PracticalChallengeEntity review = PracticalChallengeEntity.builder().id("challenge-3").courseId("course-1")
                .challengeType(ChallengeTypeEntity.builder().id("java-virtual-code-review-v1").build())
                .repositoryUrl("https://git.test/org/review-template").versionCommitSha("review-sha")
                .statement("Review it").creationDatetime(Instant.now()).version(1).build();
        review.updateAssistantUsageBudget(7, "author", Instant.now());
        when(challengeRepository.findByIdWithType("challenge-3")).thenReturn(Optional.of(review));
        when(engineStubResolver.resolveOrThrow("challenge-3")).thenReturn(
                StubEngineChallengeEntity.builder().id("challenge-3").title("Review").build());
        when(attemptRepository.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
        ar.edu.utn.frc.tup.p4.vpcr.services.ReviewChallengeService content =
                mock(ar.edu.utn.frc.tup.p4.vpcr.services.ReviewChallengeService.class);
        when(content.resolveReadyVersionForAttempt("challenge-3")).thenReturn(UUID.randomUUID());
        service.setVpcrContent(content);

        service.start(new AttemptCreateRequest("attempt-budget-vpcr", "challenge-3", STUDENT_ID, MOTOR_COURSE_ID,
                null), CALLER_ID);

        ArgumentCaptor<AttemptEntity> saved = ArgumentCaptor.forClass(AttemptEntity.class);
        verify(attemptRepository).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getAssistantMaxTurns()).isEqualTo(7);
    }

    @Test
    void aNewWorkspaceAttemptStoresTheNormalizedGradingMode() {
        service.start(AttemptCreateRequest.builder().attemptId("attempt-mode")
                .practicalChallengeId("challenge-1").studentId(STUDENT_ID).courseId(MOTOR_COURSE_ID)
                .gradingMode("manual").build(), CALLER_ID);
        service.start(AttemptCreateRequest.builder().attemptId("attempt-no-mode")
                .practicalChallengeId("challenge-1").studentId(STUDENT_ID).courseId(MOTOR_COURSE_ID).build(), CALLER_ID);

        ArgumentCaptor<AttemptEntity> saved = ArgumentCaptor.forClass(AttemptEntity.class);
        verify(attemptRepository, times(2)).save(saved.capture());
        assertThat(saved.getAllValues().get(0).getGradingMode()).isEqualTo("MANUAL");
        assertThat(saved.getAllValues().get(1).getGradingMode()).isNull();
    }

    @Test
    void aReplayNeverChangesTheStoredSnapshot() {
        String id = "attempt-1";
        service.start(AttemptCreateRequest.builder().attemptId(id)
                .practicalChallengeId("challenge-1").studentId(STUDENT_ID).courseId(MOTOR_COURSE_ID)
                .llmAllowed(true).build(), CALLER_ID);

        service.start(AttemptCreateRequest.builder().attemptId(id)
                .practicalChallengeId("challenge-1").studentId(STUDENT_ID).courseId(MOTOR_COURSE_ID)
                .llmAllowed(false).build(), CALLER_ID);

        verify(attemptRepository, times(1)).save(any());
        assertThat(stored.get(id).isLlmAllowed()).isTrue();
    }

    @Test
    void anInlineAttemptUsesTheEffectiveRequestPermission() {
        PracticalChallengeEntity bugHunting = PracticalChallengeEntity.builder().id("challenge-2").courseId("course-1")
                .challengeType(ChallengeTypeEntity.builder().id("java-bug-hunting-v1").build())
                .repositoryUrl("https://git.test/org/bug-template").versionCommitSha("bug-sha").statement("Find it")
                .creationDatetime(Instant.now()).version(1).build();
        when(challengeRepository.findByIdWithType("challenge-2")).thenReturn(Optional.of(bugHunting));
        when(engineStubResolver.resolveOrThrow("challenge-2")).thenReturn(
                StubEngineChallengeEntity.builder().id("challenge-2").title("Find the bug").build());
        when(attemptRepository.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
        InlineGradingVersionService versions = mock(InlineGradingVersionService.class);
        when(versions.resolve(bugHunting, ChallengeType.BUG_HUNTING)).thenReturn(
                InlineGradingVersionEntity.builder().id(UUID.randomUUID()).build());
        service.setInlineGradingVersions(versions);

        service.start(AttemptCreateRequest.builder().attemptId("attempt-inline")
                .practicalChallengeId("challenge-2").studentId(STUDENT_ID).courseId(MOTOR_COURSE_ID)
                .llmAllowed(true).build(), CALLER_ID);

        ArgumentCaptor<AttemptEntity> saved = ArgumentCaptor.forClass(AttemptEntity.class);
        verify(attemptRepository).saveAndFlush(saved.capture());
        assertThat(saved.getValue().isLlmAllowed()).isTrue();
    }

    @Test
    void anEngineWireRequestIsAcceptedAndPersistedForBothPermissions() throws Exception {
        var mapper = JsonMapper.builder().addModule(new JavaTimeModule()).build();
        for (boolean allowed : new boolean[] {true, false}) {
            String attemptId = allowed ? "attempt-wire-true" : "attempt-wire-false";
            String body = "{\"attempt_id\":\"" + attemptId + "\","
                    + "\"practical_challenge_id\":\"challenge-1\","
                    + "\"student_id\":\"" + STUDENT_ID + "\","
                    + "\"course_id\":\"" + MOTOR_COURSE_ID + "\","
                    + "\"course_cohort_id\":\"" + EXPLICIT_COHORT_ID + "\","
                    + "\"deadline\":\"2999-01-01T12:00:00Z\","
                    + "\"llm_allowed\":" + allowed + "}";

            service.start(mapper.readValue(body, AttemptCreateRequest.class), CALLER_ID);
        }

        ArgumentCaptor<AttemptEntity> saved = ArgumentCaptor.forClass(AttemptEntity.class);
        verify(attemptRepository, times(2)).save(saved.capture());
        AttemptEntity enabled = saved.getAllValues().get(0);
        AttemptEntity denied = saved.getAllValues().get(1);
        assertThat(enabled.isLlmAllowed()).isTrue();
        assertThat(denied.isLlmAllowed()).isFalse();
        assertThat(enabled.getPracticalChallenge().getId()).isEqualTo("challenge-1");
        assertThat(enabled.getStudentId()).isEqualTo(STUDENT_ID);
        assertThat(enabled.getCourseCohortId()).isEqualTo(EXPLICIT_COHORT_ID);
        assertThat(enabled.getRequestedCourseId()).isEqualTo(MOTOR_COURSE_ID);
        assertThat(enabled.getDeadline()).isEqualTo(Instant.parse("2999-01-01T12:00:00Z"));
    }

    @Test
    void provisioningStatusEchoesTheRequestedCourseWhenTheChallengeHasNoCourse() {
        AttemptEntity attempt = AttemptEntity.builder()
                .id("attempt-1")
                .practicalChallenge(PracticalChallengeEntity.builder()
                        .id("challenge-1")
                        .courseCohortId(MOTOR_COURSE_ID)
                        .versionCommitSha("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa")
                        .build())
                .repositoryUrl(REPOSITORY_URL)
                .creationDatetime(Instant.now())
                .studentId(STUDENT_ID)
                .requestedCourseId(MOTOR_COURSE_ID)
                .build();
        when(attemptRepository.findById("attempt-1")).thenReturn(Optional.of(attempt));

        AttemptProvisioningStatusResponse status = service.provisioningStatus("attempt-1");

        assertThat(status.getCourseId()).isEqualTo(MOTOR_COURSE_ID);
        assertThat(status.getRequestedCourseId()).isEqualTo(MOTOR_COURSE_ID);
    }

    @Test
    void finalizedIsFalseWhileTheAttemptIsInProgress() {
        AttemptEntity attempt = anAttempt();
        when(attemptRepository.findById("attempt-1")).thenReturn(Optional.of(attempt));

        AttemptFinalizedResponse response = service.finalized("attempt-1");

        assertThat(response.getAttemptId()).isEqualTo("attempt-1");
        assertThat(response.isFinalized()).isFalse();
        assertThat(response.getSubmissionDatetime()).isNull();
    }

    @Test
    void finalizedIsTrueOnceTheAttemptWasSubmitted() {
        AttemptEntity attempt = anAttempt();
        attempt.recordSubmission("0123456789abcdef0123456789abcdef01234567");
        when(attemptRepository.findById("attempt-1")).thenReturn(Optional.of(attempt));

        AttemptFinalizedResponse response = service.finalized("attempt-1");

        assertThat(response.getAttemptId()).isEqualTo("attempt-1");
        assertThat(response.isFinalized()).isTrue();
        assertThat(response.getSubmissionDatetime()).isEqualTo(attempt.getSubmissionDatetime());
    }

    @Test
    void finalizedIsFalseForAnAttemptClosedWithoutADeliveryByItsClosePolicy() {
        AttemptEntity attempt = AttemptEntity.builder().id("attempt-1")
                .deadline(Instant.parse("2026-11-22T07:35:30Z")).build();
        attempt.recordTimeLimitPolicy(AttemptEntity.TIME_LIMIT_CLOSE, null, java.time.Duration.ofMinutes(10));
        attempt.recordDeadlineFreeze(null, "NO_COMMIT", Instant.parse("2026-11-22T07:35:30Z"));
        when(attemptRepository.findById("attempt-1")).thenReturn(Optional.of(attempt));

        AttemptFinalizedResponse response = service.finalized("attempt-1");

        assertThat(response.isFinalized()).isFalse();
        assertThat(response.getSubmissionDatetime()).isNull();
    }

    @Test
    void finalizedIsTrueForADeadlineFreezeWithoutADeliveryOutsideTheClosePolicy() {
        AttemptEntity attempt = AttemptEntity.builder().id("attempt-1")
                .deadline(Instant.parse("2026-11-22T07:35:30Z")).build();
        attempt.recordDeadlineFreeze(null, "NO_COMMIT", Instant.parse("2026-11-22T07:35:30Z"));
        when(attemptRepository.findById("attempt-1")).thenReturn(Optional.of(attempt));

        assertThat(service.finalized("attempt-1").isFinalized()).isTrue();
    }

    @Test
    void finalizedThrowsWhenTheAttemptDoesNotExist() {
        when(attemptRepository.findById("missing")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.finalized("missing"))
                .isInstanceOf(AttemptNotFoundException.class);
    }

    @Test
    void provisioningStatusReportsTheReferencesAndReadiness() {
        AttemptEntity attempt = AttemptEntity.builder()
                .id("attempt-1")
                .practicalChallenge(PracticalChallengeEntity.builder()
                        .id("challenge-1")
                        .courseId("course-1")
                        .versionCommitSha("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa")
                        .build())
                .repositoryUrl(REPOSITORY_URL)
                .creationDatetime(Instant.now())
                .studentId(STUDENT_ID)
                .requestedCourseId("requested-course-1")
                .requestedTemplateCommitSha("requested-sha-1")
                .build();
        when(attemptRepository.findById("attempt-1")).thenReturn(Optional.of(attempt));

        AttemptProvisioningStatusResponse status = service.provisioningStatus("attempt-1");

        assertThat(status.getAttemptId()).isEqualTo("attempt-1");
        assertThat(status.getStudentId()).isEqualTo(STUDENT_ID);
        assertThat(status.getCourseId()).isEqualTo("course-1");
        assertThat(status.getRepositoryUrl()).isEqualTo(REPOSITORY_URL);
        assertThat(status.getVersionCommitSha()).isEqualTo("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa");
        assertThat(status.getRequestedCourseId()).isEqualTo("requested-course-1");
        assertThat(status.getRequestedTemplateCommitSha()).isEqualTo("requested-sha-1");
        assertThat(status.isWorkspaceReady()).isTrue();
    }

    @Test
    void provisioningStatusThrowsWhenTheAttemptDoesNotExist() {
        when(attemptRepository.findById("missing")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.provisioningStatus("missing"))
                .isInstanceOf(AttemptNotFoundException.class);
    }

    @Test
    void aStudentReadsTheirOwnAttempt() {
        when(attemptRepository.findByIdWithChallenge("attempt-1")).thenReturn(Optional.of(anAttempt()));

        AttemptDetailResponse detail = service.findById("attempt-1", STUDENT_ID, true, false);

        assertThat(detail.getId()).isEqualTo("attempt-1");
        assertThat(detail.getStatement()).isEqualTo("statement");
        verifyNoInteractions(teachingAccess);
    }

    @Test
    void anSqlAttemptAnsweredInGitOpensInTheDesktop() {
        AttemptEntity attempt = anAttempt();
        ReflectionTestUtils.setField(attempt, "answerSource",
                ar.edu.utn.frc.tup.p4.enums.AttemptAnswerSource.GIT);
        ReflectionTestUtils.setField(attempt, "inlineGradingVersionId", java.util.UUID.randomUUID());
        ReflectionTestUtils.setField(attempt.getPracticalChallenge(), "challengeType",
                ChallengeTypeEntity.builder().id("sql-sql-query-v1").build());
        when(attemptRepository.findByIdWithChallenge("attempt-1")).thenReturn(Optional.of(attempt));

        AttemptDetailResponse detail = service.findById("attempt-1", STUDENT_ID, true, false);

        assertThat(detail.getResolutionMode())
                .isEqualTo(ar.edu.utn.frc.tup.p4.enums.ResolutionMode.WORKSPACE);
        // The answer is in the repository, not in the row: the browser editor must stay out.
        assertThat(attempt.answersInDatabase()).isFalse();
        assertThat(attempt.answersInGitWithPinnedKey()).isTrue();
    }

    @Test
    void theAnswerSourceDecidesTheScreenTheClientOpens() {
        AttemptEntity inline = anAttempt();
        ReflectionTestUtils.setField(inline, "inlineGradingVersionId", java.util.UUID.randomUUID());
        ReflectionTestUtils.setField(inline, "answerSource",
                ar.edu.utn.frc.tup.p4.enums.AttemptAnswerSource.INLINE);
        ReflectionTestUtils.setField(inline.getPracticalChallenge(), "challengeType",
                ChallengeTypeEntity.builder().id("java-bug-hunting-v1").build());
        when(attemptRepository.findByIdWithChallenge("attempt-1")).thenReturn(Optional.of(inline));
        assertThat(service.findById("attempt-1", STUDENT_ID, true, false).getResolutionMode())
                .isEqualTo(ar.edu.utn.frc.tup.p4.enums.ResolutionMode.INLINE);

        // A workspace attempt has no answer key pinned: it opens the desktop app.
        when(attemptRepository.findByIdWithChallenge("attempt-1")).thenReturn(Optional.of(anAttempt()));
        assertThat(service.findById("attempt-1", STUDENT_ID, true, false).getResolutionMode())
                .isEqualTo(ar.edu.utn.frc.tup.p4.enums.ResolutionMode.WORKSPACE);
    }

    @Test
    void aVpcrAttemptOpensInlineAndExposesItsChallengeType() {
        AttemptEntity vpcr = anAttempt();
        ReflectionTestUtils.setField(vpcr, "vpcrContentVersionId", java.util.UUID.randomUUID());
        ReflectionTestUtils.setField(vpcr.getPracticalChallenge(), "challengeType",
                ChallengeTypeEntity.builder().id("java-virtual-code-review-v1").build());
        when(attemptRepository.findByIdWithChallenge("attempt-1")).thenReturn(Optional.of(vpcr));

        AttemptDetailResponse detail = service.findById("attempt-1", STUDENT_ID, true, false);

        assertThat(detail.getResolutionMode()).isEqualTo(ar.edu.utn.frc.tup.p4.enums.ResolutionMode.INLINE);
        assertThat(detail.getChallengeType()).isEqualTo(ChallengeType.VIRTUAL_PEER_CODE_REVIEW);
        var json = JsonMapper.builder().addModule(new JavaTimeModule()).build().valueToTree(detail);
        assertThat(json.get("resolution_mode").asText()).isEqualTo("INLINE");
        assertThat(json.get("challenge_type").asText()).isEqualTo("VIRTUAL_PEER_CODE_REVIEW");
    }

    @Test
    void aStudentCannotReadAnotherStudentsAttempt() {
        when(attemptRepository.findByIdWithChallenge("attempt-1")).thenReturn(Optional.of(anAttempt()));

        assertThatThrownBy(() -> service.findById("attempt-1", "student-2", true, false))
                .isInstanceOf(AssessmentAccessDeniedException.class);

        verifyNoInteractions(teachingAccess);
    }

    @Test
    void aForeignAttemptIsDeniedWhileAnUnknownOneIsNotFound() {
        when(attemptRepository.findByIdWithChallenge("attempt-1")).thenReturn(Optional.of(anAttempt()));
        when(attemptRepository.findByIdWithChallenge("missing")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.findById("attempt-1", "student-2", true, false))
                .isInstanceOf(AssessmentAccessDeniedException.class);
        assertThatThrownBy(() -> service.findById("missing", "student-2", true, false))
                .isInstanceOf(AttemptNotFoundException.class);
    }

    @Test
    void anAssignedTeacherReadsAnyAttemptOfTheirCourse() {
        when(attemptRepository.findByIdWithChallenge("attempt-1")).thenReturn(Optional.of(anAttempt()));
        when(teachingAccess.isActiveTeacherOf("teacher-1", "cohort-1")).thenReturn(true);

        AttemptDetailResponse detail = service.findById("attempt-1", "teacher-1", false, false);

        assertThat(detail.getId()).isEqualTo("attempt-1");
    }

    @Test
    void aTeacherReadsTheStatementTheStudentWasGivenNotTheEditedOne() {
        AttemptEntity attempt = anAttempt();
        ReflectionTestUtils.setField(attempt, "statementAtStart", "statement as started");
        ReflectionTestUtils.setField(attempt, "challengeShaAtStart", "b".repeat(40));
        when(attemptRepository.findByIdWithChallenge("attempt-1")).thenReturn(Optional.of(attempt));
        when(teachingAccess.isActiveTeacherOf("teacher-1", "cohort-1")).thenReturn(true);

        AttemptDetailResponse asTeacher = service.findById("attempt-1", "teacher-1", false, false);
        AttemptDetailResponse asStudent = service.findById("attempt-1", STUDENT_ID, true, false);

        assertThat(asTeacher.getStatement()).isEqualTo("statement as started");
        assertThat(asTeacher.isStatementFrozen()).isTrue();
        assertThat(asTeacher.getStatementChallengeSha()).isEqualTo("b".repeat(40));
        assertThat(asStudent.getStatement()).isEqualTo("statement");
    }

    @Test
    void anAttemptWithoutASnapshotIsNeverFilledWithTheCurrentStatement() {
        when(attemptRepository.findByIdWithChallenge("attempt-1")).thenReturn(Optional.of(anAttempt()));
        when(teachingAccess.isActiveTeacherOf("teacher-1", "cohort-1")).thenReturn(true);

        AttemptDetailResponse detail = service.findById("attempt-1", "teacher-1", false, false);

        assertThat(detail.isStatementFrozen()).isFalse();
        assertThat(detail.getStatementChallengeSha()).isNull();
        assertThat(detail.getStatement()).isEqualTo("statement");
    }

    @Test
    void aProfessorWhoDoesNotTeachTheCourseIsDenied() {
        when(attemptRepository.findByIdWithChallenge("attempt-1")).thenReturn(Optional.of(anAttempt()));
        when(teachingAccess.isActiveTeacherOf("teacher-2", "cohort-1")).thenReturn(false);

        assertThatThrownBy(() -> service.findById("attempt-1", "teacher-2", false, false))
                .isInstanceOf(AssessmentAccessDeniedException.class);
    }

    @Test
    void aServiceCallerReadsAnyAttemptWithoutATeachingAssignment() {
        when(attemptRepository.findByIdWithChallenge("attempt-1")).thenReturn(Optional.of(anAttempt()));

        AttemptDetailResponse detail = service.findById("attempt-1", "motor-service", false, true);

        assertThat(detail.getId()).isEqualTo("attempt-1");
        verifyNoInteractions(teachingAccess);
    }

    @Test
    void readingAnUnknownAttemptIsNotFoundWhoeverAsks() {
        when(attemptRepository.findByIdWithChallenge("missing")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.findById("missing", STUDENT_ID, true, false))
                .isInstanceOf(AttemptNotFoundException.class);
        assertThatThrownBy(() -> service.findById("missing", "teacher-1", false, false))
                .isInstanceOf(AttemptNotFoundException.class);
        assertThatThrownBy(() -> service.findById("missing", "motor-service", false, true))
                .isInstanceOf(AttemptNotFoundException.class);

        verifyNoInteractions(teachingAccess);
    }

    @Test
    void aProfessorIsDeniedWhenTheAttemptHasNoCohort() {
        when(attemptRepository.findByIdWithChallenge("attempt-1")).thenReturn(Optional.of(
                AttemptEntity.builder()
                        .id("attempt-1")
                        .practicalChallenge(PracticalChallengeEntity.builder().id("challenge-1").build())
                        .repositoryUrl(REPOSITORY_URL)
                        .creationDatetime(Instant.now())
                        .studentId(STUDENT_ID)
                        .build()));

        assertThatThrownBy(() -> service.findById("attempt-1", "teacher-1", false, false))
                .isInstanceOf(AssessmentAccessDeniedException.class);

        verify(teachingAccess).isActiveTeacherOf("teacher-1", null);
    }

    @Test
    void aReplayOfAVariantRowIsAnsweredWhenTheRequestNamesTheMotorId() {
        when(attemptRepository.findByIdWithChallenge("attempt-1")).thenReturn(Optional.of(variantAttempt()));

        AttemptResponse response = service.start(AttemptCreateRequest.builder().attemptId("attempt-1")
                .practicalChallengeId("challenge-1").studentId(STUDENT_ID).courseId(MOTOR_COURSE_ID).build(),
                CALLER_ID);

        assertThat(response.getPracticalChallengeId()).isEqualTo("challenge-1");
        assertThat(response.getChallengeTitle()).isEqualTo("Add two numbers");
        verify(attemptRepository, never()).save(any(AttemptEntity.class));
    }

    @Test
    void aReplayOfAVariantRowIsAnsweredWhenTheRequestNamesTheVariantRow() {
        when(attemptRepository.findByIdWithChallenge("attempt-1")).thenReturn(Optional.of(variantAttempt()));

        AttemptResponse response = service.start(AttemptCreateRequest.builder().attemptId("attempt-1")
                .practicalChallengeId("variant-1").studentId(STUDENT_ID).courseId(MOTOR_COURSE_ID).build(),
                CALLER_ID);

        assertThat(response.getPracticalChallengeId()).isEqualTo("challenge-1");
        verify(attemptRepository, never()).save(any(AttemptEntity.class));
    }

    @Test
    void aReplayOfAVariantRowRefusesAnIdThatIsNeitherTheVariantNorTheMotorId() {
        when(attemptRepository.findByIdWithChallenge("attempt-1")).thenReturn(Optional.of(variantAttempt()));

        assertThatThrownBy(() -> service.start(AttemptCreateRequest.builder().attemptId("attempt-1")
                .practicalChallengeId("challenge-2").studentId(STUDENT_ID).courseId(MOTOR_COURSE_ID).build(),
                CALLER_ID))
                .isInstanceOf(RepositoryConflictException.class);
    }

    @Test
    void theDetailOfAVariantAttemptCarriesTheMotorIdAndItsTitle() {
        when(attemptRepository.findByIdWithChallenge("attempt-1")).thenReturn(Optional.of(variantAttempt()));
        when(teachingAccess.isActiveTeacherOf("teacher-1", "cohort-1")).thenReturn(true);

        AttemptDetailResponse detail = service.findById("attempt-1", "teacher-1", false, false);

        assertThat(detail.getPracticalChallengeId()).isEqualTo("challenge-1");
        assertThat(detail.getChallengeTitle()).isEqualTo("Add two numbers");
        assertThat(detail.getStatement()).isEqualTo("variant statement");
        assertThat(detail.getVariantId()).isEqualTo("variant-1");
    }

    @Test
    void aCoProfessorOfTheCohortReadsTheTemplateReferences() {
        useCohortChallengeWithReferences();
        grantCohortRole("co-teacher", TeachingMembershipPort.TeachingRole.PROFESSOR);

        AttemptDetailResponse detail = service.findById("attempt-1", "co-teacher", false, false);

        assertThat(detail.getChallengeRepositoryUrl()).isEqualTo(TEMPLATE_REPOSITORY);
        assertThat(detail.getChallengeVersionCommitSha()).isEqualTo(VERSION_SHA);
    }

    @Test
    void aGestorOfTheCohortReadsTheTemplateReferences() {
        useCohortChallengeWithReferences();
        grantCohortRole("gestor", TeachingMembershipPort.TeachingRole.GESTOR);

        AttemptDetailResponse detail = service.findById("attempt-1", "gestor", false, false);

        assertThat(detail.getChallengeRepositoryUrl()).isEqualTo(TEMPLATE_REPOSITORY);
        assertThat(detail.getChallengeVersionCommitSha()).isEqualTo(VERSION_SHA);
    }

    @Test
    void aReadOnlyTeacherOfTheCohortDoesNotReadTheTemplateReferences() {
        useCohortChallengeWithReferences();
        grantCohortRole("read-only-teacher", TeachingMembershipPort.TeachingRole.PROFESSOR_READ_ONLY);

        AttemptDetailResponse detail = service.findById("attempt-1", "read-only-teacher", false, false);

        assertThat(detail.getId()).isEqualTo("attempt-1");
        assertThat(detail.getChallengeRepositoryUrl()).isNull();
        assertThat(detail.getChallengeVersionCommitSha()).isNull();
    }

    @Test
    void aStudentDoesNotReadTheTemplateReferencesAndTheCohortIsNotLookedUp() {
        useCohortChallengeWithReferences();

        AttemptDetailResponse detail = service.findById("attempt-1", STUDENT_ID, true, false);

        assertThat(detail.getChallengeRepositoryUrl()).isNull();
        assertThat(detail.getChallengeVersionCommitSha()).isNull();
        verifyNoInteractions(teachingMemberships);
    }

    @Test
    void theCreatorOfACohortChallengeWithoutACohortRoleDoesNotReadTheTemplateReferences() {
        useCohortChallengeWithReferences();
        when(teachingAccess.isActiveTeacherOf("creator-teacher", "cohort-1")).thenReturn(true);
        when(teachingMemberships.teachingMembershipOf("cohort-1", "creator-teacher")).thenReturn(Optional.empty());

        AttemptDetailResponse detail = service.findById("attempt-1", "creator-teacher", false, false);

        assertThat(detail.getChallengeRepositoryUrl()).isNull();
        assertThat(detail.getChallengeVersionCommitSha()).isNull();
    }

    @Test
    void onAChallengeWithoutACohortOnlyTheCreatorReadsTheTemplateReferences() {
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder()
                .id("challenge-1")
                .userCreatorId("teacher-1")
                .statement("statement")
                .versionCommitSha(VERSION_SHA)
                .build();
        when(attemptRepository.findByIdWithChallenge("attempt-1")).thenReturn(Optional.of(AttemptEntity.builder()
                .id("attempt-1")
                .practicalChallenge(challenge)
                .courseCohortId("cohort-1")
                .repositoryUrl(REPOSITORY_URL)
                .creationDatetime(Instant.now())
                .studentId(STUDENT_ID)
                .build()));
        when(templateBindings.templateRepository(any())).thenReturn(TEMPLATE_REPOSITORY);
        when(teachingAccess.isActiveTeacherOf("teacher-1", "cohort-1")).thenReturn(true);
        when(teachingAccess.isActiveTeacherOf("teacher-2", "cohort-1")).thenReturn(true);

        assertThat(service.findById("attempt-1", "teacher-1", false, false).getChallengeRepositoryUrl())
                .isEqualTo(TEMPLATE_REPOSITORY);
        assertThat(service.findById("attempt-1", "teacher-2", false, false).getChallengeRepositoryUrl())
                .isNull();
    }

    private void useCohortChallengeWithReferences() {
        PracticalChallengeEntity cohortChallenge = PracticalChallengeEntity.builder()
                .id("challenge-1")
                .userCreatorId("creator-teacher")
                .courseCohortId("cohort-1")
                .statement("statement")
                .versionCommitSha(VERSION_SHA)
                .build();
        when(attemptRepository.findByIdWithChallenge("attempt-1")).thenReturn(Optional.of(AttemptEntity.builder()
                .id("attempt-1")
                .practicalChallenge(cohortChallenge)
                .courseCohortId("cohort-1")
                .repositoryUrl(REPOSITORY_URL)
                .creationDatetime(Instant.now())
                .studentId(STUDENT_ID)
                .build()));
        when(templateBindings.templateRepository(any())).thenReturn(TEMPLATE_REPOSITORY);
    }

    private void grantCohortRole(String userId, TeachingMembershipPort.TeachingRole role) {
        when(teachingAccess.isActiveTeacherOf(userId, "cohort-1")).thenReturn(true);
        when(teachingMemberships.teachingMembershipOf("cohort-1", userId))
                .thenReturn(Optional.of(new TeachingMembershipPort.TeachingMembership("cohort-1", userId, role)));
    }

    @Test
    void theListOfAttemptsResolvesTheEngineDataOfTheMotorId() {
        when(attemptRepository.findAllByOrderByCreationDatetimeDesc()).thenReturn(List.of(variantAttempt()));
        when(engineStubResolver.resolveBatch(List.of("challenge-1"))).thenReturn(Map.of("challenge-1",
                StubEngineChallengeEntity.builder().id("challenge-1").title("Add two numbers").build()));
        when(engineStubResolver.resolveFromBatchOrFallback(any(), eq("challenge-1"))).thenReturn(
                StubEngineChallengeEntity.builder().id("challenge-1").title("Add two numbers").build());

        List<AttemptResponse> responses = service.findAll(null);

        assertThat(responses).singleElement().satisfies(response -> {
            assertThat(response.getPracticalChallengeId()).isEqualTo("challenge-1");
            assertThat(response.getChallengeTitle()).isEqualTo("Add two numbers");
            assertThat(response.getVariantId()).isEqualTo("variant-1");
        });
        verify(engineStubResolver).resolveBatch(List.of("challenge-1"));
    }

    private AttemptEntity variantAttempt() {
        return AttemptEntity.builder()
                .id("attempt-1")
                .practicalChallenge(PracticalChallengeEntity.builder()
                        .id("variant-1")
                        .challengeId("challenge-1")
                        .statement("variant statement")
                        .build())
                .courseCohortId("cohort-1")
                .repositoryUrl(REPOSITORY_URL)
                .creationDatetime(Instant.now())
                .studentId(STUDENT_ID)
                .build();
    }

    private AttemptService serviceWithRealBindings(BaseTemplateResolver resolver) {
        AttemptTemplateBindingService realBindings = new AttemptTemplateBindingService(
                mock(BugFixBaselineService.class), challengeRepository,
                mock(ReferenceSolutionJpaRepository.class), attemptRepository,
                mock(AttemptTemplateBindingJpaRepository.class), mock(EvaluationRubricService.class));
        return new AttemptService(attemptRepository, challengeRepository, engineStubResolver, courseGitConfigPort,
                resolver, new WorkspaceGitProperties(), realBindings, namingService, studentIdentityProvider,
                new AttemptReadAccessPolicy(teachingAccess),
                new TransactionTemplate(mock(PlatformTransactionManager.class)),
                dispatcher, waiter, new AttemptProvisioningProperties(), llmGradingVersions,
                new ChallengePoolDrawService(challengeRepository, attemptRepository,
                    mock(ChallengePoolDrawJpaRepository.class), completeContent(),
                    mock(ObjectProvider.class), mock(ObjectProvider.class),
                    mock(PlatformTransactionManager.class),
                    new Random(0)),
                new ChallengeAccessPolicy(new RequestTeachingMemberships(teachingMemberships)));
    }

    private PracticalChallengeEntity challengeWith(String version, String sanitized) {
        return PracticalChallengeEntity.builder()
                .id("challenge-1")
                .courseId("course-1")
                .challengeType(ChallengeTypeEntity.builder().id("type-1").build())
                .repositoryUrl("https://git.test/org/challenge-template")
                .versionCommitSha(version)
                .sanitizedTemplateCommitSha(sanitized)
                .statement("statement")
                .creationDatetime(Instant.now())
                .version(1)
                .build();
    }

    private AttemptEntity attemptOf(String id, String studentId, String courseCohortId) {
        return AttemptEntity.builder()
                .id(id)
                .practicalChallenge(PracticalChallengeEntity.builder()
                        .id("challenge-1")
                        .statement("statement")
                        .build())
                .courseCohortId(courseCohortId)
                .creationDatetime(Instant.parse("2026-09-17T12:00:00Z"))
                .studentId(studentId)
                .build();
    }

    @Test
    void aCreateLeavesCreatingFenceAndPersistsTheAttemptUnderIt() {
        AttemptIdentityFenceService identityFence = mock(AttemptIdentityFenceService.class);
        when(identityFence.inTransaction(any())).thenAnswer(invocation ->
                ((Supplier<?>) invocation.getArgument(0)).get());
        when(identityFence.callerOrganization()).thenReturn(Optional.of(ORGANIZATION_ID));
        when(identityFence.find(ORGANIZATION_ID, "attempt-1")).thenReturn(Optional.empty());
        when(identityFence.lock(ORGANIZATION_ID, "attempt-1")).thenReturn(fence(AttemptAbortFenceEntity.CREATING));
        service.setIdentityFence(identityFence);

        AttemptResponse response = service.start(new AttemptCreateRequest("attempt-1", "challenge-1", STUDENT_ID,
                MOTOR_COURSE_ID, null), CALLER_ID);

        assertThat(response.getId()).isEqualTo("attempt-1");
        assertThat(stored).containsKey("attempt-1");
        verify(identityFence).ensureFence(ORGANIZATION_ID, "attempt-1", AttemptAbortFenceEntity.CREATING);
        verify(identityFence).lock(ORGANIZATION_ID, "attempt-1");
    }

    @Test
    void aCreateIsRejectedBeforeChallengeValidationWhenTheFenceIsAborted() {
        AttemptIdentityFenceService identityFence = mock(AttemptIdentityFenceService.class);
        when(identityFence.callerOrganization()).thenReturn(Optional.of(ORGANIZATION_ID));
        when(identityFence.find(ORGANIZATION_ID, "attempt-1")).thenReturn(Optional.of(abortedFence()));
        service.setIdentityFence(identityFence);

        assertThatThrownBy(() -> service.start(new AttemptCreateRequest("attempt-1", "challenge-1", STUDENT_ID,
                MOTOR_COURSE_ID, null), CALLER_ID)).isInstanceOf(AttemptTechnicallyAbortedException.class);
        verify(challengeRepository, never()).findByIdWithType(any());
        verify(attemptRepository, never()).save(any(AttemptEntity.class));
    }

    @Test
    void aCreateThatLosesTheFenceRaceDoesNotPersistAnAttempt() {
        AttemptIdentityFenceService identityFence = mock(AttemptIdentityFenceService.class);
        when(identityFence.inTransaction(any())).thenAnswer(invocation ->
                ((Supplier<?>) invocation.getArgument(0)).get());
        when(identityFence.callerOrganization()).thenReturn(Optional.of(ORGANIZATION_ID));
        when(identityFence.find(ORGANIZATION_ID, "attempt-1")).thenReturn(Optional.empty());
        when(identityFence.lock(ORGANIZATION_ID, "attempt-1")).thenReturn(abortedFence());
        service.setIdentityFence(identityFence);

        assertThatThrownBy(() -> service.start(new AttemptCreateRequest("attempt-1", "challenge-1", STUDENT_ID,
                MOTOR_COURSE_ID, null), CALLER_ID)).isInstanceOf(AttemptTechnicallyAbortedException.class);
        verify(attemptRepository, never()).save(any(AttemptEntity.class));
        verify(attemptRepository, never()).saveAndFlush(any(AttemptEntity.class));
    }

    @Test
    void aLegacyCreateWithoutARequestOrganizationStillChecksTheChallengeFence() {
        AttemptIdentityFenceService identityFence = mock(AttemptIdentityFenceService.class);
        when(identityFence.callerOrganization()).thenReturn(Optional.empty());
        when(identityFence.find(ORGANIZATION_ID, "attempt-1")).thenReturn(Optional.of(abortedFence()));
        service.setIdentityFence(identityFence);

        assertThatThrownBy(() -> service.start(new AttemptCreateRequest("attempt-1", "challenge-1", STUDENT_ID,
                MOTOR_COURSE_ID, null), CALLER_ID)).isInstanceOf(AttemptTechnicallyAbortedException.class);
        verify(challengeRepository).findByIdWithType("challenge-1");
        verify(attemptRepository, never()).save(any(AttemptEntity.class));
    }

    @Test
    void aLegacyCreateUsesTheResolvedChallengeOrganizationForTheFenceLock() {
        AttemptIdentityFenceService identityFence = mock(AttemptIdentityFenceService.class);
        when(identityFence.inTransaction(any())).thenAnswer(invocation ->
                ((Supplier<?>) invocation.getArgument(0)).get());
        when(identityFence.callerOrganization()).thenReturn(Optional.empty());
        when(identityFence.find(ORGANIZATION_ID, "attempt-1")).thenReturn(Optional.empty());
        when(identityFence.lock(ORGANIZATION_ID, "attempt-1")).thenReturn(fence(AttemptAbortFenceEntity.CREATING));
        service.setIdentityFence(identityFence);

        AttemptResponse response = service.start(new AttemptCreateRequest("attempt-1", "challenge-1", STUDENT_ID,
                MOTOR_COURSE_ID, null), CALLER_ID);

        assertThat(response.getId()).isEqualTo("attempt-1");
        verify(identityFence).ensureFence(ORGANIZATION_ID, "attempt-1", AttemptAbortFenceEntity.CREATING);
        verify(identityFence).lock(ORGANIZATION_ID, "attempt-1");
    }

    private static AttemptAbortFenceEntity fence(String state) {
        return AttemptAbortFenceEntity.builder().organizationId(ORGANIZATION_ID).attemptId("attempt-1")
                .state(state).createdAt(Instant.now()).build();
    }

    private static AttemptAbortFenceEntity abortedFence() {
        return AttemptAbortFenceEntity.builder().organizationId(ORGANIZATION_ID).attemptId("attempt-1")
                .state(AttemptAbortFenceEntity.ABORTED).reason("PROVIDER_TERMINAL_FAILURE")
                .abortedAt(Instant.now()).createdAt(Instant.now()).build();
    }

    private AttemptEntity anAttempt() {
        return AttemptEntity.builder()
                .id("attempt-1")
                .practicalChallenge(PracticalChallengeEntity.builder()
                        .id("challenge-1")
                        .statement("statement")
                        .build())
                .courseCohortId("cohort-1")
                .repositoryUrl(REPOSITORY_URL)
                .creationDatetime(Instant.now())
                .studentId(STUDENT_ID)
                .build();
    }
}
