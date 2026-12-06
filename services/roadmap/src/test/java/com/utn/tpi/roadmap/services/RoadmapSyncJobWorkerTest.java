package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.entities.RoadmapSyncJobEntity;
import com.utn.tpi.roadmap.services.CourseSectionSyncService.SyncSummary;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.task.TaskExecutor;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.http.HttpStatus;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Ejecución de un job: completa con el resumen o registra el fallo con su
 * código, para que el frontend pueda explicarlo.
 */
class RoadmapSyncJobWorkerTest {

    private RoadmapSyncJobService jobs;

    private CourseSectionSyncService syncService;

    private RoadmapSyncJobWorker worker;

    private TaskExecutor executor;

    private SyncJobOrganizations organizations;

    private UUID jobId;

    private UUID cohort;

    @BeforeEach
    void setUp() {
        jobs = mock(RoadmapSyncJobService.class);
        syncService = mock(CourseSectionSyncService.class);
        executor = mock(TaskExecutor.class);
        organizations = mock(SyncJobOrganizations.class);
        worker = new RoadmapSyncJobWorker(jobs, syncService,
                new SyncJobProperties(true, 2000, 5000, 5, 5, java.time.Duration.ofMinutes(2), 2,
                        java.time.Duration.ofDays(7), java.time.Duration.ofDays(30)),
                executor, organizations);
        jobId = UUID.randomUUID();
        cohort = UUID.randomUUID();
        RoadmapSyncJobEntity job = RoadmapSyncJobEntity.queued(cohort, "key", UUID.randomUUID(), null,
                Instant.now());
        when(jobs.load(jobId)).thenReturn(job);
    }

    @Test
    void releasesAJobTheExecutorRejects() {
        when(organizations.withActiveJobs()).thenReturn(List.of(cohort));
        when(jobs.claimable()).thenReturn(List.of(jobId));
        when(jobs.claim(eq(jobId), anyString())).thenReturn(true);
        doThrow(new TaskRejectedException("pool full")).when(executor).execute(any(Runnable.class));

        worker.dispatch();

        verify(jobs).release(eq(jobId), anyString());
    }

    @Test
    void completesWithTheSummary() {
        when(syncService.sync(cohort)).thenReturn(new SyncSummary(4, 0, 0, 0, 62));

        worker.run(jobId);

        verify(jobs).complete(eq(jobId), anyString(),
                eq(new RoadmapSyncJobService.SyncJobSummary(4, 0, 0, 0, 62)));
        verify(jobs, never()).fail(any(), anyString(), any(), any(), anyInt());
    }

    @Test
    void registersATransientFailureWithItsStatus() {
        when(syncService.sync(cohort))
                .thenThrow(new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "courses.catalog-unavailable"));

        worker.run(jobId);

        verify(jobs).fail(eq(jobId), anyString(), eq("courses.catalog-unavailable"),
                any(Object[].class), eq(503));
    }

    @Test
    void registersAnUnexpectedFailureAsRetryable() {
        when(syncService.sync(cohort)).thenThrow(new IllegalStateException("boom"));

        worker.run(jobId);

        verify(jobs).fail(eq(jobId), anyString(), eq("sync.jobs-unexpected"),
                any(Object[].class), eq(500));
    }
}
