package com.utn.tpi.roadmap.services.recovery;

import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.RecoveryDtos.CandidateRequest;
import com.utn.tpi.roadmap.dtos.RecoveryDtos.JobView;
import com.utn.tpi.roadmap.dtos.RecoveryDtos.RegenerateMode;
import com.utn.tpi.roadmap.dtos.RecoveryDtos.RegenerateRequest;
import com.utn.tpi.roadmap.dtos.RecoveryDtos.SaveDraftRequest;
import com.utn.tpi.roadmap.entities.RecoveryChallengeCandidateEntity;
import com.utn.tpi.roadmap.entities.RecoveryGenerationJobEntity;
import com.utn.tpi.roadmap.models.RecoveryCandidateStatus;
import com.utn.tpi.roadmap.models.RecoveryJobStatus;
import com.utn.tpi.roadmap.models.RecoveryModality;
import com.utn.tpi.roadmap.repositories.RecoveryChallengeCandidateRepository;
import com.utn.tpi.roadmap.repositories.RecoveryGenerationJobRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.stubbing.Answer;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Estados y acciones del job de recuperación. */
@ExtendWith(MockitoExtension.class)
class RecoveryGenerationJobServiceTest {

    @Mock
    private RecoveryGenerationJobRepository jobs;

    @Mock
    private RecoveryChallengeCandidateRepository candidates;

    @Mock
    private RecoveryProvisioningService provisioning;

    @Mock
    private RecoveryStreamService stream;

    private RecoveryGenerationJobService service;

    private final UUID courseCohortId = UUID.randomUUID();
    private final UUID roadmapId = UUID.randomUUID();
    private final UUID sectionId = UUID.randomUUID();
    private final UUID jobId = UUID.randomUUID();
    private final UUID challengeId = UUID.randomUUID();
    private final Instant now = Instant.parse("2026-11-16T12:00:00Z");

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(now, ZoneOffset.UTC);
        RecoveryProperties properties = new RecoveryProperties(true, true, true, 3,
                List.of(Duration.ofSeconds(30), Duration.ofMinutes(2), Duration.ofMinutes(5)));
        service = new RecoveryGenerationJobService(jobs, candidates, provisioning, properties, clock, stream,
                new TransactionTemplate(new NoOpTransactionManager()));
    }

    @Test
    @DisplayName("guardar como borrador no publica y deja el job listo para otra propuesta")
    void saveDraft_shouldKeepCandidateAsDraftAndClearCurrent() {
        RecoveryGenerationJobEntity job = job(RecoveryJobStatus.READY_FOR_REVIEW);
        job.setCurrentChallengeId(challengeId);
        when(jobs.findByIdForUpdate(jobId)).thenReturn(Optional.of(job));
        when(candidates.findBySectionIdAndChallengeId(sectionId, challengeId)).thenReturn(Optional.empty());
        when(candidates.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        var view = service.saveDraft(jobId, new SaveDraftRequest(challengeId, "Borrador"));

        assertEquals(RecoveryJobStatus.DRAFT_SAVED, view.status());
        assertEquals(null, job.getCurrentChallengeId());
        verify(provisioning, never()).publish(any(), any(), any(), any());
    }

    @Test
    @DisplayName("cambiar de tipo descarta la propuesta y elige la otra modalidad")
    void regenerate_shouldToggleModalityAndDiscardCurrent() {
        RecoveryGenerationJobEntity job = job(RecoveryJobStatus.READY_FOR_REVIEW);
        job.setCurrentChallengeId(challengeId);
        job.setModality(RecoveryModality.THEORETICAL);
        RecoveryChallengeCandidateEntity candidate = RecoveryChallengeCandidateEntity.of(courseCohortId,
                roadmapId, sectionId, jobId, challengeId, "Quiz", RecoveryModality.THEORETICAL,
                com.utn.tpi.roadmap.models.RecoveryCandidateSource.GENERATED,
                RecoveryCandidateStatus.DRAFT, now);
        when(jobs.findByIdForUpdate(jobId)).thenReturn(Optional.of(job));
        when(candidates.findBySectionIdAndChallengeId(sectionId, challengeId)).thenReturn(Optional.of(candidate));

        var view = service.regenerate(jobId, new RegenerateRequest(RegenerateMode.OTHER, false));

        assertEquals(RecoveryJobStatus.QUEUED, view.status());
        assertEquals(RecoveryModality.PRACTICAL, view.modality());
        assertEquals(RecoveryCandidateStatus.DISCARDED, candidate.getStatus());
        assertEquals(null, job.getCurrentChallengeId());
    }

    @Test
    @DisplayName("publicar con éxito cierra el job y libera la sección")
    void publish_shouldFinishJob_whenProvisioningSucceeds() {
        RecoveryGenerationJobEntity job = job(RecoveryJobStatus.READY_FOR_REVIEW);
        UUID reviewer = UUID.randomUUID();
        when(jobs.findById(jobId)).thenReturn(Optional.of(job));
        when(jobs.findByIdForUpdate(jobId)).thenReturn(Optional.of(job));
        when(provisioning.publish(job, challengeId, "Recuperación", reviewer))
                .thenReturn(new RecoveryProvisioningService.PublishOutcome(true, UUID.randomUUID(),
                        challengeId, UUID.randomUUID()));

        var view = service.publish(jobId, challengeId, "Recuperación", reviewer);

        assertEquals(RecoveryJobStatus.DONE, view.status());
        assertEquals(null, job.getActiveSlot());
        assertEquals(reviewer, job.getReviewedBy());
    }

    @Test
    @DisplayName("publicar consulta al Motor antes de bloquear el job y escribir")
    void publish_shouldAskMotorBeforeLockingTheJob() {
        RecoveryGenerationJobEntity job = job(RecoveryJobStatus.READY_FOR_REVIEW);
        when(jobs.findById(jobId)).thenReturn(Optional.of(job));
        when(jobs.findByIdForUpdate(jobId)).thenReturn(Optional.of(job));

        service.publish(jobId, challengeId, null, UUID.randomUUID());

        InOrder order = inOrder(provisioning, jobs);
        order.verify(provisioning).requirePublishable(job, challengeId);
        order.verify(jobs).findByIdForUpdate(jobId);
        order.verify(provisioning).publish(job, challengeId, null, job.getReviewedBy());
    }

    @Test
    @DisplayName("un fallo del Motor deja la publicación para reintentar")
    void publish_shouldScheduleRetry_whenMotorIsUnavailable() {
        RecoveryGenerationJobEntity job = job(RecoveryJobStatus.READY_FOR_REVIEW);
        when(jobs.findById(jobId)).thenReturn(Optional.of(job));
        when(jobs.findByIdForUpdate(jobId)).thenReturn(Optional.of(job));
        doThrow(new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "motor.catalog-unavailable"))
                .when(provisioning).requirePublishable(any(), any());

        var view = service.publish(jobId, challengeId, null, UUID.randomUUID());

        assertEquals(RecoveryJobStatus.PUBLISHING, view.status());
        assertEquals(challengeId, view.currentChallengeId());
        assertEquals(1, view.attempts());
        assertEquals(now.plusSeconds(30), view.nextAttemptAt());
        verify(provisioning, never()).publish(any(), any(), any(), any());
    }

    @Test
    @DisplayName("un fallo al escribir también deja la publicación para reintentar")
    void publish_shouldScheduleRetry_whenTheWriteFails() {
        RecoveryGenerationJobEntity job = job(RecoveryJobStatus.READY_FOR_REVIEW);
        when(jobs.findById(jobId)).thenReturn(Optional.of(job));
        when(jobs.findByIdForUpdate(jobId)).thenReturn(Optional.of(job));
        when(provisioning.publish(any(), any(), any(), any())).thenThrow(new IllegalStateException("db"));

        var view = service.publish(jobId, challengeId, null, UUID.randomUUID());

        assertEquals(RecoveryJobStatus.PUBLISHING, view.status());
        assertEquals(1, view.attempts());
    }

    @Test
    @DisplayName("un error de negocio del Motor no consume reintentos ni toca el job")
    void publish_shouldPropagateClientError() {
        RecoveryGenerationJobEntity job = job(RecoveryJobStatus.READY_FOR_REVIEW);
        when(jobs.findById(jobId)).thenReturn(Optional.of(job));
        doThrow(new ApiException(HttpStatus.CONFLICT, "node.challenge-not-published", challengeId))
                .when(provisioning).requirePublishable(any(), any());

        assertThrows(ApiException.class, () -> service.publish(jobId, challengeId, null, UUID.randomUUID()));

        assertEquals(RecoveryJobStatus.READY_FOR_REVIEW, job.getStatus());
        assertEquals(0, job.getAttempts());
        verify(jobs, never()).findByIdForUpdate(any());
    }

    @Test
    @DisplayName("si el reintento lo cerró mientras respondía el Motor, publicar da 409")
    void publish_shouldConflict_whenTheJobWasClosedWhileTheMotorAnswered() {
        RecoveryGenerationJobEntity open = job(RecoveryJobStatus.PUBLISHING);
        RecoveryGenerationJobEntity closed = job(RecoveryJobStatus.DONE);
        when(jobs.findById(jobId)).thenReturn(Optional.of(open));
        when(jobs.findByIdForUpdate(jobId)).thenReturn(Optional.of(closed));

        ApiException conflict = assertThrows(ApiException.class,
                () -> service.publish(jobId, challengeId, null, UUID.randomUUID()));

        assertEquals(HttpStatus.CONFLICT, conflict.getStatusCode());
        verify(provisioning, never()).publish(any(), any(), any(), any());
    }

    @Test
    @DisplayName("el reintento saltea un job que otra instancia ya reservó")
    void retryPending_shouldSkipJobsClaimedElsewhere() {
        when(jobs.findDueIds(RecoveryJobStatus.PUBLISHING, now)).thenReturn(List.of(jobId));
        when(jobs.claimDue(eq(jobId), eq(now), eq(now.plus(Duration.ofMinutes(2))), any()))
                .thenReturn(0);

        assertEquals(0, service.retryPending());

        verify(provisioning, never()).requirePublishable(any(), any());
        verify(provisioning, never()).publish(any(), any(), any(), any());
    }

    @Test
    @DisplayName("el reintento reserva el job, consulta al Motor y recién después escribe")
    void retryPending_shouldClaimAskMotorThenPublish() {
        RecoveryGenerationJobEntity job = job(RecoveryJobStatus.PUBLISHING);
        job.setCurrentChallengeId(challengeId);
        when(jobs.findDueIds(RecoveryJobStatus.PUBLISHING, now)).thenReturn(List.of(jobId));
        when(jobs.claimDue(eq(jobId), eq(now), eq(now.plus(Duration.ofMinutes(2))), any()))
                .thenAnswer(leaseOn(job));
        when(jobs.findById(jobId)).thenReturn(Optional.of(job));
        when(jobs.findByIdForUpdate(jobId)).thenReturn(Optional.of(job));

        assertEquals(1, service.retryPending());

        InOrder order = inOrder(jobs, provisioning);
        order.verify(jobs).claimDue(any(), any(), any(), any());
        order.verify(provisioning).requirePublishable(job, challengeId);
        order.verify(jobs).findByIdForUpdate(jobId);
        order.verify(provisioning).publish(job, challengeId, null, job.getReviewedBy());
        assertEquals(RecoveryJobStatus.DONE, job.getStatus());
    }

    @Test
    @DisplayName("lockActiveJobOfSection bloquea el job activo y no hace nada si no hay")
    void lockActiveJobOfSection_shouldLockTheActiveJob() {
        RecoveryGenerationJobEntity active = job(RecoveryJobStatus.QUEUED);
        UUID sectionId = UUID.randomUUID();
        when(jobs.findFirstBySectionIdAndActiveSlotIsNotNullOrderByCreatedAtDesc(sectionId))
                .thenReturn(Optional.of(active));
        when(jobs.findByIdForUpdate(jobId)).thenReturn(Optional.of(active));

        assertEquals(Optional.of(active.getId()), service.lockActiveJobOfSection(sectionId));

        UUID other = UUID.randomUUID();
        when(jobs.findFirstBySectionIdAndActiveSlotIsNotNullOrderByCreatedAtDesc(other))
                .thenReturn(Optional.empty());
        assertEquals(Optional.empty(), service.lockActiveJobOfSection(other));
    }

    @Test
    @DisplayName("el reintento no publica un job que el docente canceló mientras respondía el Motor")
    void retryPending_shouldNotPublish_whenTheJobWasCancelledMeanwhile() {
        RecoveryGenerationJobEntity snapshot = job(RecoveryJobStatus.PUBLISHING);
        snapshot.setCurrentChallengeId(challengeId);
        RecoveryGenerationJobEntity cancelled = job(RecoveryJobStatus.CANCELLED);
        when(jobs.findDueIds(RecoveryJobStatus.PUBLISHING, now)).thenReturn(List.of(jobId));
        when(jobs.claimDue(any(), any(), any(), any())).thenAnswer(leaseOn(snapshot, cancelled));
        when(jobs.findById(jobId)).thenReturn(Optional.of(snapshot));
        when(jobs.findByIdForUpdate(jobId)).thenReturn(Optional.of(cancelled));

        service.retryPending();

        verify(provisioning, never()).publish(any(), any(), any(), any());
        assertEquals(RecoveryJobStatus.CANCELLED, cancelled.getStatus());
    }

    @Test
    @DisplayName("si el Motor sigue caído, el reintento agenda el próximo intento")
    void retryPending_shouldScheduleNextAttempt_whenMotorFails() {
        RecoveryGenerationJobEntity job = job(RecoveryJobStatus.PUBLISHING);
        job.setCurrentChallengeId(challengeId);
        when(jobs.findDueIds(RecoveryJobStatus.PUBLISHING, now)).thenReturn(List.of(jobId));
        when(jobs.claimDue(any(), any(), any(), any())).thenAnswer(leaseOn(job));
        when(jobs.findById(jobId)).thenReturn(Optional.of(job));
        when(jobs.findByIdForUpdate(jobId)).thenReturn(Optional.of(job));
        doThrow(new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "motor.catalog-unavailable"))
                .when(provisioning).requirePublishable(any(), any());

        service.retryPending();

        assertEquals(RecoveryJobStatus.PUBLISHING, job.getStatus());
        assertEquals(1, job.getAttempts());
        assertEquals(now.plusSeconds(30), job.getNextAttemptAt());
        verify(provisioning, never()).publish(any(), any(), any(), any());
    }

    @Test
    @DisplayName("un job sin desafío se agota sin consultar al Motor")
    void retryPending_shouldExhaust_whenThereIsNoChallenge() {
        RecoveryGenerationJobEntity job = job(RecoveryJobStatus.PUBLISHING);
        job.setCurrentChallengeId(null);
        when(jobs.findDueIds(RecoveryJobStatus.PUBLISHING, now)).thenReturn(List.of(jobId));
        when(jobs.claimDue(any(), any(), any(), any())).thenAnswer(leaseOn(job));
        when(jobs.findById(jobId)).thenReturn(Optional.of(job));
        when(jobs.findByIdForUpdate(jobId)).thenReturn(Optional.of(job));

        service.retryPending();

        assertEquals(RecoveryJobStatus.EXHAUSTED, job.getStatus());
        assertEquals("recovery.challenge-required", job.getErrorCode());
        verify(provisioning, never()).requirePublishable(any(), any());
    }

    @Test
    @DisplayName("el reintento no publica el desafío viejo si el docente eligió otro mientras respondía el Motor")
    void retryPending_shouldNotPublish_whenTheChallengeChangedMeanwhile() {
        UUID newChallengeId = UUID.randomUUID();
        RecoveryGenerationJobEntity snapshot = job(RecoveryJobStatus.PUBLISHING);
        snapshot.setCurrentChallengeId(challengeId);
        RecoveryGenerationJobEntity current = job(RecoveryJobStatus.PUBLISHING);
        current.setCurrentChallengeId(newChallengeId);
        when(jobs.findDueIds(RecoveryJobStatus.PUBLISHING, now)).thenReturn(List.of(jobId));
        when(jobs.claimDue(any(), any(), any(), any())).thenAnswer(leaseOn(snapshot, current));
        when(jobs.findById(jobId)).thenReturn(Optional.of(snapshot));
        when(jobs.findByIdForUpdate(jobId)).thenReturn(Optional.of(current));

        service.retryPending();

        verify(provisioning, never()).publish(any(), any(), any(), any());
        assertEquals(RecoveryJobStatus.PUBLISHING, current.getStatus());
        assertEquals(newChallengeId, current.getCurrentChallengeId());
        assertEquals(0, current.getAttempts());
    }

    @Test
    @DisplayName("el reintento no agenda el fallo sobre un desafío que el docente ya reemplazó")
    void retryPending_shouldNotScheduleFailure_whenTheChallengeChangedMeanwhile() {
        UUID newChallengeId = UUID.randomUUID();
        RecoveryGenerationJobEntity snapshot = job(RecoveryJobStatus.PUBLISHING);
        snapshot.setCurrentChallengeId(challengeId);
        RecoveryGenerationJobEntity current = job(RecoveryJobStatus.PUBLISHING);
        current.setCurrentChallengeId(newChallengeId);
        when(jobs.findDueIds(RecoveryJobStatus.PUBLISHING, now)).thenReturn(List.of(jobId));
        when(jobs.claimDue(any(), any(), any(), any())).thenAnswer(leaseOn(snapshot, current));
        when(jobs.findById(jobId)).thenReturn(Optional.of(snapshot));
        when(jobs.findByIdForUpdate(jobId)).thenReturn(Optional.of(current));
        doThrow(new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "motor.catalog-unavailable"))
                .when(provisioning).requirePublishable(any(), any());

        service.retryPending();

        assertEquals(0, current.getAttempts());
        assertEquals(null, current.getErrorCode());
    }

    @Test
    @DisplayName("un job sin desafío no se agota si el docente le asignó uno mientras tanto")
    void retryPending_shouldNotExhaust_whenAChallengeWasAssignedMeanwhile() {
        RecoveryGenerationJobEntity snapshot = job(RecoveryJobStatus.PUBLISHING);
        snapshot.setCurrentChallengeId(null);
        RecoveryGenerationJobEntity current = job(RecoveryJobStatus.PUBLISHING);
        current.setCurrentChallengeId(challengeId);
        when(jobs.findDueIds(RecoveryJobStatus.PUBLISHING, now)).thenReturn(List.of(jobId));
        when(jobs.claimDue(any(), any(), any(), any())).thenAnswer(leaseOn(snapshot, current));
        when(jobs.findById(jobId)).thenReturn(Optional.of(snapshot));
        when(jobs.findByIdForUpdate(jobId)).thenReturn(Optional.of(current));

        service.retryPending();

        assertEquals(RecoveryJobStatus.PUBLISHING, current.getStatus());
        assertEquals(null, current.getErrorCode());
    }

    @Test
    @DisplayName("un 4xx del Motor agota el reintento sin gastar intentos en algo que no va a cambiar")
    void retryPending_shouldExhaust_whenTheMotorRejectsTheChallenge() {
        RecoveryGenerationJobEntity job = job(RecoveryJobStatus.PUBLISHING);
        job.setCurrentChallengeId(challengeId);
        job.setAttempts(1);
        when(jobs.findDueIds(RecoveryJobStatus.PUBLISHING, now)).thenReturn(List.of(jobId));
        when(jobs.claimDue(any(), any(), any(), any())).thenAnswer(leaseOn(job));
        when(jobs.findById(jobId)).thenReturn(Optional.of(job));
        when(jobs.findByIdForUpdate(jobId)).thenReturn(Optional.of(job));
        doThrow(new ApiException(HttpStatus.CONFLICT, "node.challenge-not-published", challengeId))
                .when(provisioning).requirePublishable(any(), any());

        service.retryPending();

        assertEquals(RecoveryJobStatus.EXHAUSTED, job.getStatus());
        assertEquals("node.challenge-not-published", job.getErrorCode());
        assertEquals(1, job.getAttempts());
        assertEquals(null, job.getNextAttemptAt());
        assertEquals(challengeId, job.getCurrentChallengeId());
        verify(provisioning, never()).publish(any(), any(), any(), any());
        verify(stream).publish(eq(courseCohortId), eq("recovery_retry_exhausted"), any());
    }

    @Test
    @DisplayName("un 4xx al escribir (candidato archivado) también agota el reintento")
    void retryPending_shouldExhaust_whenTheWriteRejectsTheChallenge() {
        RecoveryGenerationJobEntity job = job(RecoveryJobStatus.PUBLISHING);
        job.setCurrentChallengeId(challengeId);
        when(jobs.findDueIds(RecoveryJobStatus.PUBLISHING, now)).thenReturn(List.of(jobId));
        when(jobs.claimDue(any(), any(), any(), any())).thenAnswer(leaseOn(job));
        when(jobs.findById(jobId)).thenReturn(Optional.of(job));
        when(jobs.findByIdForUpdate(jobId)).thenReturn(Optional.of(job));
        when(provisioning.publish(any(), any(), any(), any()))
                .thenThrow(new ApiException(HttpStatus.CONFLICT, "recovery.candidate-archived", challengeId));

        service.retryPending();

        assertEquals(RecoveryJobStatus.EXHAUSTED, job.getStatus());
        assertEquals("recovery.candidate-archived", job.getErrorCode());
        assertEquals(0, job.getAttempts());
    }

    @Test
    @DisplayName("un 4xx no agota un job que el docente tocó mientras respondía el Motor")
    void retryPending_shouldNotExhaust_whenTheJobChangedWhileTheMotorRejected() {
        RecoveryGenerationJobEntity job = job(RecoveryJobStatus.PUBLISHING);
        job.setCurrentChallengeId(challengeId);
        when(jobs.findDueIds(RecoveryJobStatus.PUBLISHING, now)).thenReturn(List.of(jobId));
        when(jobs.claimDue(any(), any(), any(), any())).thenAnswer(leaseOn(job));
        when(jobs.findById(jobId)).thenReturn(Optional.of(job));
        when(jobs.findByIdForUpdate(jobId)).thenReturn(Optional.of(job));
        doAnswer(invocation -> {
            job.touch(now);
            throw new ApiException(HttpStatus.CONFLICT, "node.challenge-not-published", challengeId);
        }).when(provisioning).requirePublishable(any(), any());

        service.retryPending();

        assertEquals(RecoveryJobStatus.PUBLISHING, job.getStatus());
        assertEquals(null, job.getErrorCode());
    }

    @Test
    @DisplayName("el reintento no cierra el job si el docente volvió a publicar el mismo desafío y falló")
    void retryPending_shouldNotFinish_whenAManualPublishOfTheSameChallengeFailedMeanwhile() {
        RecoveryGenerationJobEntity job = job(RecoveryJobStatus.PUBLISHING);
        job.setCurrentChallengeId(challengeId);
        job.setAttempts(1);
        Instant manualRetryAt = now.plus(Duration.ofMinutes(2));
        when(jobs.findDueIds(RecoveryJobStatus.PUBLISHING, now)).thenReturn(List.of(jobId));
        when(jobs.claimDue(any(), any(), any(), any())).thenAnswer(leaseOn(job));
        when(jobs.findById(jobId)).thenReturn(Optional.of(job));
        when(jobs.findByIdForUpdate(jobId)).thenReturn(Optional.of(job));
        // Mientras el Motor responde al worker, el pedido manual (con la reserva
        // vencida) publica el mismo desafío, falla y agenda su propio reintento.
        doAnswer(invocation -> {
            job.touch(now);
            job.setAttempts(2);
            job.setErrorCode("recovery.publish-failed");
            job.setNextAttemptAt(manualRetryAt);
            return null;
        }).when(provisioning).requirePublishable(any(), any());

        service.retryPending();

        verify(provisioning, never()).publish(any(), any(), any(), any());
        assertEquals(RecoveryJobStatus.PUBLISHING, job.getStatus());
        assertEquals(challengeId, job.getCurrentChallengeId());
        assertEquals(2, job.getAttempts());
        assertEquals(manualRetryAt, job.getNextAttemptAt());
        assertEquals("recovery.publish-failed", job.getErrorCode());
    }

    @Test
    @DisplayName("publicar da 409 sin consultar al Motor si un reintento tiene el job reservado")
    void publish_shouldConflict_whenARetryHoldsTheLease() {
        RecoveryGenerationJobEntity job = leased(now.plusSeconds(60));
        when(jobs.findById(jobId)).thenReturn(Optional.of(job));

        ApiException conflict = assertThrows(ApiException.class,
                () -> service.publish(jobId, challengeId, null, UUID.randomUUID()));

        assertEquals(HttpStatus.CONFLICT, conflict.getStatusCode());
        verify(provisioning, never()).requirePublishable(any(), any());
        verify(jobs, never()).findByIdForUpdate(any());
    }

    @Test
    @DisplayName("si un reintento reservó el job mientras respondía el Motor, el fallo manual no lo pisa")
    void publish_shouldNotOverwriteALeasedJob_whenTheManualPublishFails() {
        RecoveryGenerationJobEntity open = job(RecoveryJobStatus.PUBLISHING);
        open.setCurrentChallengeId(challengeId);
        open.setAttempts(1);
        Instant leaseUntil = now.plusSeconds(60);
        RecoveryGenerationJobEntity claimed = leased(leaseUntil);
        UUID leaseId = claimed.getPublishLeaseId();
        when(jobs.findById(jobId)).thenReturn(Optional.of(open));
        when(jobs.findByIdForUpdate(jobId)).thenReturn(Optional.of(claimed));
        doThrow(new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "motor.catalog-unavailable"))
                .when(provisioning).requirePublishable(any(), any());

        ApiException conflict = assertThrows(ApiException.class,
                () -> service.publish(jobId, challengeId, null, UUID.randomUUID()));

        assertEquals(HttpStatus.CONFLICT, conflict.getStatusCode());
        assertEquals(1, claimed.getAttempts());
        assertEquals(leaseUntil, claimed.getNextAttemptAt());
        assertEquals(leaseId, claimed.getPublishLeaseId());
    }

    @Test
    @DisplayName("una reserva vencida no frena la publicación manual, que la anula al escribir")
    void publish_shouldTakeOverAnExpiredLease() {
        RecoveryGenerationJobEntity job = leased(now.minusSeconds(1));
        when(jobs.findById(jobId)).thenReturn(Optional.of(job));
        when(jobs.findByIdForUpdate(jobId)).thenReturn(Optional.of(job));

        var view = service.publish(jobId, challengeId, null, UUID.randomUUID());

        assertEquals(RecoveryJobStatus.DONE, view.status());
        assertEquals(null, job.getPublishLeaseId());
    }

    private RecoveryGenerationJobEntity leased(Instant leaseUntil) {
        RecoveryGenerationJobEntity job = job(RecoveryJobStatus.PUBLISHING);
        job.setCurrentChallengeId(challengeId);
        job.setAttempts(1);
        job.setNextAttemptAt(leaseUntil);
        job.setPublishLeaseId(UUID.randomUUID());
        return job;
    }

    @Test
    @DisplayName("nuevo desafío crea un job manual teórico")
    void manual_shouldQueueTheoreticalJob() {
        RecoveryGenerationJobEntity job = job(RecoveryJobStatus.QUEUED);
        UUID professorId = UUID.randomUUID();
        when(provisioning.createManualJob(sectionId, RecoveryModality.THEORETICAL, professorId))
                .thenReturn(job);

        var view = service.manual(sectionId, professorId);

        assertEquals(RecoveryJobStatus.QUEUED, view.status());
        assertEquals(RecoveryModality.THEORETICAL, view.modality());
    }

    @Test
    @DisplayName("la propuesta generada queda para revisión")
    void candidateReady_shouldRequestReview() {
        RecoveryGenerationJobEntity job = job(RecoveryJobStatus.GENERATING);
        when(jobs.findByIdForUpdate(jobId)).thenReturn(Optional.of(job));
        when(candidates.findBySectionIdAndChallengeId(sectionId, challengeId)).thenReturn(Optional.empty());
        when(candidates.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        var view = service.candidateReady(jobId, new CandidateRequest(challengeId, "Quiz"));

        assertEquals(RecoveryJobStatus.READY_FOR_REVIEW, view.status());
        assertEquals(challengeId, view.currentChallengeId());
    }

    @Test
    @DisplayName("cancelar bloquea el job y no pisa un DONE que el reintento ya confirmó")
    void cancel_shouldNotOverwriteAJobTheRetryAlreadyFinished() {
        RecoveryGenerationJobEntity done = job(RecoveryJobStatus.PUBLISHING);
        done.finish(RecoveryJobStatus.DONE, now);
        when(jobs.findByIdForUpdate(jobId)).thenReturn(Optional.of(done));

        var view = service.cancel(jobId);

        assertEquals(RecoveryJobStatus.DONE, view.status());
        verify(jobs, never()).findById(any());
    }

    @Test
    @DisplayName("todas las escrituras del docente toman el lock del job")
    void teacherWrites_shouldLockTheJob() {
        when(jobs.findByIdForUpdate(jobId)).thenAnswer(invocation -> Optional.of(job(RecoveryJobStatus.QUEUED)));

        service.generationStarted(jobId);
        service.defer(jobId);
        service.resume(jobId);
        service.generationFailed(jobId, null);
        service.regenerate(jobId, null);
        service.cancel(jobId);

        verify(jobs, times(6)).findByIdForUpdate(jobId);
        verify(jobs, never()).findById(any());
    }

    @Test
    @DisplayName("un 404 del Motor en el reintento cuenta como intento fallido y no agota el job")
    void retryPending_shouldCountAttempt_whenTheMotorDoesNotKnowTheChallenge() {
        RecoveryGenerationJobEntity job = job(RecoveryJobStatus.PUBLISHING);
        job.setCurrentChallengeId(challengeId);
        when(jobs.findDueIds(RecoveryJobStatus.PUBLISHING, now)).thenReturn(List.of(jobId));
        when(jobs.claimDue(any(), any(), any(), any())).thenAnswer(leaseOn(job));
        when(jobs.findById(jobId)).thenReturn(Optional.of(job));
        when(jobs.findByIdForUpdate(jobId)).thenReturn(Optional.of(job));
        doThrow(new ApiException(HttpStatus.NOT_FOUND, "node.challenge-unknown", challengeId))
                .when(provisioning).requirePublishable(any(), any());

        service.retryPending();

        assertEquals(RecoveryJobStatus.PUBLISHING, job.getStatus());
        assertEquals(1, job.getAttempts());
        assertEquals("recovery.publish-failed", job.getErrorCode());
        assertEquals(now.plusSeconds(30), job.getNextAttemptAt());
    }

    @Test
    @DisplayName("si falla la reserva de un job, el reintento sigue con los demás")
    void retryPending_shouldContinue_whenAClaimFails() {
        UUID other = UUID.randomUUID();
        when(jobs.findDueIds(RecoveryJobStatus.PUBLISHING, now)).thenReturn(List.of(jobId, other));
        when(jobs.claimDue(eq(jobId), any(), any(), any())).thenThrow(new IllegalStateException("lock timeout"));
        when(jobs.claimDue(eq(other), any(), any(), any())).thenReturn(0);

        assertEquals(0, service.retryPending());

        verify(jobs).claimDue(eq(other), any(), any(), any());
    }

    @Test
    @DisplayName("si el Motor no conoce el desafío en el último intento, se agota con ese motivo")
    void retryPending_shouldKeepTheLastReason_whenAttemptsRunOut() {
        RecoveryGenerationJobEntity job = job(RecoveryJobStatus.PUBLISHING);
        job.setCurrentChallengeId(challengeId);
        job.setAttempts(2);
        when(jobs.findDueIds(RecoveryJobStatus.PUBLISHING, now)).thenReturn(List.of(jobId));
        when(jobs.claimDue(any(), any(), any(), any())).thenAnswer(leaseOn(job));
        when(jobs.findById(jobId)).thenReturn(Optional.of(job));
        when(jobs.findByIdForUpdate(jobId)).thenReturn(Optional.of(job));
        doThrow(new ApiException(HttpStatus.NOT_FOUND, "node.challenge-unknown", challengeId))
                .when(provisioning).requirePublishable(any(), any());

        service.retryPending();

        assertEquals(RecoveryJobStatus.EXHAUSTED, job.getStatus());
        assertEquals(3, job.getAttempts());
        assertEquals("node.challenge-unknown", job.getErrorCode());
    }

    @Test
    @DisplayName("una sección borrada agota el reintento en el acto, sin gastar intentos")
    void retryPending_shouldExhaust_whenTheSectionIsGone() {
        RecoveryGenerationJobEntity job = job(RecoveryJobStatus.PUBLISHING);
        job.setCurrentChallengeId(challengeId);
        when(jobs.findDueIds(RecoveryJobStatus.PUBLISHING, now)).thenReturn(List.of(jobId));
        when(jobs.claimDue(any(), any(), any(), any())).thenAnswer(leaseOn(job));
        when(jobs.findById(jobId)).thenReturn(Optional.of(job));
        when(jobs.findByIdForUpdate(jobId)).thenReturn(Optional.of(job));
        when(provisioning.publish(any(), any(), any(), any()))
                .thenThrow(new ApiException(HttpStatus.NOT_FOUND, "section.not-found", sectionId));

        service.retryPending();

        assertEquals(RecoveryJobStatus.EXHAUSTED, job.getStatus());
        assertEquals(0, job.getAttempts());
        assertEquals("section.not-found", job.getErrorCode());
    }

    @Test
    @DisplayName("retomar un job que un reintento tiene reservado responde 409 y no toca la reserva")
    void resume_shouldRejectALeasedJob() {
        Instant leaseUntil = now.plusSeconds(60);
        RecoveryGenerationJobEntity claimed = leased(leaseUntil);
        UUID leaseId = claimed.getPublishLeaseId();
        int attempts = claimed.getAttempts();
        when(jobs.findByIdForUpdate(jobId)).thenReturn(Optional.of(claimed));

        ApiException conflict = assertThrows(ApiException.class, () -> service.resume(jobId));

        assertEquals(HttpStatus.CONFLICT, conflict.getStatusCode());
        assertEquals(attempts, claimed.getAttempts());
        assertEquals(leaseUntil, claimed.getNextAttemptAt());
        assertEquals(leaseId, claimed.getPublishLeaseId());
    }

    @Test
    @DisplayName("mientras hay una reserva, la vista no muestra su vencimiento como próximo intento")
    void jobView_shouldHideNextAttempt_whileLeased() {
        RecoveryGenerationJobEntity job = job(RecoveryJobStatus.PUBLISHING);
        job.setNextAttemptAt(now.plus(Duration.ofMinutes(2)));
        job.setPublishLeaseId(UUID.randomUUID());

        assertEquals(null, JobView.of(job, now).nextAttemptAt());

        job.touch(now);
        assertEquals(now.plus(Duration.ofMinutes(2)),
                JobView.of(job, now).nextAttemptAt());
    }

    @Test
    @DisplayName("con la reserva vencida (la instancia se cayó), la vista muestra que el job está atrasado")
    void jobView_shouldShowNextAttempt_whenTheLeaseExpired() {
        RecoveryGenerationJobEntity job = job(RecoveryJobStatus.PUBLISHING);
        Instant expired = now.minusSeconds(10);
        job.setNextAttemptAt(expired);
        job.setPublishLeaseId(UUID.randomUUID());

        assertEquals(expired, JobView.of(job, now).nextAttemptAt());
    }

    /** La reserva graba su id y su vencimiento en las copias del job que ve cada lectura. */
    private static Answer<Integer> leaseOn(RecoveryGenerationJobEntity... copies) {
        return invocation -> {
            for (RecoveryGenerationJobEntity copy : copies) {
                copy.setNextAttemptAt(invocation.getArgument(2));
                copy.setPublishLeaseId(invocation.getArgument(3));
            }
            return 1;
        };
    }

    private RecoveryGenerationJobEntity job(RecoveryJobStatus status) {
        RecoveryGenerationJobEntity job = RecoveryGenerationJobEntity.queued(courseCohortId, roadmapId, sectionId,
                null, challengeId, null, RecoveryModality.THEORETICAL, now);
        ReflectionTestUtils.setField(job, "id", jobId);
        job.setStatus(status);
        job.setActiveSlot(sectionId);
        return job;
    }

    /** Transacciones vacías: los tests unitarios solo miran el orden y el estado. */
    private static final class NoOpTransactionManager implements PlatformTransactionManager {

        @Override
        public TransactionStatus getTransaction(TransactionDefinition definition) {
            return new SimpleTransactionStatus();
        }

        @Override
        public void commit(TransactionStatus status) {
            // Nada que confirmar.
        }

        @Override
        public void rollback(TransactionStatus status) {
            // Nada que deshacer.
        }
    }
}
