package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.entities.Alert;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertIndicator;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertStatus;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertThreshold;
import ar.edu.utn.frc.tup.p4.reporting.repositories.AlertRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Limits of the HU14 alert evaluation (14-T4): a value on a boundary is
 * acceptable and one point past it raises the alert. Values are compared as
 * BigDecimal by value, never by scale, and the smallest step the column keeps
 * (NUMERIC(10, 2), 0.01) already counts as a breach.
 */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("HU14 alert evaluation on the threshold limits (14-T4)")
class AlertEvaluationBoundaryTest {

    private static final String COURSE = "CURS-LIMIT";
    private static final BigDecimal MIN = new BigDecimal("70");
    private static final BigDecimal MAX = new BigDecimal("90");

    @Mock
    private AlertBreachTracker breachTracker;

    @Mock
    private AlertRepository alertRepository;

    private AlertEvaluationEngine engine;

    private AlertThreshold threshold;

    @BeforeEach
    void setUp() {
        engine = new AlertEvaluationEngine(alertRepository, breachTracker);
        threshold = threshold(MIN, MAX);
    }

    @ParameterizedTest(name = "value {0} is acceptable")
    @ValueSource(strings = {"70", "70.00", "90", "90.00", "80"})
    @DisplayName("A value on a boundary, or between them, raises no alert")
    void evaluate_valueOnOrInsideTheLimits_raisesNoAlert(String value) {
        // GIVEN
        givenNoActiveAlert();

        // WHEN
        Optional<Alert> result = engine.evaluate(threshold, COURSE, new BigDecimal(value));

        // THEN
        assertTrue(result.isEmpty());
        verify(alertRepository, never()).save(any(Alert.class));
    }

    @ParameterizedTest(name = "value {0} breaches the threshold")
    @ValueSource(strings = {"69", "69.99", "91", "90.01", "0"})
    @DisplayName("One point, or the smallest step, past a boundary raises an active alert")
    void evaluate_valuePastALimit_raisesActiveAlert(String value) {
        // GIVEN
        givenNoActiveAlert();
        givenSaveReturnsItsArgument();

        // WHEN
        Optional<Alert> result = engine.evaluate(threshold, COURSE, new BigDecimal(value));

        // THEN
        assertTrue(result.isPresent());
        assertEquals(AlertStatus.ACTIVE, result.get().getStatus());
        assertEquals(0, new BigDecimal(value).compareTo(result.get().getCurrentValue()));
        assertEquals(COURSE, result.get().getCourseId());
    }

    @Test
    @DisplayName("With only a minimum, a very high value raises no alert")
    void evaluate_onlyMinimumAndHighValue_raisesNoAlert() {
        // GIVEN
        AlertThreshold onlyMinimum = threshold(MIN, null);
        when(alertRepository.findByThresholdIdAndCourseIdAndStatus(onlyMinimum.getId(), COURSE, AlertStatus.ACTIVE))
                .thenReturn(Optional.empty());

        // WHEN
        Optional<Alert> result = engine.evaluate(onlyMinimum, COURSE, new BigDecimal("99999999.99"));

        // THEN
        assertTrue(result.isEmpty());
        verify(alertRepository, never()).save(any(Alert.class));
    }

    @Test
    @DisplayName("With only a maximum, zero raises no alert")
    void evaluate_onlyMaximumAndZero_raisesNoAlert() {
        // GIVEN
        AlertThreshold onlyMaximum = threshold(null, MAX);
        when(alertRepository.findByThresholdIdAndCourseIdAndStatus(onlyMaximum.getId(), COURSE, AlertStatus.ACTIVE))
                .thenReturn(Optional.empty());

        // WHEN
        Optional<Alert> result = engine.evaluate(onlyMaximum, COURSE, BigDecimal.ZERO);

        // THEN
        assertTrue(result.isEmpty());
        verify(alertRepository, never()).save(any(Alert.class));
    }

    @Test
    @DisplayName("BDD scenario 2: the indicator drops one point below the minimum and the alert opens")
    void evaluate_indicatorDropsBelowTheMinimum_opensAnAlert() {
        // GIVEN: no active alert yet, as after an evaluation on the limit
        givenNoActiveAlert();
        givenSaveReturnsItsArgument();

        // WHEN
        Optional<Alert> result = engine.evaluate(threshold, COURSE, MIN.subtract(BigDecimal.ONE));

        // THEN
        assertTrue(result.isPresent());
        assertEquals(AlertStatus.ACTIVE, result.get().getStatus());
        assertEquals(AlertIndicator.FAILURE_RATE, result.get().getIndicator());
        assertEquals(threshold, result.get().getThreshold());
    }

    @Test
    @DisplayName("An active alert closes when the indicator comes back exactly to the limit")
    void evaluate_activeAlertAndValueBackOnTheLimit_resolvesIt() {
        // GIVEN
        Alert active = new Alert();
        active.setThreshold(threshold);
        active.setCourseId(COURSE);
        active.setStatus(AlertStatus.ACTIVE);
        active.setCurrentValue(MIN.subtract(BigDecimal.ONE));
        when(alertRepository.findByThresholdIdAndCourseIdAndStatus(threshold.getId(), COURSE, AlertStatus.ACTIVE))
                .thenReturn(Optional.of(active));
        givenSaveReturnsItsArgument();

        // WHEN
        Optional<Alert> result = engine.evaluate(threshold, COURSE, MIN);

        // THEN
        assertTrue(result.isPresent());
        assertEquals(AlertStatus.RESOLVED, result.get().getStatus());
        assertEquals(0, MIN.compareTo(result.get().getCurrentValue()));
    }

    private void givenNoActiveAlert() {
        when(alertRepository.findByThresholdIdAndCourseIdAndStatus(threshold.getId(), COURSE, AlertStatus.ACTIVE))
                .thenReturn(Optional.empty());
    }

    private void givenSaveReturnsItsArgument() {
        when(alertRepository.save(any(Alert.class))).thenAnswer(invocation -> invocation.getArgument(0));
    }

    private static AlertThreshold threshold(BigDecimal min, BigDecimal max) {
        AlertThreshold limits = new AlertThreshold();
        limits.setId(UUID.randomUUID());
        limits.setIndicator(AlertIndicator.FAILURE_RATE);
        limits.setCourseId(COURSE);
        limits.setMinValue(min);
        limits.setMaxValue(max);
        limits.setEnabled(true);
        return limits;
    }
}
