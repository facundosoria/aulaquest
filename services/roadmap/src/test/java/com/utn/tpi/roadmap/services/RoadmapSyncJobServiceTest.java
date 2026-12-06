package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.dtos.SyncJobDtos.SyncJobView;
import com.utn.tpi.roadmap.entities.RoadmapSyncJobEntity;
import com.utn.tpi.roadmap.models.SyncJobStatus;
import com.utn.tpi.roadmap.repositories.RoadmapSyncJobRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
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

/**
 * Reglas de la cola de sincronización: un job activo por cohorte, estado solo
 * para quien lo pidió, y reintento únicamente ante fallas transitorias.
 */
class RoadmapSyncJobServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-10T01:00:00Z");

    private RoadmapSyncJobRepository jobs;

    private RoadmapSyncJobService service;

    private UUID cohort;

    private UUID professor;

    @BeforeEach
    void setUp() {
        jobs = mock(RoadmapSyncJobRepository.class);
        PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
        when(transactions.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        service = new RoadmapSyncJobService(jobs, properties(), Clock.fixed(NOW, ZoneOffset.UTC),
                new TransactionTemplate(transactions));
        cohort = UUID.randomUUID();
        professor = UUID.randomUUID();
    }

    private static SyncJobProperties properties() {
        return new SyncJobProperties(true, 2000, 5000, 5, 5, Duration.ofMinutes(2), 2,
                Duration.ofDays(7), Duration.ofDays(30));
    }

    @Test
    void enqueuesAQueuedJob() {
        when(jobs.findByCourseCohortIdAndIdempotencyKey(cohort, "key-1")).thenReturn(Optional.empty());
        when(jobs.findFirstByCourseCohortIdAndActiveSlotIsNotNullOrderByRequestedAtDesc(cohort))
                .thenReturn(Optional.empty());

        SyncJobView view = service.enqueue(cohort, professor, "key-1", "trace-1");

        assertThat(view.status()).isEqualTo(SyncJobStatus.QUEUED);
        assertThat(view.courseCohortId()).isEqualTo(cohort);
        verify(jobs).saveAndFlush(any(RoadmapSyncJobEntity.class));
    }

    @Test
    void requeuesAFailedJobWithTheSameKey() {
        RoadmapSyncJobEntity failed = failedJob("key-failed");
        when(jobs.findByCourseCohortIdAndIdempotencyKey(cohort, "key-failed"))
                .thenReturn(Optional.of(failed));
        when(jobs.findFirstByCourseCohortIdAndActiveSlotIsNotNullOrderByRequestedAtDesc(cohort))
                .thenReturn(Optional.empty());

        SyncJobView view = service.enqueue(cohort, professor, "key-failed", null);

        assertThat(view.id()).isEqualTo(failed.getId());
        assertThat(view.status()).isEqualTo(SyncJobStatus.QUEUED);
        assertThat(failed.getAttempts()).isZero();
        assertThat(failed.getActiveSlot()).isEqualTo(cohort);
        assertThat(failed.getLastErrorCode()).isNull();
        verify(jobs).saveAndFlush(failed);
    }

    @Test
    void returnsTheActiveJobInsteadOfRequeuingAFailedOne() {
        RoadmapSyncJobEntity failed = failedJob("key-failed");
        RoadmapSyncJobEntity active = RoadmapSyncJobEntity.queued(cohort, "other", professor, null, NOW);
        ReflectionTestUtils.setField(active, "id", UUID.randomUUID());
        when(jobs.findByCourseCohortIdAndIdempotencyKey(cohort, "key-failed"))
                .thenReturn(Optional.of(failed));
        when(jobs.findFirstByCourseCohortIdAndActiveSlotIsNotNullOrderByRequestedAtDesc(cohort))
                .thenReturn(Optional.of(active));

        SyncJobView view = service.enqueue(cohort, professor, "key-failed", null);

        assertThat(view.id()).isEqualTo(active.getId());
        verify(jobs, never()).saveAndFlush(any());
    }

    @Test
    void returnsADoneJobWithTheSameKeyWithoutRequeueingIt() {
        RoadmapSyncJobEntity done = RoadmapSyncJobEntity.queued(cohort, "key-done", professor, null, NOW);
        ReflectionTestUtils.setField(done, "id", UUID.randomUUID());
        done.setStatus(SyncJobStatus.DONE);
        done.setActiveSlot(null);
        when(jobs.findByCourseCohortIdAndIdempotencyKey(cohort, "key-done"))
                .thenReturn(Optional.of(done));

        SyncJobView view = service.enqueue(cohort, professor, "key-done", null);

        assertThat(view.id()).isEqualTo(done.getId());
        assertThat(view.status()).isEqualTo(SyncJobStatus.DONE);
        verify(jobs, never()).saveAndFlush(any());
    }

    @Test
    void returnsTheActiveJobForTheSameCohort() {
        RoadmapSyncJobEntity active = RoadmapSyncJobEntity.queued(cohort, "old", professor, null, NOW);
        ReflectionTestUtils.setField(active, "id", UUID.randomUUID());
        when(jobs.findByCourseCohortIdAndIdempotencyKey(cohort, "key-2")).thenReturn(Optional.empty());
        when(jobs.findFirstByCourseCohortIdAndActiveSlotIsNotNullOrderByRequestedAtDesc(cohort))
                .thenReturn(Optional.of(active));

        SyncJobView view = service.enqueue(cohort, professor, "key-2", null);

        assertThat(view.id()).isEqualTo(active.getId());
        verify(jobs, never()).saveAndFlush(any());
    }

    @Test
    void returnsTheLatestJobWhenTheActiveOneFinishesBeforeTheConflictReread() {
        RoadmapSyncJobEntity finished = RoadmapSyncJobEntity.queued(cohort, "other", professor, null, NOW);
        ReflectionTestUtils.setField(finished, "id", UUID.randomUUID());
        finished.setStatus(SyncJobStatus.DONE);
        when(jobs.findByCourseCohortIdAndIdempotencyKey(cohort, "key-3")).thenReturn(Optional.empty());
        when(jobs.findFirstByCourseCohortIdAndActiveSlotIsNotNullOrderByRequestedAtDesc(cohort))
                .thenReturn(Optional.empty());
        when(jobs.findFirstByCourseCohortIdOrderByRequestedAtDesc(cohort)).thenReturn(Optional.of(finished));
        org.mockito.Mockito.doThrow(new org.springframework.dao.DataIntegrityViolationException("active slot"))
                .when(jobs).saveAndFlush(any(RoadmapSyncJobEntity.class));

        SyncJobView view = service.enqueue(cohort, professor, "key-3", null);

        assertThat(view.id()).isEqualTo(finished.getId());
    }

    @Test
    void statusRejectsAJobFromAnotherCohort() {
        when(jobs.findByIdAndCourseCohortId(any(), eq(cohort))).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.status(cohort, UUID.randomUUID()))
                .isInstanceOf(ApiException.class)
                .satisfies(error -> assertThat(((ApiException) error).getStatusCode())
                        .isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    void releasesARejectedJobWithoutConsumingAnAttempt() {
        UUID id = UUID.randomUUID();

        service.release(id, "worker-1");

        verify(jobs).release(id, SyncJobStatus.QUEUED, SyncJobStatus.RUNNING, "worker-1");
    }

    @Test
    void retriesTransientFailuresWithBackoff() {
        RoadmapSyncJobEntity job = runningJob(2);

        service.fail(job.getId(), "worker-1", "courses.catalog-unavailable", new Object[0], 503);

        assertThat(job.getStatus()).isEqualTo(SyncJobStatus.QUEUED);
        assertThat(job.getNextAttemptAt()).isAfter(NOW);
        assertThat(job.getLastErrorCode()).isEqualTo("SERVICE_UNAVAILABLE");
    }

    @Test
    void doesNotRetryBusinessFailures() {
        RoadmapSyncJobEntity job = runningJob(1);

        service.fail(job.getId(), "worker-1", "course.section-order-invalid", new Object[0], 400);

        assertThat(job.getStatus()).isEqualTo(SyncJobStatus.FAILED);
        assertThat(job.getLastErrorCode()).isEqualTo("ROADMAP_COURSES_SECTION_ORDER_INVALID");
        assertThat(job.getActiveSlot()).isNull();
    }

    @Test
    void stopsRetryingAfterTheMaximumAttempts() {
        RoadmapSyncJobEntity job = runningJob(5);

        service.fail(job.getId(), "worker-1", "courses.catalog-unavailable", new Object[0], 503);

        assertThat(job.getStatus()).isEqualTo(SyncJobStatus.FAILED);
    }

    private RoadmapSyncJobEntity failedJob(String key) {
        RoadmapSyncJobEntity job = RoadmapSyncJobEntity.queued(cohort, key, professor, null, NOW);
        ReflectionTestUtils.setField(job, "id", UUID.randomUUID());
        job.setStatus(SyncJobStatus.FAILED);
        job.setActiveSlot(null);
        job.setAttempts(5);
        job.setFinishedAt(NOW);
        job.setLastErrorCode("COURSE_SECTION_ORDER_INVALID");
        job.setLastErrorStatus(400);
        return job;
    }

    private RoadmapSyncJobEntity runningJob(int attempts) {
        RoadmapSyncJobEntity job = RoadmapSyncJobEntity.queued(cohort, "key", professor, null, NOW);
        ReflectionTestUtils.setField(job, "id", UUID.randomUUID());
        job.setStatus(SyncJobStatus.RUNNING);
        job.setLockedBy("worker-1");
        job.setAttempts(attempts);
        when(jobs.findById(job.getId())).thenReturn(Optional.of(job));
        return job;
    }
}
