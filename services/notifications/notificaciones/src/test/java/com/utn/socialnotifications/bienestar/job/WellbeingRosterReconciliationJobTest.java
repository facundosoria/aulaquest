package com.utn.socialnotifications.bienestar.job;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.bienestar.model.WellbeingSignals;
import com.utn.socialnotifications.bienestar.repository.WellbeingSignalsRepository;
import com.utn.socialnotifications.bienestar.service.WellbeingRecalculationService;
import com.utn.socialnotifications.chat.roster.CourseRosterEntry;
import com.utn.socialnotifications.chat.roster.CourseRosterRepository;
import com.utn.socialnotifications.chat.roster.RosterPhase;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class WellbeingRosterReconciliationJobTest {

    private static final UUID STUDENT = UUID.randomUUID();
    private static final UUID COURSE = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-10-19T04:30:00Z");

    private CourseRosterRepository rosterRepository;
    private WellbeingSignalsRepository signalsRepository;
    private WellbeingRosterReconciliationJob job;

    @BeforeEach
    void setUp() {
        rosterRepository = mock(CourseRosterRepository.class);
        signalsRepository = mock(WellbeingSignalsRepository.class);
        job = new WellbeingRosterReconciliationJob(rosterRepository, signalsRepository,
                mock(WellbeingRecalculationService.class), Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void deactivatesAStudentWhenTheCourseRosterHasNoActiveRowForThem() {
        when(rosterRepository.findAll()).thenReturn(List.of(
                new CourseRosterEntry(COURSE, STUDENT, RosterPhase.ARCHIVED)));
        WellbeingSignals signals = new WellbeingSignals(STUDENT, COURSE, NOW.minusSeconds(3600));
        when(signalsRepository.findByActiveTrue()).thenReturn(List.of(signals));
        when(signalsRepository.findByStudentIdAndCourseId(STUDENT, COURSE)).thenReturn(Optional.of(signals));

        job.reconcile();

        assertFalse(signals.isActive());
        verify(signalsRepository).save(signals);
    }

    @Test
    void leavesTheRowAloneWhenTheCourseHasNoRosterYet() {
        when(rosterRepository.findAll()).thenReturn(List.of());
        WellbeingSignals signals = new WellbeingSignals(STUDENT, COURSE, NOW.minusSeconds(3600));
        when(signalsRepository.findByActiveTrue()).thenReturn(List.of(signals));

        job.reconcile();

        assertTrue(signals.isActive());
        verify(signalsRepository, never()).save(signals);
    }
}
