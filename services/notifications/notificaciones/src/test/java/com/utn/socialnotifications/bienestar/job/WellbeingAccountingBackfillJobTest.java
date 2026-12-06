package com.utn.socialnotifications.bienestar.job;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.bienestar.model.WellbeingSignals;
import com.utn.socialnotifications.bienestar.port.AccountingAccountPort;
import com.utn.socialnotifications.bienestar.port.AccountingAccountSnapshot;
import com.utn.socialnotifications.bienestar.repository.WellbeingSignalsRepository;
import com.utn.socialnotifications.bienestar.service.WellbeingLivesLimitService;
import com.utn.socialnotifications.bienestar.service.WellbeingSignalService;
import com.utn.socialnotifications.chat.course.service.CourseProjectionService;
import com.utn.socialnotifications.support.Organizations;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class WellbeingAccountingBackfillJobTest {

    private static final UUID COURSE = UUID.randomUUID();
    private static final UUID STUDENT = UUID.randomUUID();
    private static final UUID OTHER = UUID.randomUUID();
    private static final UUID ORGANIZATION = Organizations.ORG_A;
    private static final Instant NOW = Instant.parse("2026-10-24T03:30:00Z");

    private WellbeingSignalsRepository signalsRepository;
    private AccountingAccountPort accounting;
    private WellbeingSignalService signalService;
    private WellbeingLivesLimitService livesLimitService;
    private CourseProjectionService courseProjectionService;
    private WellbeingAccountingBackfillJob job;

    @BeforeEach
    void setUp() {
        signalsRepository = mock(WellbeingSignalsRepository.class);
        accounting = mock(AccountingAccountPort.class);
        signalService = mock(WellbeingSignalService.class);
        livesLimitService = mock(WellbeingLivesLimitService.class);
        courseProjectionService = mock(CourseProjectionService.class);
        when(courseProjectionService.ownerOf(COURSE)).thenReturn(Optional.of(ORGANIZATION));
        when(livesLimitService.maxLives(COURSE, ORGANIZATION)).thenReturn(Optional.of(5));
        job = new WellbeingAccountingBackfillJob(signalsRepository, accounting, signalService,
                livesLimitService, courseProjectionService, Clock.fixed(NOW, ZoneOffset.UTC), true);
    }

    @Test
    void recoversOnlyThePairsWithoutALivesSignal() {
        WellbeingSignals pending = new WellbeingSignals(STUDENT, COURSE, NOW.minusSeconds(3600));
        WellbeingSignals alreadyLoaded = new WellbeingSignals(OTHER, COURSE, NOW.minusSeconds(3600));
        alreadyLoaded.applyLives(2, 3, true, NOW.minusSeconds(60));
        when(signalsRepository.findByActiveTrue()).thenReturn(List.of(pending, alreadyLoaded));
        when(accounting.accountFor(COURSE, ORGANIZATION, STUDENT)).thenReturn(
                Optional.of(new AccountingAccountSnapshot(4, false, 1)));

        job.backfill();

        verify(signalService).recordLivesSignal(STUDENT, COURSE, 4, 5, false, NOW);
        verify(accounting, never()).accountFor(COURSE, ORGANIZATION, OTHER);
    }

    @Test
    void fillsTheNeverLostFlagForAPairThatAlreadyHasABalance() {
        WellbeingSignals partial = new WellbeingSignals(STUDENT, COURSE, NOW.minusSeconds(3600));
        partial.applyLives(2, 3, null, NOW.minusSeconds(60));
        when(signalsRepository.findByActiveTrue()).thenReturn(List.of(partial));
        when(accounting.accountFor(COURSE, ORGANIZATION, STUDENT)).thenReturn(
                Optional.of(new AccountingAccountSnapshot(2, true, 0)));

        job.backfill();

        verify(signalService).recordLivesSignal(STUDENT, COURSE, 2, 5, true, NOW);
    }

    @Test
    void doesNothingWhenDisabled() {
        job = new WellbeingAccountingBackfillJob(signalsRepository, accounting, signalService,
                livesLimitService, courseProjectionService, Clock.fixed(NOW, ZoneOffset.UTC), false);

        job.backfill();

        verifyNoInteractions(signalsRepository, accounting, signalService);
    }

    @Test
    void skipsAPairWithoutAnAccount() {
        WellbeingSignals pending = new WellbeingSignals(STUDENT, COURSE, NOW.minusSeconds(3600));
        when(signalsRepository.findByActiveTrue()).thenReturn(List.of(pending));
        when(accounting.accountFor(COURSE, ORGANIZATION, STUDENT)).thenReturn(Optional.empty());

        job.backfill();

        verify(signalService, never()).recordLivesSignal(any(), any(), any(), any(), any(), any());
    }

    @Test
    void oneFailureDoesNotStopTheJob() {
        WellbeingSignals pending = new WellbeingSignals(STUDENT, COURSE, NOW.minusSeconds(3600));
        when(signalsRepository.findByActiveTrue()).thenReturn(List.of(pending));
        when(accounting.accountFor(COURSE, ORGANIZATION, STUDENT)).thenThrow(new IllegalStateException("gateway down"));

        job.backfill();

        verify(signalService, never()).recordLivesSignal(any(), any(), any(), any(), any(), any());
    }
}
