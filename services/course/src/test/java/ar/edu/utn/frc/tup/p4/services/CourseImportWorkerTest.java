package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseImportViolationDto;
import ar.edu.utn.frc.tup.p4.entities.CohortImport;
import ar.edu.utn.frc.tup.p4.exceptions.CourseException;
import ar.edu.utn.frc.tup.p4.security.OrganizationScope;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.core.task.TaskExecutor;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Execution of a queued import: completes through the service or records the failure with its code
 * and violations, retrying only transient errors.
 */
class CourseImportWorkerTest {

    private CourseImportService service;

    private CourseImportWorker worker;

    private TaskExecutor executor;

    private UUID importId;

    private CohortImport item;

    @BeforeEach
    void setUp() {
        service = mock(CourseImportService.class);
        executor = mock(TaskExecutor.class);
        worker = new CourseImportWorker(service,
                new CourseImportJobProperties(true, 2000, 5000, 3, 3, Duration.ofMinutes(10), 1),
                executor);
        importId = UUID.randomUUID();
        item = new CohortImport();
        item.setImportId(importId);
        item.setStatus(CohortImport.CREATING);
        item.setAttempts(1);
        item.setCreatedBy(UUID.randomUUID());
        item.setOrganizationId(UUID.randomUUID());
        when(service.load(importId)).thenReturn(item);
    }

    @Test
    void completesTheCreationThroughTheService() {
        worker.run(importId);

        verify(service).process(eq(importId), anyString());
        verify(service, never()).fail(any(), anyString(), any(), any());
    }

    @Test
    void recordsABusinessRejectionWithoutRetrying() {
        doThrow(new CourseException(HttpStatus.BAD_REQUEST,
                CourseErrorCodeDto.COURSE_IMPORT_NAME_TAKEN, Map.of("path", "cohort.display_name"), "taken"))
                .when(service).process(eq(importId), anyString());

        worker.run(importId);

        verify(service).fail(eq(importId), eq("COURSE_IMPORT_NAME_TAKEN"), eq(List.<CourseImportViolationDto>of()),
                isNull());
    }

    @Test
    void failsAtOnceWhenAReusedServiceRejectsTheDocument() {
        doThrow(new ResponseStatusException(HttpStatus.CONFLICT, "The course base is archived"))
                .when(service).process(eq(importId), anyString());

        worker.run(importId);

        verify(service).fail(eq(importId), eq("COURSE_IMPORT_INVALID"),
                eq(List.of(new CourseImportViolationDto("COURSE_IMPORT_INVALID", "payload",
                        "The course base is archived"))), isNull());
    }

    @Test
    void retriesARejectedDownstreamAuthorization() {
        doThrow(new ResponseStatusException(HttpStatus.UNAUTHORIZED, "token expired"))
                .when(service).process(eq(importId), anyString());

        worker.run(importId);

        verify(service).fail(eq(importId), eq("COURSE_IMPORT_INVALID"),
                eq(List.<CourseImportViolationDto>of()), any(LocalDateTime.class));
    }

    @Test
    void retriesTransientFailuresWhileAttemptsRemain() {
        doThrow(new IllegalStateException("database down")).when(service).process(eq(importId), anyString());

        worker.run(importId);

        ArgumentCaptor<LocalDateTime> retryAt = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(service).fail(eq(importId), eq("COURSE_IMPORT_INVALID"),
                eq(List.<CourseImportViolationDto>of()), retryAt.capture());
        assertThat(retryAt.getValue())
                .isAfter(LocalDateTime.now(Clock.systemUTC()))
                .isBefore(LocalDateTime.now(Clock.systemUTC()).plusSeconds(30));
    }

    @Test
    void keepsTheSchedulerAliveWhileTheSchemaIsNotReady() {
        doThrow(new DataAccessResourceFailureException("column ci1_0.attempts does not exist"))
                .when(service).failExhausted(3);

        worker.dispatch();

        verify(service).failExhausted(3);
        verify(service, never()).claimable(anyInt(), anyInt());
    }

    @Test
    void stopsRetryingWhenAttemptsAreExhausted() {
        item.setAttempts(3);
        doThrow(new IllegalStateException("database down")).when(service).process(eq(importId), anyString());

        worker.run(importId);

        verify(service).fail(eq(importId), eq("COURSE_IMPORT_INVALID"),
                eq(List.<CourseImportViolationDto>of()), isNull());
    }

    @Test
    void runsTheCreationAsThePersistedCreatorInItsOrganization() {
        AtomicReference<String> actor = new AtomicReference<>();
        AtomicReference<UUID> organization = new AtomicReference<>();
        doAnswer(invocation -> {
            actor.set(SecurityContextHolder.getContext().getAuthentication().getName());
            organization.set(OrganizationScope.current());
            return null;
        }).when(service).process(eq(importId), anyString());

        worker.run(importId);

        assertThat(actor.get()).isEqualTo(item.getCreatedBy().toString());
        assertThat(organization.get()).isEqualTo(item.getOrganizationId());
    }

    @Test
    void returnsTheClaimToTheQueueWhenThePoolRejectsTheJob() {
        when(service.claimable(3, 3)).thenReturn(List.of(importId));
        when(service.claim(eq(importId), anyString(), any(), eq(3))).thenReturn(true);
        doThrow(new TaskRejectedException("full")).when(executor).execute(any());

        worker.dispatch();

        verify(service).failExhausted(3);
        verify(service).release(eq(importId), anyString());
    }

    @Test
    void renewsOnlyTheClaimsThePoolAccepted() {
        when(service.claimable(3, 3)).thenReturn(List.of(importId));
        when(service.claim(eq(importId), anyString(), any(), eq(3))).thenReturn(true);

        worker.dispatch();
        worker.heartbeat();

        verify(service).heartbeat(anyString(), any(), eq(Set.of(importId)));
    }

    @Test
    void doesNotRenewAClaimThePoolRejected() {
        when(service.claimable(3, 3)).thenReturn(List.of(importId));
        when(service.claim(eq(importId), anyString(), any(), eq(3))).thenReturn(true);
        doThrow(new TaskRejectedException("full")).when(executor).execute(any());

        worker.dispatch();
        worker.heartbeat();

        verify(service).heartbeat(anyString(), any(), eq(Set.<UUID>of()));
    }
}
