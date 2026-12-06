package com.utn.socialnotifications.bienestar.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.bienestar.model.AiScoreStatus;
import com.utn.socialnotifications.bienestar.model.WellbeingSignals;
import com.utn.socialnotifications.bienestar.repository.WellbeingAiScoreRepository;
import com.utn.socialnotifications.bienestar.repository.WellbeingSignalsRepository;
import com.utn.socialnotifications.bienestar.repository.WellbeingWeeklyActivityRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Ranking, lives and enrolment signals update the student's row and queue a recalculation. */
class WellbeingSignalRecordingTest {

    private static final Instant AT = Instant.parse("2026-10-30T12:00:00Z");

    private final WellbeingSignalsRepository signals = mock(WellbeingSignalsRepository.class);
    private final WellbeingAiScoreRepository aiScores = mock(WellbeingAiScoreRepository.class);
    private final WellbeingRecalculationService recalculations = mock(WellbeingRecalculationService.class);
    private final WellbeingSignalService service = new WellbeingSignalService(signals, aiScores,
            mock(WellbeingWeeklyActivityRepository.class), mock(WellbeingCourseResolver.class),
            mock(WellbeingConfigService.class), recalculations, Clock.fixed(AT, ZoneOffset.UTC));

    private final UUID student = UUID.randomUUID();
    private final UUID course = UUID.randomUUID();
    private WellbeingSignals row;

    @BeforeEach
    void setUp() {
        row = new WellbeingSignals(student, course, AT.minusSeconds(3600));
        when(signals.findByStudentIdAndCourseId(student, course)).thenReturn(Optional.of(row));
    }

    @Test
    void aRankingSignalIsStoredAndRecalculated() {
        service.recordRankingSignal(student, course, 300, 40, 250, AT);

        assertThat(row.getXpRecent()).isEqualTo(300);
        verify(signals).save(row);
        verify(recalculations).enqueue(student, course);
    }

    @Test
    void aLivesSignalIsStoredAndRecalculated() {
        service.recordLivesSignal(student, course, 2, 3, false, AT);

        assertThat(row.getLivesCurrent()).isEqualTo(2);
        verify(signals).save(row);
        verify(recalculations).enqueue(student, course);
    }

    @Test
    void enrollingRecalculatesTheStudent() {
        service.enroll(student, course, AT);

        assertThat(row.isActive()).isTrue();
        verify(recalculations).enqueue(student, course);
    }

    @Test
    void anUnknownCeilingChangesNothing() {
        assertThat(service.refreshLivesMaxForCourse(course, null, AT)).isZero();
        verify(signals, never()).findByCourseIdAndActiveTrue(any());
    }

    @Test
    void anEmittedScoreWithoutAValueIsRejected() {
        when(aiScores.findByStudentIdAndCourseIdAndAttemptId(student, course, "a-1")).thenReturn(Optional.empty());

        assertThrows(IllegalArgumentException.class,
                () -> service.recordAiScore(student, course, "a-1", null, AiScoreStatus.EMITTED, AT));
    }

    @Test
    void aNewStudentGetsARowTheFirstTimeASignalArrives() {
        final UUID newcomer = UUID.randomUUID();
        when(signals.findByStudentIdAndCourseId(newcomer, course)).thenReturn(Optional.empty());
        when(signals.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        service.recordRankingSignal(newcomer, course, 10, null, 20, AT);

        verify(recalculations).enqueue(newcomer, course);
    }
}
