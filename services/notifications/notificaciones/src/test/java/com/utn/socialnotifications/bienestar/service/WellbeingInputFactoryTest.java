package com.utn.socialnotifications.bienestar.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.bienestar.engine.CalculationInput;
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
import com.utn.socialnotifications.bienestar.port.CurriculumPort;
import com.utn.socialnotifications.bienestar.port.LivesPort;
import com.utn.socialnotifications.bienestar.port.RankingPort;
import com.utn.socialnotifications.bienestar.repository.WellbeingAiScoreRepository;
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

class WellbeingInputFactoryTest {

    private static final UUID STUDENT = UUID.randomUUID();
    private static final UUID COURSE = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-10-19T10:00:00Z");
    private static final Clock FIXED = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final LocalDate CURRENT_WEEK = LocalDate.of(2026, 10, 19);

    private WellbeingAiScoreRepository aiScoreRepository;
    private WellbeingWeeklyActivityRepository weeklyActivityRepository;
    private CurriculumPort curriculumPort;
    private RankingPort rankingPort;
    private LivesPort livesPort;
    private WellbeingInputFactory factory;

    @BeforeEach
    void setUp() {
        aiScoreRepository = mock(WellbeingAiScoreRepository.class);
        weeklyActivityRepository = mock(WellbeingWeeklyActivityRepository.class);
        curriculumPort = mock(CurriculumPort.class);
        rankingPort = mock(RankingPort.class);
        livesPort = mock(LivesPort.class);
        factory = new WellbeingInputFactory(aiScoreRepository, weeklyActivityRepository, curriculumPort,
                rankingPort, livesPort, FIXED);
    }

    @Test
    void buildsTheInputFromStoredSignals() {
        WellbeingSignals signals = new WellbeingSignals(STUDENT, COURSE, NOW.minusSeconds(7200));
        signals.applyProgress(6, 10, 3, NOW.minusSeconds(7200));
        signals.applyXp(300, 50, 250, NOW.minusSeconds(7200));
        signals.applyLives(3, 3, Boolean.TRUE, NOW.minusSeconds(7200));
        WellbeingAiScore emitted = new WellbeingAiScore(STUDENT, COURSE, "attempt-1", NOW.minusSeconds(7200));
        emitted.applyScore(80, AiScoreStatus.EMITTED, NOW.minusSeconds(3600));
        when(aiScoreRepository.findByStudentIdAndCourseIdAndStatusInOrderByIssuedAtDesc(STUDENT, COURSE,
                List.of(AiScoreStatus.EMITTED, AiScoreStatus.MODIFIED))).thenReturn(List.of(emitted));
        when(weeklyActivityRepository
                .findByStudentIdAndCourseIdAndWeekStartGreaterThanEqualOrderByWeekStartDesc(STUDENT, COURSE,
                        CURRENT_WEEK.minusWeeks(5)))
                .thenReturn(List.of(
                        new WellbeingWeeklyActivity(STUDENT, COURSE, CURRENT_WEEK.minusWeeks(1), NOW),
                        new WellbeingWeeklyActivity(STUDENT, COURSE, CURRENT_WEEK.minusWeeks(3), NOW)));

        CalculationInput input = factory.build(params(), signals);

        assertEquals(6, input.mandatoryCompleted());
        assertEquals(10, input.mandatoryAvailable());
        assertEquals(300, input.xpRecent());
        assertEquals(50, input.percentile());
        assertEquals(3, input.livesCurrent());
        assertEquals(List.of(80), input.aiScores());
        assertEquals(List.of(CURRENT_WEEK.minusWeeks(1), CURRENT_WEEK.minusWeeks(3)),
                input.activeWeekStarts());
        assertEquals(CURRENT_WEEK, input.currentWeekStart());
    }

    @Test
    void consultsThePortsWhenTheSignalNeverArrived() {
        WellbeingSignals signals = new WellbeingSignals(STUDENT, COURSE, NOW.minusSeconds(7200));
        when(curriculumPort.availableFor(COURSE, STUDENT)).thenReturn(Optional.of(
                new CurriculumPort.ProgressAvailability(6, 10, 3)));
        when(rankingPort.snapshotFor(COURSE, STUDENT)).thenReturn(Optional.of(
                new RankingPort.RankingSnapshot(300, 50, 250)));
        when(livesPort.livesFor(COURSE, STUDENT)).thenReturn(Optional.of(
                new LivesPort.LivesSnapshot(3, 3, true)));
        when(aiScoreRepository.findByStudentIdAndCourseIdAndStatusInOrderByIssuedAtDesc(STUDENT, COURSE,
                List.of(AiScoreStatus.EMITTED, AiScoreStatus.MODIFIED))).thenReturn(List.of());
        when(weeklyActivityRepository
                .findByStudentIdAndCourseIdAndWeekStartGreaterThanEqualOrderByWeekStartDesc(STUDENT, COURSE,
                        CURRENT_WEEK.minusWeeks(5)))
                .thenReturn(List.of());

        CalculationInput input = factory.build(params(), signals);

        assertEquals(6, input.mandatoryCompleted());
        assertEquals(300, input.xpRecent());
        assertEquals(50, input.percentile());
        assertEquals(3, input.livesMax());
    }

    @Test
    void usesTheEarliestActivityWeekWhenTheEnrollmentIsUnknown() {
        WellbeingSignals unknownEnrollment = mock(WellbeingSignals.class);
        when(unknownEnrollment.getStudentId()).thenReturn(STUDENT);
        when(unknownEnrollment.getCourseId()).thenReturn(COURSE);
        when(aiScoreRepository.findByStudentIdAndCourseIdAndStatusInOrderByIssuedAtDesc(STUDENT, COURSE,
                List.of(AiScoreStatus.EMITTED, AiScoreStatus.MODIFIED))).thenReturn(List.of());
        when(weeklyActivityRepository
                .findByStudentIdAndCourseIdAndWeekStartGreaterThanEqualOrderByWeekStartDesc(STUDENT, COURSE,
                        CURRENT_WEEK.minusWeeks(5)))
                .thenReturn(List.of(
                        new WellbeingWeeklyActivity(STUDENT, COURSE, CURRENT_WEEK.minusWeeks(2), NOW),
                        new WellbeingWeeklyActivity(STUDENT, COURSE, CURRENT_WEEK.minusWeeks(1), NOW)));

        CalculationInput input = factory.build(params(), unknownEnrollment);

        assertEquals(CURRENT_WEEK.minusWeeks(2), input.enrolledOn());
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
