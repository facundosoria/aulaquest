package com.utn.socialnotifications.bienestar.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.bienestar.exception.UnresolvedCurriculumException;
import com.utn.socialnotifications.bienestar.model.AiScoreStatus;
import com.utn.socialnotifications.bienestar.model.WellbeingAiScore;
import com.utn.socialnotifications.bienestar.model.WellbeingParams;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.BaseThresholds;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.Hysteresis;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.MessageRules;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.Weights;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.Windows;
import com.utn.socialnotifications.bienestar.model.WellbeingSignals;
import com.utn.socialnotifications.bienestar.model.WellbeingWeeklyActivity;
import com.utn.socialnotifications.bienestar.repository.WellbeingAiScoreRepository;
import com.utn.socialnotifications.bienestar.repository.WellbeingSignalsRepository;
import com.utn.socialnotifications.bienestar.repository.WellbeingWeeklyActivityRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class WellbeingSignalServiceTest {

    private static final UUID STUDENT = UUID.randomUUID();
    private static final UUID COURSE = UUID.randomUUID();
    private static final String CHALLENGE = "ch-1";
    private static final String ATTEMPT = "attempt-1";
    private static final Instant OCCURRED = Instant.parse("2026-10-14T10:00:00Z");
    private static final Clock FIXED = Clock.fixed(OCCURRED, ZoneOffset.UTC);

    private WellbeingSignalsRepository signalsRepository;
    private WellbeingAiScoreRepository aiScoreRepository;
    private WellbeingWeeklyActivityRepository weeklyActivityRepository;
    private WellbeingCourseResolver courseResolver;
    private WellbeingConfigService configService;
    private WellbeingRecalculationService recalculationService;
    private WellbeingSignalService service;

    @BeforeEach
    void setUp() {
        signalsRepository = mock(WellbeingSignalsRepository.class);
        aiScoreRepository = mock(WellbeingAiScoreRepository.class);
        weeklyActivityRepository = mock(WellbeingWeeklyActivityRepository.class);
        courseResolver = mock(WellbeingCourseResolver.class);
        configService = mock(WellbeingConfigService.class);
        recalculationService = mock(WellbeingRecalculationService.class);
        when(configService.currentParams()).thenReturn(params());
        when(courseResolver.resolve(STUDENT, CHALLENGE, null)).thenReturn(COURSE);
        when(signalsRepository.save(any(WellbeingSignals.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        service = new WellbeingSignalService(signalsRepository, aiScoreRepository,
                weeklyActivityRepository, courseResolver, configService, recalculationService, FIXED);
    }

    @Test
    void challengeActivityCreatesTheRowMarksTheWeekAndEnqueues() {
        when(signalsRepository.findByStudentIdAndCourseId(STUDENT, COURSE)).thenReturn(Optional.empty());
        when(weeklyActivityRepository.findByStudentIdAndCourseIdAndWeekStart(STUDENT, COURSE,
                LocalDate.of(2026, 10, 12))).thenReturn(Optional.empty());

        UUID courseId = service.recordChallengeActivity(STUDENT, CHALLENGE, OCCURRED);

        assertEquals(COURSE, courseId);
        verify(signalsRepository).save(any(WellbeingSignals.class));
        verify(weeklyActivityRepository).save(any(WellbeingWeeklyActivity.class));
        verify(recalculationService).enqueue(STUDENT, COURSE);
    }

    @Test
    void aSecondChallengeInTheSameWeekIncrementsTheActivityCount() {
        WellbeingSignals signals = new WellbeingSignals(STUDENT, COURSE, OCCURRED.minusSeconds(60));
        when(signalsRepository.findByStudentIdAndCourseId(STUDENT, COURSE)).thenReturn(Optional.of(signals));
        WellbeingWeeklyActivity week = new WellbeingWeeklyActivity(STUDENT, COURSE,
                LocalDate.of(2026, 10, 12), OCCURRED.minusSeconds(60));
        when(weeklyActivityRepository.findByStudentIdAndCourseIdAndWeekStart(STUDENT, COURSE,
                LocalDate.of(2026, 10, 12))).thenReturn(Optional.of(week));

        service.recordChallengeActivity(STUDENT, CHALLENGE, OCCURRED);

        assertEquals(2, week.getActivityCount());
        verify(weeklyActivityRepository).save(week);
    }

    @Test
    void anUnplacedChallengeIsAnIngestionError() {
        when(courseResolver.resolve(STUDENT, "desconocido", null))
                .thenThrow(new UnresolvedCurriculumException("desconocido"));

        assertThrows(UnresolvedCurriculumException.class,
                () -> service.recordChallengeActivity(STUDENT, "desconocido", OCCURRED));
        verify(signalsRepository, never()).save(any(WellbeingSignals.class));
    }

    @Test
    void issuedScoresCreateTheRowAndAreStored() {
        when(signalsRepository.findByStudentIdAndCourseId(STUDENT, COURSE)).thenReturn(Optional.empty());
        when(aiScoreRepository.findByStudentIdAndCourseIdAndAttemptId(STUDENT, COURSE, ATTEMPT))
                .thenReturn(Optional.empty());

        service.recordAiScore(STUDENT, COURSE, ATTEMPT, 80, AiScoreStatus.EMITTED, OCCURRED);

        verify(aiScoreRepository).save(any(WellbeingAiScore.class));
        verify(recalculationService).enqueue(STUDENT, COURSE);
    }

    @Test
    void deferredScoresAreStoredAsPending() {
        WellbeingAiScore existing = new WellbeingAiScore(STUDENT, COURSE, ATTEMPT,
                OCCURRED.minusSeconds(60));
        when(signalsRepository.findByStudentIdAndCourseId(STUDENT, COURSE))
                .thenReturn(Optional.of(new WellbeingSignals(STUDENT, COURSE, OCCURRED.minusSeconds(120))));
        when(aiScoreRepository.findByStudentIdAndCourseIdAndAttemptId(STUDENT, COURSE, ATTEMPT))
                .thenReturn(Optional.of(existing));

        service.recordAiScore(STUDENT, COURSE, ATTEMPT, null, AiScoreStatus.PENDING, OCCURRED);

        assertEquals(AiScoreStatus.PENDING, existing.getStatus());
        verify(aiScoreRepository).save(existing);
    }

    @Test
    void notEvaluatedScoresAreStoredAndExcluded() {
        WellbeingAiScore existing = new WellbeingAiScore(STUDENT, COURSE, ATTEMPT,
                OCCURRED.minusSeconds(60));
        when(signalsRepository.findByStudentIdAndCourseId(STUDENT, COURSE))
                .thenReturn(Optional.of(new WellbeingSignals(STUDENT, COURSE, OCCURRED.minusSeconds(120))));
        when(aiScoreRepository.findByStudentIdAndCourseIdAndAttemptId(STUDENT, COURSE, ATTEMPT))
                .thenReturn(Optional.of(existing));

        service.recordAiScore(STUDENT, COURSE, ATTEMPT, null, AiScoreStatus.NOT_EVALUATED, OCCURRED);

        assertEquals(AiScoreStatus.NOT_EVALUATED, existing.getStatus());
        verify(aiScoreRepository).save(existing);
    }

    @Test
    void lateSignalsAreIgnoredButStillEnqueueTheRecalculation() {
        WellbeingSignals signals = new WellbeingSignals(STUDENT, COURSE, OCCURRED);
        signals.applyProgress(6, 10, 3, OCCURRED);
        when(signalsRepository.findByStudentIdAndCourseId(STUDENT, COURSE)).thenReturn(Optional.of(signals));

        service.recordProgress(STUDENT, COURSE, 1, 2, 0, OCCURRED.minusSeconds(60));

        assertEquals(6, signals.getMandatoryCompleted());
        verify(signalsRepository, never()).save(signals);
        verify(recalculationService).enqueue(STUDENT, COURSE);
    }

    @Test
    void archivingACourseDeactivatesItsActiveRows() {
        WellbeingSignals signals = new WellbeingSignals(STUDENT, COURSE, OCCURRED.minusSeconds(60));
        when(signalsRepository.findByCourseIdAndActiveTrue(COURSE)).thenReturn(List.of(signals));

        service.deactivateCourse(COURSE, OCCURRED);

        assertTrue(!signals.isActive());
        verify(signalsRepository).save(signals);
    }

    @Test
    void bajaDeactivatesTheStoredRow() {
        WellbeingSignals signals = new WellbeingSignals(STUDENT, COURSE, OCCURRED.minusSeconds(60));
        when(signalsRepository.findByStudentIdAndCourseId(STUDENT, COURSE)).thenReturn(Optional.of(signals));

        service.deactivate(STUDENT, COURSE, OCCURRED);

        assertTrue(!signals.isActive());
        verify(signalsRepository).save(signals);
    }

    @Test
    void refreshingTheCeilingUpdatesEachActiveRowAndEnqueuesIt() {
        WellbeingSignals signals = new WellbeingSignals(STUDENT, COURSE, OCCURRED.minusSeconds(60));
        when(signalsRepository.findByCourseIdAndActiveTrue(COURSE)).thenReturn(List.of(signals));

        int updated = service.refreshLivesMaxForCourse(COURSE, 5, OCCURRED);

        assertEquals(1, updated);
        assertEquals(5, signals.getLivesMax());
        verify(signalsRepository).save(signals);
        verify(recalculationService).enqueue(STUDENT, COURSE);
    }

    private static WellbeingParams params() {
        return new WellbeingParams(
                new Weights(new BigDecimal("0.300"), new BigDecimal("0.300"),
                        new BigDecimal("0.200"), new BigDecimal("0.200")),
                new BaseThresholds(39, 70),
                new Hysteresis(42, 37, 72, 65),
                new Windows(4, 5),
                new MessageRules(10, 2, 1, 5, null),
                "America/Argentina/Buenos_Aires", 0L);
    }
}
