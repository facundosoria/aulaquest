package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.access.application.TeachingCourseAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.dtos.AttemptCreateRequest;
import ar.edu.utn.frc.tup.p4.dtos.AttemptProvisioningStatusResponse;
import ar.edu.utn.frc.tup.p4.dtos.AttemptResponse;
import ar.edu.utn.frc.tup.p4.enginestub.EngineStubDataResolver;
import ar.edu.utn.frc.tup.p4.enginestub.StubEngineChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ChallengePoolDrawJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.application.port.BaseTemplateResolver;
import ar.edu.utn.frc.tup.p4.workspace.application.port.CourseGitConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.AttemptRepositoryName;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.AttemptProvisioningPendingException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ChallengeTemplateNotReadyException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.AttemptProvisioningDispatcher;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.AttemptProvisioningProperties;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.AttemptProvisioningWaiter;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.Optional;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@SuppressWarnings("PMD.CommentSize")
class AttemptFastStartTest {

    private static final String ATTEMPT_ID = "attempt-1";
    private static final String STUDENT_ID = "student-in-payload";
    private static final String COURSE_COHORT_ID = "0d4680bb-8249-4c33-b468-307b55bd0031";
    private static final String TEMPLATE_SHA = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";

    private final AttemptJpaRepository attemptRepository = mock(AttemptJpaRepository.class);
    private final PracticalChallengeJpaRepository challengeRepository = mock(PracticalChallengeJpaRepository.class);
    private final EngineStubDataResolver engineStubResolver = mock(EngineStubDataResolver.class);
    private final CourseGitConfigPort courseGitConfigPort = mock(CourseGitConfigPort.class);
    private final AttemptTemplateBindingService templateBindings = mock(AttemptTemplateBindingService.class);
    private final RepositoryNamingService namingService = mock(RepositoryNamingService.class);
    private final AttemptProvisioningDispatcher dispatcher = mock(AttemptProvisioningDispatcher.class);
    private final AttemptProvisioningWaiter waiter = mock(AttemptProvisioningWaiter.class);
    private final AttemptProvisioningProperties properties = new AttemptProvisioningProperties();
    private final LlmGradingVersionService llmGradingVersions = mock(LlmGradingVersionService.class);

    private final PracticalChallengeEntity challenge = PracticalChallengeEntity.builder()
            .id("challenge-1")
            .courseId("course-1")
            .challengeType(ChallengeTypeEntity.builder().id("java-algorithms-auto-tests-v1").build())
            .repositoryUrl("https://git.test/org/challenge-template")
            .versionCommitSha(TEMPLATE_SHA)
            .statement("statement")
            .creationDatetime(Instant.now())
            .version(1)
            .build();

    /** A provider whose workspace reports every authoring content as complete. */
    @SuppressWarnings("unchecked")
    private static ObjectProvider<WorkspaceService> completeContent() {
        WorkspaceService workspace = mock(WorkspaceService.class);
        when(workspace.isContentComplete(any())).thenReturn(true);
        ObjectProvider<WorkspaceService> provider = mock(ObjectProvider.class);
        when(provider.getObject()).thenReturn(workspace);
        return provider;
    }

    private final GitCourseConfig courseConfig =
            new GitCourseConfig(GitProviderType.GITHUB, "org", "https://api.github.com");

    private final AttemptService service = new AttemptService(attemptRepository, challengeRepository,
            engineStubResolver, courseGitConfigPort, new BaseTemplateResolver(),
            new WorkspaceGitProperties(), templateBindings, namingService,
            studentId -> ar.edu.utn.frc.tup.p4.workspace.domain.StudentIdentity.of(
                    "12345678", studentId, "student@example.edu", "42"),
            new AttemptReadAccessPolicy(mock(TeachingCourseAccessPolicy.class)),
            new TransactionTemplate(mock(PlatformTransactionManager.class)),
             dispatcher, waiter, properties, llmGradingVersions,
            new ChallengePoolDrawService(challengeRepository, attemptRepository,
                    mock(ChallengePoolDrawJpaRepository.class), completeContent(),
                    mock(ObjectProvider.class), mock(ObjectProvider.class),
                    new TransactionTemplate(mock(PlatformTransactionManager.class)).getTransactionManager(),
                    new Random(0)),
            new ChallengeAccessPolicy(new RequestTeachingMemberships(mock(TeachingMembershipPort.class))));

    @BeforeEach
    void setUp() {
        when(challengeRepository.findByIdWithType("challenge-1")).thenReturn(Optional.of(challenge));
        when(courseGitConfigPort.findByCohortId(any(), any())).thenReturn(Optional.of(courseConfig));
        when(courseGitConfigPort.findByCohortId(any())).thenReturn(Optional.of(courseConfig));
        when(courseGitConfigPort.findByCourseId(any())).thenReturn(Optional.of(courseConfig));
        when(attemptRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(namingService.reserveAttemptName(any(), any(), any(), any())).thenReturn(
                new AttemptRepositoryName("add-two-numbers-professor-12345678-1", 1));
        when(llmGradingVersions.persistNewAttempt(any())).thenAnswer(invocation -> attemptRepository.save(invocation.getArgument(0)));
        when(engineStubResolver.resolveOrThrow("challenge-1")).thenReturn(
                StubEngineChallengeEntity.builder().id("challenge-1").title("Add two numbers").build());
        when(templateBindings.templateVersion(any())).thenReturn(TEMPLATE_SHA);
        org.mockito.Mockito.lenient().when(templateBindings.sourceFor(any(), any()))
                .thenReturn(AttemptTemplateBindingService.AttemptTemplateSource.CURRENT);
    }

    @Test
    void anAttemptOfAPublishedChallengeMayNameAnyOfItsRevisionsAndKeepsTheNamedOne() {
        java.util.UUID older = java.util.UUID.randomUUID();
        publishedWith(older, true);
        when(waiter.await(ATTEMPT_ID)).thenReturn(
                new AttemptProvisioningWaiter.Outcome(ProvisioningStatus.PROVISIONING, null));
        AttemptCreateRequest request = request();
        request.setPublicationId(older.toString());

        assertThatThrownBy(() -> service.start(request, "caller"))
                .isInstanceOf(AttemptProvisioningPendingException.class);

        assertThat(savedAttempt().getRequestedPublicationId()).isEqualTo(older);
    }

    @Test
    void aRevisionIdThatIsNotOfTheChallengeIsAConflictBeforeAnyWrite() {
        java.util.UUID unknown = java.util.UUID.randomUUID();
        publishedWith(unknown, false);
        AttemptCreateRequest request = request();
        request.setPublicationId(unknown.toString());

        assertThatThrownBy(() -> service.start(request, "caller"))
                .isInstanceOf(RepositoryConflictException.class)
                .hasMessageContaining("publication_id");

        verify(attemptRepository, never()).save(any());
    }

    private void publishedWith(java.util.UUID publicationId, boolean known) {
        ar.edu.utn.frc.tup.p4.publication.application.PublicationStore store =
                mock(ar.edu.utn.frc.tup.p4.publication.application.PublicationStore.class);
        ar.edu.utn.frc.tup.p4.publication.application.PublicationStore.StoredPublication latest =
                mock(ar.edu.utn.frc.tup.p4.publication.application.PublicationStore.StoredPublication.class);
        when(store.findLatest("challenge-1")).thenReturn(Optional.of(latest));
        when(store.findByPublicationId("challenge-1", publicationId))
                .thenReturn(known ? Optional.of(latest) : Optional.empty());
        service.setPublications(store);
    }

    @Test
    void capturesGradingConfigurationBeforeDispatchingWorkspaceProvisioning() {
        when(waiter.await(ATTEMPT_ID)).thenReturn(new AttemptProvisioningWaiter.Outcome(ProvisioningStatus.READY, null));

        service.start(request(), "caller");

        var order = org.mockito.Mockito.inOrder(llmGradingVersions, dispatcher);
        order.verify(llmGradingVersions).persistNewAttempt(any());
        order.verify(dispatcher).submitAfterCommit(ATTEMPT_ID);
    }

    @Test
    void theStartInsertsTheRowQueuesTheJobAndWaitsForTheWorkspace() {
        when(waiter.await(ATTEMPT_ID)).thenReturn(
                new AttemptProvisioningWaiter.Outcome(ProvisioningStatus.READY, null));

        AttemptResponse response = service.start(request(), "caller");

        verify(dispatcher).submitAfterCommit(ATTEMPT_ID);
        verify(waiter).await(ATTEMPT_ID);
        assertThat(response.getId()).isEqualTo(ATTEMPT_ID);
        assertThat(response.getStatus()).isEqualTo("STARTED");
        assertThat(response.getVersionCommitSha()).isEqualTo(TEMPLATE_SHA);
    }

    @Test
    void theInsertedRowCarriesTheIdentityAndTheProvisioningState() {
        when(waiter.await(ATTEMPT_ID)).thenReturn(
                new AttemptProvisioningWaiter.Outcome(ProvisioningStatus.PROVISIONING, null));

        assertThatThrownBy(() -> service.start(request(), "caller"))
                .isInstanceOf(AttemptProvisioningPendingException.class);

        AttemptEntity saved = savedAttempt();
        assertThat(saved.getProvisioningStatus()).isEqualTo(ProvisioningStatus.PROVISIONING);
        assertThat(saved.isWorkspaceReady()).isFalse();
        assertThat(saved.getRepositoryUrl()).isNull();
        assertThat(saved.getHeadSha()).isNull();
        assertThat(saved.getStudentId()).isEqualTo(STUDENT_ID);
        assertThat(saved.getStudentLegajo()).isEqualTo("12345678");
        assertThat(saved.getAuthorLogin()).isEqualTo(STUDENT_ID);
        assertThat(saved.getAuthorEmail()).isEqualTo("student@example.edu");
        assertThat(saved.getCourseCohortId()).isEqualTo(COURSE_COHORT_ID);
        assertThat(saved.getProvisioningAttempts()).isZero();
        assertThat(saved.getProvisioningUpdatedAt()).isNotNull();
    }

    @Test
    void aTimeoutWhileProvisioningAnswersTheRetryableConflictWithTheConfiguredHint() {
        properties.setRetryAfterSeconds(7);
        when(waiter.await(ATTEMPT_ID)).thenReturn(
                new AttemptProvisioningWaiter.Outcome(ProvisioningStatus.PROVISIONING, null));

        assertThatThrownBy(() -> service.start(request(), "caller"))
                .isInstanceOfSatisfying(AttemptProvisioningPendingException.class, pending -> {
                    assertThat(pending.getRetryAfterSeconds()).isEqualTo(7);
                    assertThat(pending.getAttemptId()).isEqualTo(ATTEMPT_ID);
                });
    }

    @Test
    void aFailedProvisioningReproducesTheFailureOfTheSynchronousGeneration() {
        when(waiter.await(ATTEMPT_ID)).thenReturn(new AttemptProvisioningWaiter.Outcome(
                ProvisioningStatus.FAILED, PracticalErrorCode.SERVICE_UNAVAILABLE.code()));

        assertThatThrownBy(() -> service.start(request(), "caller"))
                .isInstanceOf(ProviderTransientException.class);
    }

    @Test
    void aFailedTemplateReproducesTheUnprocessableTemplateFailure() {
        when(waiter.await(ATTEMPT_ID)).thenReturn(new AttemptProvisioningWaiter.Outcome(
                ProvisioningStatus.FAILED, PracticalErrorCode.PRACTICAL_TEMPLATE_NOT_READY.code()));

        assertThatThrownBy(() -> service.start(request(), "caller"))
                .isInstanceOf(ChallengeTemplateNotReadyException.class);
    }

    @Test
    void respondAsyncAnswersAtOnceWithoutWaitingNorTheWorkspaceData() {
        AttemptResponse response = service.start(request(), "caller", true);

        verifyNoInteractions(waiter);
        verify(dispatcher).submitAfterCommit(ATTEMPT_ID);
        assertThat(response.getId()).isEqualTo(ATTEMPT_ID);
        assertThat(response.getStatus()).isEqualTo("STARTED");
        assertThat(response.getVersionCommitSha()).isNull();
    }

    @Test
    void aReplayOfAReadyAttemptAnswersItWithoutProvisioningAgain() {
        AttemptEntity existing = attemptWithStatus(ProvisioningStatus.READY);
        when(attemptRepository.findByIdWithChallenge(ATTEMPT_ID)).thenReturn(Optional.of(existing));

        AttemptResponse response = service.start(request(), "caller");

        assertThat(response.getId()).isEqualTo(ATTEMPT_ID);
        assertThat(response.getVersionCommitSha()).isEqualTo(TEMPLATE_SHA);
        verify(attemptRepository, never()).save(any());
        verify(dispatcher, never()).submitAfterCommit(any());
        verifyNoInteractions(waiter);
    }

    @Test
    void aReplayCannotChangeTheCapturedPermission() {
        AttemptEntity existing = attemptWithStatus(ProvisioningStatus.READY);
        when(attemptRepository.findByIdWithChallenge(ATTEMPT_ID)).thenReturn(Optional.of(existing));

        service.start(request(), "caller");

        assertThat(existing.isLlmAllowed()).isTrue();
        verify(attemptRepository, never()).save(any());
    }

    @Test
    void aReplayWhileProvisioningWaitsForTheSameRowWithoutInsertingAgain() {
        AttemptEntity existing = attemptWithStatus(ProvisioningStatus.PROVISIONING);
        when(attemptRepository.findByIdWithChallenge(ATTEMPT_ID)).thenReturn(Optional.of(existing));
        when(waiter.await(ATTEMPT_ID)).thenReturn(
                new AttemptProvisioningWaiter.Outcome(ProvisioningStatus.PROVISIONING, null));

        assertThatThrownBy(() -> service.start(request(), "caller"))
                .isInstanceOf(AttemptProvisioningPendingException.class);

        verify(attemptRepository, never()).save(any());
        verify(dispatcher, never()).submitAfterCommit(any());
    }

    @Test
    void aReplayWithRespondAsyncAnswersTheRowAsItIs() {
        AttemptEntity existing = attemptWithStatus(ProvisioningStatus.PROVISIONING);
        when(attemptRepository.findByIdWithChallenge(ATTEMPT_ID)).thenReturn(Optional.of(existing));

        AttemptResponse response = service.start(request(), "caller", true);

        assertThat(response.getVersionCommitSha()).isNull();
        verifyNoInteractions(waiter);
    }

    @Test
    void aReplayOfAFailedAttemptQueuesItAgainAndWaits() {
        AttemptEntity failed = attemptWithStatus(ProvisioningStatus.FAILED);
        AttemptEntity requeued = attemptWithStatus(ProvisioningStatus.PROVISIONING);
        when(attemptRepository.findByIdWithChallenge(ATTEMPT_ID))
                .thenReturn(Optional.of(failed), Optional.of(requeued));
        when(attemptRepository.requeueFailed(eq(ATTEMPT_ID), eq(ProvisioningStatus.FAILED),
                eq(ProvisioningStatus.PROVISIONING), any())).thenReturn(1);
        when(waiter.await(ATTEMPT_ID)).thenReturn(
                new AttemptProvisioningWaiter.Outcome(ProvisioningStatus.READY, null));

        AttemptResponse response = service.start(request(), "caller");

        verify(dispatcher).submit(ATTEMPT_ID);
        verify(attemptRepository, never()).save(any());
        assertThat(response.getVersionCommitSha()).isEqualTo(TEMPLATE_SHA);
    }

    @Test
    void aReplayOfAFailedAttemptThatAnotherCallerAlreadyQueuedJustWaits() {
        AttemptEntity failed = attemptWithStatus(ProvisioningStatus.FAILED);
        when(attemptRepository.findByIdWithChallenge(ATTEMPT_ID)).thenReturn(Optional.of(failed));
        when(attemptRepository.requeueFailed(any(), any(), any(), any())).thenReturn(0);
        when(waiter.await(ATTEMPT_ID)).thenReturn(
                new AttemptProvisioningWaiter.Outcome(ProvisioningStatus.PROVISIONING, null));

        assertThatThrownBy(() -> service.start(request(), "caller"))
                .isInstanceOf(AttemptProvisioningPendingException.class);

        verify(dispatcher, never()).submit(any());
    }

    @Test
    void aReplayWithAnotherStudentIsAConflict() {
        when(attemptRepository.findByIdWithChallenge(ATTEMPT_ID))
                .thenReturn(Optional.of(attemptWithStatus(ProvisioningStatus.READY)));
        AttemptCreateRequest stranger =
                new AttemptCreateRequest(ATTEMPT_ID, "challenge-1", "another-student", COURSE_COHORT_ID, null);

        assertThatThrownBy(() -> service.start(stranger, "caller"))
                .isInstanceOf(RepositoryConflictException.class);

        verify(attemptRepository, never()).save(any());
        verify(dispatcher, never()).submit(any());
    }

    @Test
    void aReplayWithAnotherChallengeIsAConflict() {
        when(attemptRepository.findByIdWithChallenge(ATTEMPT_ID))
                .thenReturn(Optional.of(attemptWithStatus(ProvisioningStatus.READY)));
        AttemptCreateRequest other =
                new AttemptCreateRequest(ATTEMPT_ID, "challenge-2", STUDENT_ID, COURSE_COHORT_ID, null);

        assertThatThrownBy(() -> service.start(other, "caller"))
                .isInstanceOf(RepositoryConflictException.class);
    }

    @Test
    void aLostProvisioningInsertRaceAnswersTheWinnerInsteadOfFailing() {
        when(attemptRepository.save(any())).thenThrow(new DataIntegrityViolationException("duplicate attempt"));
        when(attemptRepository.findByIdWithChallenge(ATTEMPT_ID))
                .thenReturn(Optional.empty(), Optional.of(attemptWithStatus(ProvisioningStatus.PROVISIONING)));

        AttemptResponse response = service.start(request(), "caller", true);

        assertThat(response.getId()).isEqualTo(ATTEMPT_ID);
        verify(dispatcher, never()).submitAfterCommit(any());
    }

    @Test
    void aLostInsertRaceWithoutAVisibleWinnerKeepsTheOriginalFailure() {
        when(attemptRepository.save(any())).thenThrow(new DataIntegrityViolationException("duplicate attempt"));
        when(attemptRepository.findByIdWithChallenge(ATTEMPT_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.start(request(), "caller"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void theProvisioningStatusReportsTheRealPhase() {
        when(attemptRepository.findById(ATTEMPT_ID))
                .thenReturn(Optional.of(attemptWithStatus(ProvisioningStatus.PROVISIONING)));

        AttemptProvisioningStatusResponse status = service.provisioningStatus(ATTEMPT_ID);

        assertThat(status.getStatus()).isEqualTo(ProvisioningStatus.PROVISIONING);
        assertThat(status.isWorkspaceReady()).isFalse();
        assertThat(status.getRepositoryUrl()).isNull();
        assertThat(status.getVersionCommitSha()).isNull();
        assertThat(status.getFailureCode()).isNull();
    }

    @Test
    void theProvisioningStatusOfAFailedAttemptCarriesItsStableCode() {
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(
                AttemptEntity.builder()
                        .id(ATTEMPT_ID)
                        .practicalChallenge(challenge)
                        .studentId(STUDENT_ID)
                        .creationDatetime(Instant.now())
                        .provisioningStatus(ProvisioningStatus.FAILED)
                        .provisioningErrorCode("SERVICE_UNAVAILABLE")
                        .build()));

        AttemptProvisioningStatusResponse status = service.provisioningStatus(ATTEMPT_ID);

        assertThat(status.getStatus()).isEqualTo(ProvisioningStatus.FAILED);
        assertThat(status.isWorkspaceReady()).isFalse();
        assertThat(status.getFailureCode()).isEqualTo("SERVICE_UNAVAILABLE");
    }

    @Test
    void theProvisioningStatusOfAReadyAttemptReportsItsWorkspace() {
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(
                AttemptEntity.builder()
                        .id(ATTEMPT_ID)
                        .practicalChallenge(challenge)
                        .studentId(STUDENT_ID)
                        .creationDatetime(Instant.now())
                        .repositoryUrl("https://git.test/org/attempt")
                        .provisioningStatus(ProvisioningStatus.READY)
                        .build()));

        AttemptProvisioningStatusResponse status = service.provisioningStatus(ATTEMPT_ID);

        assertThat(status.getStatus()).isEqualTo(ProvisioningStatus.READY);
        assertThat(status.isWorkspaceReady()).isTrue();
        assertThat(status.getRepositoryUrl()).isEqualTo("https://git.test/org/attempt");
        assertThat(status.getVersionCommitSha()).isEqualTo(TEMPLATE_SHA);
    }

    @Test
    void aLegacyRowWithoutAProvisioningStatusReportsReady() {
        AttemptEntity legacy = AttemptEntity.builder()
                .id(ATTEMPT_ID)
                .practicalChallenge(challenge)
                .studentId(STUDENT_ID)
                .creationDatetime(Instant.now())
                .repositoryUrl("https://git.test/org/attempt")
                .provisioningStatus(null)
                .build();
        when(attemptRepository.findById(ATTEMPT_ID)).thenReturn(Optional.of(legacy));

        AttemptProvisioningStatusResponse status = service.provisioningStatus(ATTEMPT_ID);

        assertThat(status.isWorkspaceReady()).isTrue();
        assertThat(status.getStatus()).isEqualTo(ProvisioningStatus.READY);
        assertThat(status.getFailureCode()).isNull();
    }

    private AttemptEntity attemptWithStatus(ProvisioningStatus status) {
        return AttemptEntity.builder()
                .id(ATTEMPT_ID)
                .practicalChallenge(challenge)
                .studentId(STUDENT_ID)
                .creationDatetime(Instant.now())
                .provisioningStatus(status)
                .build();
    }

    private AttemptEntity savedAttempt() {
        ArgumentCaptor<AttemptEntity> captor = ArgumentCaptor.forClass(AttemptEntity.class);
        verify(attemptRepository).save(captor.capture());
        return captor.getValue();
    }

    private AttemptCreateRequest request() {
        return new AttemptCreateRequest(ATTEMPT_ID, "challenge-1", STUDENT_ID, COURSE_COHORT_ID, null);
    }
}
