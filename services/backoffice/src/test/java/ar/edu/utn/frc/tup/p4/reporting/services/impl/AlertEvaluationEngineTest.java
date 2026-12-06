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
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link AlertEvaluationEngine}.
 */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("Unit tests for AlertEvaluationEngine")
class AlertEvaluationEngineTest {

    @Mock
    private AlertBreachTracker breachTracker;

    @Mock
    private AlertRepository alertRepository;

    private AlertEvaluationEngine engine;

    @BeforeEach
    void setUp() {
        engine = new AlertEvaluationEngine(alertRepository, breachTracker);
    }

    @Test
    @DisplayName("evaluate: a breach before the duration elapses creates no alert")
    void evaluate_durationNotElapsed_createsNoAlert() {
        // GIVEN
        final AlertThreshold threshold = new AlertThreshold();
        threshold.setId(UUID.randomUUID());
        threshold.setMinValue(BigDecimal.TEN);
        threshold.setDurationMinutes(15);
        when(breachTracker.ready(threshold, "C-1")).thenReturn(false);
        // WHEN
        final Optional<Alert> result = engine.evaluate(threshold, "C-1", BigDecimal.ONE);
        // THEN
        assertTrue(result.isEmpty());
        verify(alertRepository, never()).save(any(Alert.class));
    }

    @Test
    @DisplayName("evaluate: a breach after the duration elapses creates the alert")
    void evaluate_durationElapsed_createsAlert() {
        // GIVEN
        final AlertThreshold threshold = new AlertThreshold();
        threshold.setId(UUID.randomUUID());
        threshold.setIndicator(AlertIndicator.FAILURE_RATE);
        threshold.setMinValue(BigDecimal.TEN);
        threshold.setDurationMinutes(15);
        when(breachTracker.ready(threshold, "C-1")).thenReturn(true);
        when(alertRepository.findByThresholdIdAndCourseIdAndStatus(
                threshold.getId(), "C-1", AlertStatus.ACTIVE)).thenReturn(Optional.empty());
        when(alertRepository.save(any(Alert.class))).thenAnswer(inv -> inv.getArgument(0));
        // WHEN
        final Optional<Alert> result = engine.evaluate(threshold, "C-1", BigDecimal.ONE);
        // THEN
        assertTrue(result.isPresent());
        assertEquals(15, result.orElseThrow().getDurationMinutes());
    }

    @Test
    @DisplayName("evaluate: a value back in range clears the sustained window")
    void evaluate_recoveredDuringWindow_clearsTimer() {
        // GIVEN
        final AlertThreshold threshold = new AlertThreshold();
        threshold.setId(UUID.randomUUID());
        threshold.setMinValue(BigDecimal.TEN);
        threshold.setDurationMinutes(15);
        when(alertRepository.findByThresholdIdAndCourseIdAndStatus(
                threshold.getId(), "C-1", AlertStatus.ACTIVE)).thenReturn(Optional.empty());
        // WHEN
        final Optional<Alert> result = engine.evaluate(threshold, "C-1", BigDecimal.TEN);
        // THEN
        assertTrue(result.isEmpty());
        verify(breachTracker).clear(threshold.getId(), "C-1");
    }

    @Test
    @DisplayName("evaluate: value below minimum creates new active alert")
    void evaluate_belowMin_createsActiveAlert() {
        // GIVEN
        final AlertThreshold threshold = new AlertThreshold();
        threshold.setId(UUID.randomUUID());
        threshold.setIndicator(AlertIndicator.CSAT_SATISFACTION);
        threshold.setMinValue(BigDecimal.valueOf(70));
        threshold.setMaxValue(BigDecimal.valueOf(100));

        when(alertRepository.findByThresholdIdAndCourseIdAndStatus(
                threshold.getId(), "C-1", AlertStatus.ACTIVE))
                .thenReturn(Optional.empty());
        when(alertRepository.save(any(Alert.class))).thenAnswer(inv -> inv.getArgument(0));

        // WHEN
        final Optional<Alert> result = engine.evaluate(threshold, "C-1", BigDecimal.valueOf(65));

        // THEN
        assertTrue(result.isPresent());
        assertEquals(AlertStatus.ACTIVE, result.get().getStatus());
        assertEquals(BigDecimal.valueOf(65), result.get().getCurrentValue());
        verify(alertRepository).save(any(Alert.class));
        // Without a duration the first breach alerts and no window is kept.
        verifyNoInteractions(breachTracker);
    }

    @Test
    @DisplayName("evaluate: value above maximum updates existing active alert")
    void evaluate_aboveMaxExistingActive_updatesAlert() {
        // GIVEN
        final AlertThreshold threshold = new AlertThreshold();
        threshold.setId(UUID.randomUUID());
        threshold.setIndicator(AlertIndicator.DROPOUT_RATE);
        threshold.setDurationMinutes(15);
        threshold.setMinValue(BigDecimal.ZERO);
        threshold.setMaxValue(BigDecimal.valueOf(15));

        final Alert existing = new Alert();
        existing.setId(UUID.randomUUID());
        existing.setStatus(AlertStatus.ACTIVE);
        existing.setCurrentValue(BigDecimal.valueOf(16));

        when(alertRepository.findByThresholdIdAndCourseIdAndStatus(
                threshold.getId(), "C-1", AlertStatus.ACTIVE))
                .thenReturn(Optional.of(existing));
        when(alertRepository.save(any(Alert.class))).thenAnswer(inv -> inv.getArgument(0));

        // WHEN
        final Optional<Alert> result = engine.evaluate(threshold, "C-1", BigDecimal.valueOf(20));

        // THEN
        assertTrue(result.isPresent());
        assertEquals(BigDecimal.valueOf(20), result.get().getCurrentValue());
        verify(alertRepository).save(existing);
    }

    @Test
    @DisplayName("evaluate: value within boundaries resolves existing active alert")
    void evaluate_acceptableValue_resolvesExistingAlert() {
        // GIVEN
        final AlertThreshold threshold = new AlertThreshold();
        threshold.setId(UUID.randomUUID());
        threshold.setIndicator(AlertIndicator.CSAT_SATISFACTION);
        threshold.setMinValue(BigDecimal.valueOf(70));

        final Alert existing = new Alert();
        existing.setStatus(AlertStatus.ACTIVE);

        when(alertRepository.findByThresholdIdAndCourseIdAndStatus(
                threshold.getId(), "C-1", AlertStatus.ACTIVE))
                .thenReturn(Optional.of(existing));
        when(alertRepository.save(any(Alert.class))).thenAnswer(inv -> inv.getArgument(0));

        // WHEN
        final Optional<Alert> result = engine.evaluate(threshold, "C-1", BigDecimal.valueOf(85));

        // THEN
        assertTrue(result.isPresent());
        assertEquals(AlertStatus.RESOLVED, result.get().getStatus());
        assertNotNull(result.get().getResolvedAt());
        verify(alertRepository).save(existing);
    }

    @Test
    @DisplayName("evaluate: value within boundaries with no active alert returns empty")
    void evaluate_acceptableValueNoActive_returnsEmpty() {
        // GIVEN
        final AlertThreshold threshold = new AlertThreshold();
        threshold.setId(UUID.randomUUID());
        threshold.setIndicator(AlertIndicator.CSAT_SATISFACTION);
        threshold.setMinValue(BigDecimal.valueOf(70));

        when(alertRepository.findByThresholdIdAndCourseIdAndStatus(
                threshold.getId(), "C-1", AlertStatus.ACTIVE))
                .thenReturn(Optional.empty());

        // WHEN
        final Optional<Alert> result = engine.evaluate(threshold, "C-1", BigDecimal.valueOf(85));

        // THEN
        assertFalse(result.isPresent());
        verify(alertRepository, never()).save(any(Alert.class));
    }

    @Test
    @DisplayName("findAlerts: filters by status and course when both provided")
    void findAlerts_statusAndCourse_returnsFiltered() {
        // GIVEN
        when(alertRepository.findByStatusAndCourseIdOrderByTriggeredAtDesc(
                AlertStatus.ACTIVE, "C-1"))
                .thenReturn(List.of(new Alert()));

        // WHEN
        final List<Alert> results = engine.findAlerts(AlertStatus.ACTIVE, " C-1 ");

        // THEN
        assertEquals(1, results.size());
        verify(alertRepository).findByStatusAndCourseIdOrderByTriggeredAtDesc(
                AlertStatus.ACTIVE, "C-1");
    }

    @Test
    @DisplayName("findAlerts: filters by status only when course is null")
    void findAlerts_statusOnly_returnsFiltered() {
        // GIVEN
        when(alertRepository.findByStatusOrderByTriggeredAtDesc(AlertStatus.ACTIVE))
                .thenReturn(List.of(new Alert()));

        // WHEN
        final List<Alert> results = engine.findAlerts(AlertStatus.ACTIVE, null);

        // THEN
        assertEquals(1, results.size());
        verify(alertRepository).findByStatusOrderByTriggeredAtDesc(AlertStatus.ACTIVE);
    }

    @Test
    @DisplayName("findAlerts: filters by course only when status is null")
    void findAlerts_courseOnly_returnsFiltered() {
        // GIVEN
        when(alertRepository.findByCourseIdOrderByTriggeredAtDesc("C-1"))
                .thenReturn(List.of(new Alert()));

        // WHEN
        final List<Alert> results = engine.findAlerts(null, "C-1");

        // THEN
        assertEquals(1, results.size());
        verify(alertRepository).findByCourseIdOrderByTriggeredAtDesc("C-1");
    }

    @Test
    @DisplayName("findAlerts: returns all when status and course are null")
    void findAlerts_neitherFilter_returnsAll() {
        // GIVEN
        when(alertRepository.findAllByOrderByTriggeredAtDesc())
                .thenReturn(List.of(new Alert()));

        // WHEN
        final List<Alert> results = engine.findAlerts(null, null);

        // THEN
        assertEquals(1, results.size());
        verify(alertRepository).findAllByOrderByTriggeredAtDesc();
    }

    @Test
    @DisplayName("resolveManually: returns already resolved alert without re-saving")
    void resolveManually_alreadyResolved_returnsSame() {
        // GIVEN
        final Alert alert = new Alert();
        alert.setStatus(AlertStatus.RESOLVED);

        // WHEN
        final Alert result = engine.resolveManually(alert);

        // THEN
        assertEquals(AlertStatus.RESOLVED, result.getStatus());
        verify(alertRepository, never()).save(any(Alert.class));
    }

    @Test
    @DisplayName("resolveManually: transitions active alert to resolved and saves")
    void resolveManually_activeAlert_transitionsAndSaves() {
        // GIVEN
        final Alert alert = new Alert();
        alert.setStatus(AlertStatus.ACTIVE);
        alert.setDetails("Prior note");

        when(alertRepository.save(any(Alert.class))).thenAnswer(inv -> inv.getArgument(0));

        // WHEN
        final Alert result = engine.resolveManually(alert);

        // THEN
        assertEquals(AlertStatus.RESOLVED, result.getStatus());
        assertNotNull(result.getResolvedAt());
        assertTrue(result.getDetails().contains("Alert resolved manually by administrator"));
        verify(alertRepository).save(alert);
    }

    @Test
    @DisplayName("resolveManually: active alert with null details uses the default resolution message")
    void resolveManually_activeAlertWithNullDetails_setsDefaultMessage() {
        // GIVEN
        final Alert alert = new Alert();
        alert.setStatus(AlertStatus.ACTIVE);
        alert.setDetails(null);

        when(alertRepository.save(any(Alert.class))).thenAnswer(inv -> inv.getArgument(0));

        // WHEN
        final Alert result = engine.resolveManually(alert);

        // THEN
        assertEquals(AlertStatus.RESOLVED, result.getStatus());
        assertEquals("Alert resolved manually by administrator", result.getDetails());
        verify(alertRepository).save(alert);
    }

    @Test
    @DisplayName("findAlerts: blank course is ignored and filters by status only")
    void findAlerts_blankCourse_filtersByStatusOnly() {
        // GIVEN
        when(alertRepository.findByStatusOrderByTriggeredAtDesc(AlertStatus.ACTIVE))
                .thenReturn(List.of(new Alert()));

        // WHEN
        final List<Alert> results = engine.findAlerts(AlertStatus.ACTIVE, "   ");

        // THEN
        assertEquals(1, results.size());
        verify(alertRepository).findByStatusOrderByTriggeredAtDesc(AlertStatus.ACTIVE);
    }

    @Test
    @DisplayName("evaluate: threshold without boundaries is never breached and returns empty")
    void evaluate_noBoundaries_returnsEmpty() {
        // GIVEN
        final AlertThreshold threshold = new AlertThreshold();
        threshold.setId(UUID.randomUUID());
        threshold.setIndicator(AlertIndicator.CSAT_SATISFACTION);
        threshold.setMinValue(null);
        threshold.setMaxValue(null);

        when(alertRepository.findByThresholdIdAndCourseIdAndStatus(
                threshold.getId(), "C-1", AlertStatus.ACTIVE))
                .thenReturn(Optional.empty());

        // WHEN
        final Optional<Alert> result = engine.evaluate(threshold, "C-1", BigDecimal.valueOf(50));

        // THEN
        assertFalse(result.isPresent());
        verify(alertRepository, never()).save(any(Alert.class));
    }

    @Test
    @DisplayName("evaluate: value above maximum with no active alert creates a new active alert")
    void evaluate_aboveMaxNoActive_createsActiveAlert() {
        // GIVEN
        final AlertThreshold threshold = new AlertThreshold();
        threshold.setId(UUID.randomUUID());
        threshold.setIndicator(AlertIndicator.DROPOUT_RATE);
        threshold.setMaxValue(BigDecimal.valueOf(15));

        when(alertRepository.findByThresholdIdAndCourseIdAndStatus(
                threshold.getId(), "C-1", AlertStatus.ACTIVE))
                .thenReturn(Optional.empty());
        when(alertRepository.save(any(Alert.class))).thenAnswer(inv -> inv.getArgument(0));

        // WHEN
        final Optional<Alert> result = engine.evaluate(threshold, "C-1", BigDecimal.valueOf(16));

        // THEN
        assertTrue(result.isPresent());
        assertEquals(AlertStatus.ACTIVE, result.get().getStatus());
        assertEquals("C-1", result.get().getCourseId());
        verify(alertRepository).save(any(Alert.class));
    }

    @Test
    @DisplayName("evaluate: min-only threshold below minimum with no active alert creates a new alert")
    void evaluate_minOnlyBelowMinNoActive_createsActiveAlert() {
        // GIVEN
        final AlertThreshold threshold = new AlertThreshold();
        threshold.setId(UUID.randomUUID());
        threshold.setIndicator(AlertIndicator.CSAT_SATISFACTION);
        threshold.setMinValue(BigDecimal.valueOf(70));

        when(alertRepository.findByThresholdIdAndCourseIdAndStatus(
                threshold.getId(), "C-1", AlertStatus.ACTIVE))
                .thenReturn(Optional.empty());
        when(alertRepository.save(any(Alert.class))).thenAnswer(inv -> inv.getArgument(0));

        // WHEN
        final Optional<Alert> result = engine.evaluate(threshold, "C-1", BigDecimal.ZERO);

        // THEN
        assertTrue(result.isPresent());
        assertEquals(AlertStatus.ACTIVE, result.get().getStatus());
        assertEquals(BigDecimal.ZERO, result.get().getCurrentValue());
    }

    @Test
    @DisplayName("resolveManually: active alert with empty details uses the default resolution message")
    void resolveManually_activeAlertWithEmptyDetails_setsDefaultMessage() {
        // GIVEN
        final Alert alert = new Alert();
        alert.setStatus(AlertStatus.ACTIVE);
        alert.setDetails("");

        when(alertRepository.save(any(Alert.class))).thenAnswer(inv -> inv.getArgument(0));

        // WHEN
        final Alert result = engine.resolveManually(alert);

        // THEN
        assertEquals(AlertStatus.RESOLVED, result.getStatus());
        assertEquals("Alert resolved manually by administrator", result.getDetails());
        verify(alertRepository).save(alert);
    }

    @Test
    @DisplayName("resolveManually: whitespace-only details are kept and the reason is appended "
            + "(blank is not treated as empty)")
    void resolveManually_whitespaceDetails_keepsTheBlanksAsIs() {
        // GIVEN
        // Caveat: only "" and null are treated as empty; a whitespace-only "   "
        // takes the non-empty branch, so the reason is appended to the blanks.
        final Alert alert = new Alert();
        alert.setStatus(AlertStatus.ACTIVE);
        alert.setDetails("   ");

        when(alertRepository.save(any(Alert.class))).thenAnswer(inv -> inv.getArgument(0));

        // WHEN
        final Alert result = engine.resolveManually(alert);

        // THEN the current behaviour keeps the leading blanks before the separator
        assertEquals(AlertStatus.RESOLVED, result.getStatus());
        assertEquals("    | Alert resolved manually by administrator", result.getDetails());
        assertTrue(result.getDetails().contains("Alert resolved manually by administrator"));
    }

    @Test
    @DisplayName("findAlertsPage: filters by status and course when both provided")
    void findAlertsPage_statusAndCourse_returnsFiltered() {
        // GIVEN
        final Pageable pageable = PageRequest.of(0, 10);
        final Page<Alert> page = new PageImpl<>(List.of(new Alert()), pageable, 1);
        when(alertRepository.findByStatusAndCourseIdOrderByTriggeredAtDesc(
                AlertStatus.ACTIVE, "C-1", pageable)).thenReturn(page);

        // WHEN
        final Page<Alert> result = engine.findAlertsPage(AlertStatus.ACTIVE, " C-1 ", pageable);

        // THEN
        assertEquals(1, result.getTotalElements());
        verify(alertRepository).findByStatusAndCourseIdOrderByTriggeredAtDesc(
                AlertStatus.ACTIVE, "C-1", pageable);
    }

    @Test
    @DisplayName("findAlertsPage: filters by status only when course is null")
    void findAlertsPage_statusOnly_returnsFiltered() {
        // GIVEN
        final Pageable pageable = PageRequest.of(0, 10);
        final Page<Alert> page = new PageImpl<>(List.of(new Alert()), pageable, 1);
        when(alertRepository.findByStatusOrderByTriggeredAtDesc(AlertStatus.ACTIVE, pageable))
                .thenReturn(page);

        // WHEN
        final Page<Alert> result = engine.findAlertsPage(AlertStatus.ACTIVE, null, pageable);

        // THEN
        assertEquals(1, result.getTotalElements());
        verify(alertRepository).findByStatusOrderByTriggeredAtDesc(AlertStatus.ACTIVE, pageable);
    }

    @Test
    @DisplayName("findAlertsPage: filters by course only when status is null")
    void findAlertsPage_courseOnly_returnsFiltered() {
        // GIVEN
        final Pageable pageable = PageRequest.of(0, 10);
        final Page<Alert> page = new PageImpl<>(List.of(new Alert()), pageable, 1);
        when(alertRepository.findByCourseIdOrderByTriggeredAtDesc("C-1", pageable))
                .thenReturn(page);

        // WHEN
        final Page<Alert> result = engine.findAlertsPage(null, "C-1", pageable);

        // THEN
        assertEquals(1, result.getTotalElements());
        verify(alertRepository).findByCourseIdOrderByTriggeredAtDesc("C-1", pageable);
    }

    @Test
    @DisplayName("findAlertsPage: returns all when status and course are null")
    void findAlertsPage_neitherFilter_returnsAll() {
        // GIVEN
        final Pageable pageable = PageRequest.of(0, 10);
        final Page<Alert> page = new PageImpl<>(List.of(new Alert()), pageable, 1);
        when(alertRepository.findAllByOrderByTriggeredAtDesc(pageable)).thenReturn(page);

        // WHEN
        final Page<Alert> result = engine.findAlertsPage(null, null, pageable);

        // THEN
        assertEquals(1, result.getTotalElements());
        verify(alertRepository).findAllByOrderByTriggeredAtDesc(pageable);
    }

    @Test
    @DisplayName("findAlertsPage: blank course is ignored and filters by status only")
    void findAlertsPage_blankCourse_filtersByStatusOnly() {
        // GIVEN
        final Pageable pageable = PageRequest.of(0, 10);
        final Page<Alert> page = new PageImpl<>(List.of(new Alert()), pageable, 1);
        when(alertRepository.findByStatusOrderByTriggeredAtDesc(AlertStatus.ACTIVE, pageable))
                .thenReturn(page);

        // WHEN
        final Page<Alert> result = engine.findAlertsPage(AlertStatus.ACTIVE, "   ", pageable);

        // THEN
        assertEquals(1, result.getTotalElements());
        verify(alertRepository).findByStatusOrderByTriggeredAtDesc(AlertStatus.ACTIVE, pageable);
    }

    @Test
    @DisplayName("resolveManually: clears breach tracker window when alert has a threshold")
    void resolveManually_withThreshold_clearsBreachTracker() {
        // GIVEN
        final UUID thresholdId = UUID.randomUUID();
        final AlertThreshold threshold = new AlertThreshold();
        threshold.setId(thresholdId);

        final Alert alert = new Alert();
        alert.setStatus(AlertStatus.ACTIVE);
        alert.setThreshold(threshold);
        alert.setCourseId("course-42");

        when(alertRepository.save(any(Alert.class))).thenAnswer(inv -> inv.getArgument(0));

        // WHEN
        final Alert result = engine.resolveManually(alert);

        // THEN
        assertEquals(AlertStatus.RESOLVED, result.getStatus());
        verify(breachTracker).clear(thresholdId, "course-42");
        verify(alertRepository).save(alert);
    }
}
