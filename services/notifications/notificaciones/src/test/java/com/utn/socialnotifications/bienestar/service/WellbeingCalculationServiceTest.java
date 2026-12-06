package com.utn.socialnotifications.bienestar.service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.support.Organizations;
import com.utn.socialnotifications.bienestar.engine.CalculationInput;
import com.utn.socialnotifications.bienestar.engine.CalculationResult;
import com.utn.socialnotifications.bienestar.engine.WellbeingCalculator;
import com.utn.socialnotifications.bienestar.model.WellbeingParams;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.BaseThresholds;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.Hysteresis;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.MessageRules;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.Weights;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.Windows;
import com.utn.socialnotifications.bienestar.model.WellbeingSignals;
import com.utn.socialnotifications.bienestar.model.WellbeingState;
import com.utn.socialnotifications.bienestar.repository.WellbeingSignalsRepository;
import com.utn.socialnotifications.chat.course.model.CourseProjection;
import com.utn.socialnotifications.chat.course.model.CourseStatus;
import com.utn.socialnotifications.chat.course.repository.CourseProjectionRepository;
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

class WellbeingCalculationServiceTest {

    private static final UUID STUDENT = UUID.randomUUID();
    private static final UUID COURSE = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-10-17T10:00:00Z");
    private static final Clock FIXED = Clock.fixed(NOW, ZoneOffset.UTC);

    private WellbeingSignalsRepository signalsRepository;
    private WellbeingCalculator calculator;
    private WellbeingInputFactory inputFactory;
    private WellbeingOutcomeService outcomeService;
    private CourseProjectionRepository courseProjections;
    private WellbeingCalculationService service;

    @BeforeEach
    void setUp() {
        WellbeingConfigService configService = mock(WellbeingConfigService.class);
        when(configService.currentParams()).thenReturn(params());
        signalsRepository = mock(WellbeingSignalsRepository.class);
        calculator = mock(WellbeingCalculator.class);
        inputFactory = mock(WellbeingInputFactory.class);
        outcomeService = mock(WellbeingOutcomeService.class);
        courseProjections = mock(CourseProjectionRepository.class);
        when(inputFactory.build(any(WellbeingParams.class), any(WellbeingSignals.class)))
                .thenReturn(input());
        service = new WellbeingCalculationService(configService, signalsRepository, calculator,
                inputFactory, outcomeService, courseProjections, FIXED);
    }

    @Test
    void skipsPairsWithoutAnActiveSignalRow() {
        when(signalsRepository.findByStudentIdAndCourseId(STUDENT, COURSE)).thenReturn(Optional.empty());

        assertFalse(service.recalculate(STUDENT, COURSE));
        verifyNoInteractions(calculator);
    }

    @Test
    void skipsStudentsWhoLeft() {
        WellbeingSignals signals = new WellbeingSignals(STUDENT, COURSE, NOW.minusSeconds(60));
        signals.deactivate(NOW.minusSeconds(30));
        when(signalsRepository.findByStudentIdAndCourseId(STUDENT, COURSE)).thenReturn(Optional.of(signals));

        assertFalse(service.recalculate(STUDENT, COURSE));
        verifyNoInteractions(calculator);
    }

    @Test
    void skipsCoursesThatAreNotRunning() {
        when(signalsRepository.findByStudentIdAndCourseId(STUDENT, COURSE))
                .thenReturn(Optional.of(new WellbeingSignals(STUDENT, COURSE, NOW.minusSeconds(60))));
        when(courseProjections.findById(COURSE)).thenReturn(Optional.of(
                new CourseProjection(COURSE, Organizations.ORG_A, CourseStatus.ARCHIVED, NOW)));

        assertFalse(service.recalculate(STUDENT, COURSE));
        verifyNoInteractions(calculator);
    }

    @Test
    void appliesTheOutcomeWhenTheEngineHasData() {
        when(signalsRepository.findByStudentIdAndCourseId(STUDENT, COURSE))
                .thenReturn(Optional.of(new WellbeingSignals(STUDENT, COURSE, NOW.minusSeconds(60))));
        when(courseProjections.findById(COURSE)).thenReturn(Optional.of(
                new CourseProjection(COURSE, Organizations.ORG_A, CourseStatus.ACTIVE, NOW)));
        when(outcomeService.currentState(STUDENT, COURSE)).thenReturn(WellbeingState.TRISTE);
        when(calculator.calculate(any(WellbeingParams.class), any(CalculationInput.class),
                any(WellbeingState.class)))
                .thenReturn(new CalculationResult(true, 64, WellbeingState.NEUTRO, List.of(),
                        null));

        assertTrue(service.recalculate(STUDENT, COURSE));

        verify(outcomeService).applyOutcome(any(), any(), any(CalculationResult.class),
                any(WellbeingSignals.class), any(WellbeingParams.class), any(WellbeingState.class),
                any(Instant.class));
    }

    @Test
    void skipsPersistenceWhenNoComponentIsAvailable() {
        when(signalsRepository.findByStudentIdAndCourseId(STUDENT, COURSE))
                .thenReturn(Optional.of(new WellbeingSignals(STUDENT, COURSE, NOW.minusSeconds(60))));
        when(courseProjections.findById(COURSE)).thenReturn(Optional.of(
                new CourseProjection(COURSE, Organizations.ORG_A, CourseStatus.ACTIVE, NOW)));
        when(calculator.calculate(any(WellbeingParams.class), any(CalculationInput.class), any()))
                .thenReturn(CalculationResult.empty(List.of()));

        assertFalse(service.recalculate(STUDENT, COURSE));
        verify(outcomeService, never()).applyOutcome(any(), any(), any(), any(), any(), any(), any());
    }

    private static CalculationInput input() {
        return new CalculationInput(null, null, null, null, null, null, null, List.of(), List.of(),
                null, LocalDate.of(2026, 10, 19));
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
