package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.session.application.AssessmentAccessTokenRevokerPort;
import ar.edu.utn.frc.tup.p4.engine.feedback.PlatformDefaultLanguageProvider;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.llm.outbox.AttemptClosedOutboxService;
import ar.edu.utn.frc.tup.p4.events.kafka.AttemptFinalizedPayload;
import ar.edu.utn.frc.tup.p4.events.kafka.EventPublisher;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptAlreadyExecutedException;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.parameters.BackofficeParameterProperties;
import ar.edu.utn.frc.tup.p4.parameters.OrganizationParameterReader;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotReadyException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionSynchronizationUtils;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AttemptFreezeServiceTest {

    private static final String ATTEMPT_ID = "attempt-1";
    private static final String COMMIT_SHA = "0123456789abcdef0123456789abcdef01234567";

    private AttemptJpaRepository attemptRepository;
    private EventPublisher eventPublisher;
    private AssessmentAccessTokenRevokerPort tokenRevoker;
    private AttemptEntity attempt;
    private AttemptFreezeService service;
    private EvaluationRubricService rubrics;

    @BeforeEach
    void setUp() {
        attemptRepository = mock(AttemptJpaRepository.class);
        eventPublisher = mock(EventPublisher.class);
        tokenRevoker = mock(AssessmentAccessTokenRevokerPort.class);
        var beanFactory = new DefaultListableBeanFactory();
        beanFactory.registerSingleton("tokenRevoker", tokenRevoker);
        service = new AttemptFreezeService(attemptRepository, eventPublisher, null,
                beanFactory.getBeanProvider(AssessmentAccessTokenRevokerPort.class));
        rubrics = mock(EvaluationRubricService.class);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "rubrics", rubrics);

        attempt = AttemptEntity.builder()
                .id(ATTEMPT_ID)
                .practicalChallenge(PracticalChallengeEntity.builder().id("challenge-1").build())
                .repositoryUrl("https://git.test/org/student-repository")
                .creationDatetime(Instant.now())
                .studentId("student-1")
                .build();

        when(attemptRepository.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
    }

    @Test
    void freezeRecordsTheAiUsageProfileOnceTheAttemptIsClosedAndAProfileFailureDoesNotBreakIt() {
        var profiles = mock(ar.edu.utn.frc.tup.p4.assessment.evidence.application.AiUsageProfileService.class);
        service.setAiUsageProfiles(profiles);
        doThrow(new IllegalStateException("profile failed")).when(profiles).recordAtClose(ATTEMPT_ID);

        Instant frozenAt = service.freeze(ATTEMPT_ID, COMMIT_SHA);

        assertThat(frozenAt).isNotNull();
        verify(profiles).recordAtClose(ATTEMPT_ID);
        verify(eventPublisher).publishAttemptFinalized(any(AttemptFinalizedPayload.class));
    }

    @Test
    void freezeWaitsForTheCommitBeforeRecordingTheProfile() {
        var profiles = mock(ar.edu.utn.frc.tup.p4.assessment.evidence.application.AiUsageProfileService.class);
        service.setAiUsageProfiles(profiles);
        TransactionSynchronizationManager.initSynchronization();
        try {
            service.freeze(ATTEMPT_ID, COMMIT_SHA);

            verifyNoInteractions(profiles);
            TransactionSynchronizationUtils.triggerAfterCommit();
            verify(profiles).recordAtClose(ATTEMPT_ID);
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void refusesToFreezeAnAttemptWhoseWorkspaceIsStillBeingPrepared() {
        AttemptEntity pending = AttemptEntity.builder()
                .id(ATTEMPT_ID)
                .practicalChallenge(PracticalChallengeEntity.builder().id("challenge-1").build())
                .creationDatetime(Instant.now())
                .studentId("student-1")
                .provisioningStatus(ProvisioningStatus.PROVISIONING)
                .build();
        when(attemptRepository.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(pending));

        assertThatThrownBy(() -> service.freeze(ATTEMPT_ID, COMMIT_SHA))
                .isInstanceOf(WorkspaceNotReadyException.class);
        verify(attemptRepository, never()).save(any());
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void refusesToFreezeAnAttemptWhoseWorkspaceFailed() {
        AttemptEntity failed = AttemptEntity.builder()
                .id(ATTEMPT_ID)
                .practicalChallenge(PracticalChallengeEntity.builder().id("challenge-1").build())
                .creationDatetime(Instant.now())
                .studentId("student-1")
                .provisioningStatus(ProvisioningStatus.FAILED)
                .build();
        when(attemptRepository.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(failed));

        assertThatThrownBy(() -> service.freeze(ATTEMPT_ID, COMMIT_SHA))
                .isInstanceOf(WorkspaceNotReadyException.class)
                .hasMessageContaining("could not be prepared");
        verify(attemptRepository, never()).save(any());
    }

    @Test
    void registersTheDeliveredCommitForTheSimilarityComparison() {
        var similarity = mock(ar.edu.utn.frc.tup.p4.assessment.similarity.application.SimilarityJobPort.class);
        service.setSimilarityJobs(similarity);

        service.freeze(ATTEMPT_ID, COMMIT_SHA);

        verify(similarity).register(attempt);
    }

    @Test
    void doesNotRegisterAnAttemptThatClosedWithoutADeliveredCommit() {
        var similarity = mock(ar.edu.utn.frc.tup.p4.assessment.similarity.application.SimilarityJobPort.class);
        service.setSimilarityJobs(similarity);

        service.freezeAtDeadline(ATTEMPT_ID, null, "NONE", Instant.now());

        verify(similarity, never()).register(any());
    }

    @Test
    void freezesAnInProgressAttempt() {
        Instant submissionDatetime = service.freeze(ATTEMPT_ID, COMMIT_SHA);

        assertThat(submissionDatetime).isNotNull();
        assertThat(attempt.getSubmittedSha()).isEqualTo(COMMIT_SHA);
        assertThat(attempt.getSubmissionDatetime()).isEqualTo(submissionDatetime);
        verify(attemptRepository).save(attempt);
        verify(rubrics).pinBeforeSubmission(attempt);
        ArgumentCaptor<AttemptFinalizedPayload> finalized = ArgumentCaptor.forClass(AttemptFinalizedPayload.class);
        verify(eventPublisher).publishAttemptFinalized(finalized.capture());
        assertThat(finalized.getValue().getAttemptId()).isEqualTo(ATTEMPT_ID);
        assertThat(finalized.getValue().getSubmittedAt()).isEqualTo(submissionDatetime);
        verify(tokenRevoker).revoke(ATTEMPT_ID);
    }

    @Test
    void anSqlGitSubmitFreezesOnTheDeliveredCommitAndLeavesNothingForTheSandbox() {
        when(attemptRepository.save(any())).thenAnswer(call -> call.getArgument(0));

        AttemptEntity frozen = service.freezeSqlGit(ATTEMPT_ID, COMMIT_SHA, null, null);

        assertThat(frozen.getSubmittedSha()).isEqualTo(COMMIT_SHA);
        assertThat(frozen.isDispatchPending()).isFalse();
        ArgumentCaptor<AttemptFinalizedPayload> finalized = ArgumentCaptor.forClass(AttemptFinalizedPayload.class);
        verify(eventPublisher).publishAttemptFinalized(finalized.capture());
        assertThat(finalized.getValue().getAttemptId()).isEqualTo(ATTEMPT_ID);
        verify(tokenRevoker).revoke(ATTEMPT_ID);
    }

    @Test
    void anSqlGitDeadlineFreezeKeepsTheAssessmentTokenAndPublishesTheSameEvent() {
        Instant frozenAt = Instant.now();
        when(attemptRepository.save(any())).thenAnswer(call -> call.getArgument(0));

        AttemptEntity frozen = service.freezeSqlGit(ATTEMPT_ID, COMMIT_SHA, "PROVIDER_HEAD", frozenAt);

        assertThat(frozen.getSubmittedSha()).isEqualTo(COMMIT_SHA);
        assertThat(frozen.isDispatchPending()).isFalse();
        verify(eventPublisher).publishAttemptFinalized(any());
        verify(tokenRevoker, never()).revoke(any());
    }

    @Test
    void anSqlGitFreezeOfAnAttemptThatAlreadyClosedIsRefusedAndPublishesOnlyOnce() {
        when(attemptRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        service.freezeSqlGit(ATTEMPT_ID, COMMIT_SHA, null, null);

        assertThatThrownBy(() -> service.freezeSqlGit(ATTEMPT_ID, COMMIT_SHA, null, null))
                .isInstanceOf(AttemptAlreadyExecutedException.class);
        verify(eventPublisher, org.mockito.Mockito.times(1)).publishAttemptFinalized(any());
    }

    @Test
    void invalidRubricIsRejectedBeforeSubmissionOrPublishing() {
        when(rubrics.pinBeforeSubmission(attempt)).thenThrow(
                new ar.edu.utn.frc.tup.p4.exceptions.InvalidEvaluationRubricException("Unavailable rubric"));
        assertThatThrownBy(() -> service.freeze(ATTEMPT_ID, COMMIT_SHA))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.exceptions.InvalidEvaluationRubricException.class);
        assertThat(attempt.getSubmissionDatetime()).isNull();
        verify(attemptRepository, never()).save(any());
        verify(eventPublisher, never()).publishAttemptFinalized(any());
    }

    @Test
    void revokesTheTokenOnlyAfterTheTransactionCommits() {
        TransactionSynchronizationManager.initSynchronization();
        try {
            service.freeze(ATTEMPT_ID, COMMIT_SHA);

            verify(tokenRevoker, never()).revoke(any());

            TransactionSynchronizationUtils.triggerAfterCommit();

            verify(tokenRevoker).revoke(ATTEMPT_ID);
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void doesNotRevokeTheTokenWhenTheTransactionRollsBack() {
        TransactionSynchronizationManager.initSynchronization();
        try {
            service.freeze(ATTEMPT_ID, COMMIT_SHA);

            TransactionSynchronizationUtils.triggerAfterCompletion(
                    org.springframework.transaction.support.TransactionSynchronization.STATUS_ROLLED_BACK);

            verify(tokenRevoker, never()).revoke(any());
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void inlineSubmitRevokesTheTokenOnlyAfterTheTransactionCommits() {
        when(attemptRepository.save(attempt)).thenReturn(attempt);
        TransactionSynchronizationManager.initSynchronization();
        try {
            service.freezeInline(ATTEMPT_ID, null, null);

            verify(tokenRevoker, never()).revoke(any());

            TransactionSynchronizationUtils.triggerAfterCommit();

            verify(tokenRevoker).revoke(ATTEMPT_ID);
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void tokenRevocationFailureAfterCommitDoesNotPropagate() {
        doThrow(new IllegalStateException("Users unavailable")).when(tokenRevoker).revoke(ATTEMPT_ID);
        TransactionSynchronizationManager.initSynchronization();
        try {
            Instant submissionDatetime = service.freeze(ATTEMPT_ID, COMMIT_SHA);

            TransactionSynchronizationUtils.triggerAfterCommit();

            assertThat(submissionDatetime).isNotNull();
            assertThat(attempt.getSubmittedSha()).isEqualTo(COMMIT_SHA);
            verify(tokenRevoker, org.mockito.Mockito.times(3)).revoke(ATTEMPT_ID);
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void aTransientRevocationFailureIsRetriedAndASuccessStopsTheRetries() {
        doThrow(new IllegalStateException("Users restarting")).doNothing().when(tokenRevoker).revoke(ATTEMPT_ID);

        service.freeze(ATTEMPT_ID, COMMIT_SHA);

        verify(tokenRevoker, org.mockito.Mockito.times(2)).revoke(ATTEMPT_ID);
    }

    @Test
    void tokenRevocationFailureDoesNotPreventFreezing() {
        doThrow(new IllegalStateException("Users unavailable")).when(tokenRevoker).revoke(ATTEMPT_ID);

        Instant submissionDatetime = service.freeze(ATTEMPT_ID, COMMIT_SHA);

        assertThat(submissionDatetime).isNotNull();
        assertThat(attempt.getSubmittedSha()).isEqualTo(COMMIT_SHA);
        verify(attemptRepository).save(attempt);
        ArgumentCaptor<AttemptFinalizedPayload> finalized = ArgumentCaptor.forClass(AttemptFinalizedPayload.class);
        verify(eventPublisher).publishAttemptFinalized(finalized.capture());
        assertThat(finalized.getValue().getAttemptId()).isEqualTo(ATTEMPT_ID);
        assertThat(finalized.getValue().getSubmittedAt()).isEqualTo(submissionDatetime);
    }

    @Test
    void freezesWithoutACommitShaWhenTheAttemptWasNeverSynced() {
        Instant submissionDatetime = service.freeze(ATTEMPT_ID, null);

        assertThat(submissionDatetime).isNotNull();
        assertThat(attempt.getSubmittedSha()).isNull();
        assertThat(attempt.getSubmissionDatetime()).isNotNull();
    }

    @Test
    void rejectsAnAlreadyFrozenAttempt() {
        service.freeze(ATTEMPT_ID, COMMIT_SHA);

        assertThatThrownBy(() -> service.freeze(ATTEMPT_ID, "another-sha"))
                .isInstanceOf(AttemptAlreadyExecutedException.class);
        verify(eventPublisher).publishAttemptFinalized(any());
    }

    @Test
    void rejectsAMissingAttempt() {
        when(attemptRepository.findByIdForUpdate("missing")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.freeze("missing", COMMIT_SHA))
                .isInstanceOf(AttemptNotFoundException.class);
        verify(eventPublisher, never()).publishAttemptFinalized(any());
    }

    @Test
    void freezesAnInlineSubmitWithoutDispatchOrRubric() {
        when(attemptRepository.save(attempt)).thenReturn(attempt);

        AttemptEntity frozen = service.freezeInline(ATTEMPT_ID, null, null);

        assertThat(frozen.getSubmissionDatetime()).isNotNull();
        assertThat(frozen.getSubmittedSha()).isNull();
        assertThat(frozen.isDispatchPending()).isFalse();
        assertThat(frozen.isFrozenByDeadline()).isFalse();
        verify(rubrics, never()).pinBeforeSubmission(any());
        verify(tokenRevoker).revoke(ATTEMPT_ID);
        verify(eventPublisher).publishAttemptFinalized(any());
    }

    @Test
    void freezesAnInlineAttemptAtItsDeadlineWithoutRevokingTheToken() {
        when(attemptRepository.save(attempt)).thenReturn(attempt);
        Instant frozenAt = Instant.parse("2026-10-14T12:00:00Z");

        AttemptEntity frozen = service.freezeInline(ATTEMPT_ID, "AUTOSAVE", frozenAt);

        assertThat(frozen.getSubmissionDatetime()).isEqualTo(frozenAt);
        assertThat(frozen.isFrozenByDeadline()).isTrue();
        assertThat(frozen.getFreezeHeadSource()).isEqualTo("AUTOSAVE");
        assertThat(frozen.isDispatchPending()).isFalse();
        verify(tokenRevoker, never()).revoke(any());
    }

    @Test
    void doesNotEnqueueTheLlmOutboxForAVirtualPeerReview() {
        AttemptClosedOutboxService outbox = mock(AttemptClosedOutboxService.class);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "attemptClosedOutboxService", outbox);
        AttemptEntity vpcr = AttemptEntity.builder()
                .id(ATTEMPT_ID)
                .practicalChallenge(PracticalChallengeEntity.builder().id("challenge-vpcr")
                        .challengeType(ChallengeTypeEntity.builder()
                                .id("java-virtual-code-review-v1").build()).build())
                .creationDatetime(Instant.now())
                .studentId("student-1")
                .build();
        when(attemptRepository.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(vpcr));
        when(attemptRepository.save(vpcr)).thenReturn(vpcr);

        service.freezeInline(ATTEMPT_ID, null, null);

        verify(outbox, never()).enqueue(any());
    }

    @Test
    void enqueuesTheLlmOutboxForANonVpcrAttempt() {
        AttemptClosedOutboxService outbox = mock(AttemptClosedOutboxService.class);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "attemptClosedOutboxService", outbox);
        attempt = AttemptEntity.builder()
                .id(ATTEMPT_ID)
                .practicalChallenge(PracticalChallengeEntity.builder().id("challenge-1")
                        .challengeType(ChallengeTypeEntity.builder()
                                .id("java-bug-hunting-v1").build()).build())
                .creationDatetime(Instant.now())
                .studentId("student-1")
                .build();
        when(attemptRepository.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));
        when(attemptRepository.save(attempt)).thenReturn(attempt);

        service.freezeInline(ATTEMPT_ID, null, null);

        verify(outbox).enqueue(attempt);
    }

    @Test
    void refusesToFreezeAnInlineAttemptTwice() {
        attempt.recordSubmission(null);

        assertThatThrownBy(() -> service.freezeInline(ATTEMPT_ID, null, null))
                .isInstanceOf(AttemptAlreadyExecutedException.class);
        assertThatThrownBy(() -> service.freezeInline("missing", null, null))
                .isInstanceOf(AttemptNotFoundException.class);
    }

    private AttemptEntity attemptOf(String id, UUID organizationId) {
        AttemptEntity created = AttemptEntity.builder()
                .id(id)
                .organizationId(organizationId)
                .practicalChallenge(PracticalChallengeEntity.builder().id("challenge-1").build())
                .creationDatetime(Instant.now())
                .studentId("student-1")
                .build();
        when(attemptRepository.findByIdForUpdate(id)).thenReturn(Optional.of(created));
        when(attemptRepository.save(created)).thenReturn(created);
        return created;
    }

    private PlatformDefaultLanguageProvider wirePlatformLanguages(OrganizationParameterReader reader,
            Duration warmTimeout) {
        var factory = new DefaultListableBeanFactory();
        factory.registerSingleton("reader", reader);
        var properties = new BackofficeParameterProperties();
        properties.setPlatformLanguageTimeout(warmTimeout);
        var provider = new PlatformDefaultLanguageProvider(
                factory.getBeanProvider(OrganizationParameterReader.class), properties);
        service.setPlatformDefaultLanguage(provider);
        return provider;
    }

    private static void withAcceptLanguage(String header, Runnable action) {
        var request = new MockHttpServletRequest();
        request.addHeader("Accept-Language", header);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        try {
            action.run();
        } finally {
            RequestContextHolder.resetRequestAttributes();
        }
    }

    @Test
    void theAcceptLanguageOfTheSubmitRequestIsRecordedWithoutTouchingBackoffice() {
        UUID orgId = UUID.randomUUID();
        AttemptEntity submitted = attemptOf(ATTEMPT_ID, orgId);
        OrganizationParameterReader parameters = mock(OrganizationParameterReader.class);
        wirePlatformLanguages(parameters, Duration.ofSeconds(1));

        withAcceptLanguage("pt-BR,pt;q=0.9", () -> service.freeze(ATTEMPT_ID, COMMIT_SHA));

        assertThat(submitted.getFeedbackLanguage()).isEqualTo("pt");
        verifyNoInteractions(parameters);
    }

    @Test
    void aDeadlineFreezeWithoutRequestContextRecordsTheCachedPlatformDefaultLanguage() {
        UUID orgId = UUID.randomUUID();
        AttemptEntity expired = attemptOf("attempt-deadline", orgId);
        OrganizationParameterReader parameters = mock(OrganizationParameterReader.class);
        when(parameters.getOptionalString(orgId, "SYS-01")).thenReturn(Optional.of("en-US"));
        var languages = wirePlatformLanguages(parameters, Duration.ofSeconds(5));

        // The sweeper warms the cache outside any transaction, then freezes under the attempt lock.
        languages.warm(orgId);
        service.freezeAtDeadline("attempt-deadline", COMMIT_SHA, "DELIVERY_HEAD", Instant.now());

        assertThat(expired.getFeedbackLanguage()).isEqualTo("en");
        verify(parameters, times(1)).getOptionalString(orgId, "SYS-01");
    }

    @Test
    void aDeadlineFreezeWithoutRequestContextFallsBackToSpanishWhenBackofficeFails() {
        UUID orgId = UUID.randomUUID();
        AttemptEntity expired = attemptOf("attempt-deadline", orgId);
        OrganizationParameterReader parameters = mock(OrganizationParameterReader.class);
        when(parameters.getOptionalString(orgId, "SYS-01")).thenThrow(new IllegalStateException("backoffice down"));
        var languages = wirePlatformLanguages(parameters, Duration.ofSeconds(5));

        languages.warm(orgId);
        service.freezeAtDeadline("attempt-deadline", COMMIT_SHA, "DELIVERY_HEAD", Instant.now());

        assertThat(expired.getFeedbackLanguage()).isEqualTo("es");
        assertThat(expired.getStatus()).isNotEqualTo(AttemptStatus.IN_PROGRESS);
    }

    @Test
    void aSlowBackofficeNeverBlocksTheFreezeThatHoldsTheAttemptLock() throws Exception {
        UUID orgId = UUID.randomUUID();
        AttemptEntity expired = attemptOf("attempt-deadline", orgId);
        CountDownLatch release = new CountDownLatch(1);
        OrganizationParameterReader parameters = mock(OrganizationParameterReader.class);
        when(parameters.getOptionalString(orgId, "SYS-01")).thenAnswer(invocation -> {
            release.await(10, TimeUnit.SECONDS);
            return Optional.of("en");
        });
        var languages = wirePlatformLanguages(parameters, Duration.ofMillis(100));
        try {
            // Cold cache and a hung Backoffice: the freeze answers from the cache (es) instead of waiting.
            assertTimeoutPreemptively(Duration.ofSeconds(2), () ->
                    service.freezeAtDeadline("attempt-deadline", COMMIT_SHA, "DELIVERY_HEAD", Instant.now()));
            assertThat(expired.getFeedbackLanguage()).isEqualTo("es");

            // The warm-up outside the transaction is bounded by its own short timeout as well.
            assertTimeoutPreemptively(Duration.ofSeconds(2), () -> languages.warm(orgId));
        } finally {
            release.countDown();
        }
    }

    @Test
    void anUnsupportedAcceptLanguageWithAnUnavailablePlatformDefaultFallsBackToSpanish() {
        UUID orgId = UUID.randomUUID();
        AttemptEntity inline = attemptOf("attempt-inline", orgId);
        OrganizationParameterReader parameters = mock(OrganizationParameterReader.class);
        when(parameters.getOptionalString(orgId, "SYS-01")).thenReturn(Optional.empty());
        var languages = wirePlatformLanguages(parameters, Duration.ofSeconds(5));
        languages.warm(orgId);

        withAcceptLanguage("fr-FR,de;q=0.8", () -> service.freezeInline("attempt-inline", null, null));

        assertThat(inline.getFeedbackLanguage()).isEqualTo("es");
    }

    @Test
    void theFirstFreezePathKeepsItsFeedbackLanguage() {
        UUID orgId = UUID.randomUUID();
        AttemptEntity submitted = attemptOf(ATTEMPT_ID, orgId);
        wirePlatformLanguages(mock(OrganizationParameterReader.class), Duration.ofSeconds(1));
        withAcceptLanguage("pt-BR", () -> service.freeze(ATTEMPT_ID, COMMIT_SHA));
        assertThat(submitted.getFeedbackLanguage()).isEqualTo("pt");

        submitted.recordFeedbackLanguage("en");

        assertThat(submitted.getFeedbackLanguage()).isEqualTo("pt");
    }
}
