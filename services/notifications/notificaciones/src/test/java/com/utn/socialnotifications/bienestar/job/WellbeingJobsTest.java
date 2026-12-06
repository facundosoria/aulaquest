package com.utn.socialnotifications.bienestar.job;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.bienestar.model.WellbeingRecalculation;
import com.utn.socialnotifications.bienestar.model.WellbeingSignals;
import com.utn.socialnotifications.bienestar.repository.WellbeingProcessedEventRepository;
import com.utn.socialnotifications.bienestar.repository.WellbeingSignalsRepository;
import com.utn.socialnotifications.bienestar.service.WellbeingCalculationService;
import com.utn.socialnotifications.bienestar.service.WellbeingRecalculationService;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

/** The scheduled wellbeing jobs: daily and weekly recalculation, the dispatcher and the cleanup. */
class WellbeingJobsTest {

    private static final Instant NOW = Instant.parse("2026-10-30T12:00:00Z");

    private final WellbeingSignalsRepository signals = mock(WellbeingSignalsRepository.class);
    private final WellbeingRecalculationService recalculations = mock(WellbeingRecalculationService.class);
    private final WellbeingCalculationService calculations = mock(WellbeingCalculationService.class);

    @Test
    void everyActivePairIsQueuedDailyAndAtWeekClose() {
        final WellbeingSignals ana = new WellbeingSignals(UUID.randomUUID(), UUID.randomUUID(), NOW);
        when(signals.findByActiveTrue(any(Pageable.class))).thenReturn(new PageImpl<>(List.of(ana)));
        final WellbeingBulkRecalculationJob job = new WellbeingBulkRecalculationJob(signals, recalculations);

        job.enqueueDailyRecalculation();
        job.enqueueWeekCloseRecalculation();

        verify(recalculations, times(2)).enqueue(ana.getStudentId(), ana.getCourseId());
    }

    @Test
    void aFailedRecalculationIsRetriedLaterAndTheRestGoOn() {
        final WellbeingRecalculation failing = new WellbeingRecalculation(UUID.randomUUID(), UUID.randomUUID(), NOW,
                NOW);
        final WellbeingRecalculation fine = new WellbeingRecalculation(UUID.randomUUID(), UUID.randomUUID(), NOW, NOW);
        when(recalculations.claimDue(10)).thenReturn(List.of(failing, fine));
        doThrow(new IllegalStateException("db")).when(calculations)
                .recalculate(failing.getStudentId(), failing.getCourseId());

        new WellbeingRecalculationDispatcherJob(recalculations, calculations, 10).dispatchDue();

        verify(recalculations).retryLater(failing.getStudentId(), failing.getCourseId());
        verify(calculations).recalculate(fine.getStudentId(), fine.getCourseId());
    }

    @Test
    void retryLaterExceptionDoesNotAbortSubsequentPairs() {
        final UUID studentA = UUID.randomUUID(), courseA = UUID.randomUUID();
        final UUID studentB = UUID.randomUUID(), courseB = UUID.randomUUID();
        final WellbeingRecalculation failing = new WellbeingRecalculation(studentA, courseA, NOW, NOW);
        final WellbeingRecalculation next = new WellbeingRecalculation(studentB, courseB, NOW, NOW);
        when(recalculations.claimDue(10)).thenReturn(List.of(failing, next));
        doThrow(new IllegalStateException("calc failed")).when(calculations).recalculate(studentA, courseA);
        doThrow(new DataIntegrityViolationException("dup key")).when(recalculations).retryLater(studentA, courseA);

        new WellbeingRecalculationDispatcherJob(recalculations, calculations, 10).dispatchDue();

        verify(calculations).recalculate(studentB, courseB);
    }

    @Test
    void processedEventsOlderThanTheRetentionAreDeleted() {
        final WellbeingProcessedEventRepository events = mock(WellbeingProcessedEventRepository.class);
        when(events.deleteByProcessedAtBefore(any())).thenReturn(3L, 0L);
        final WellbeingCleanupJob job = new WellbeingCleanupJob(events, 30, Clock.fixed(NOW, ZoneOffset.UTC));

        job.purgeProcessedEvents();
        job.purgeProcessedEvents();

        verify(events, times(2)).deleteByProcessedAtBefore(NOW.minusSeconds(30L * 86_400));
    }
}
