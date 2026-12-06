package com.utn.socialnotifications.notifications.iagovernance.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.notifications.iagovernance.IaGovernanceProperties;
import com.utn.socialnotifications.notifications.iagovernance.model.CalibrationStatus;
import com.utn.socialnotifications.notifications.iagovernance.model.CourseIaCalibration;
import com.utn.socialnotifications.notifications.iagovernance.model.CourseProjection;
import com.utn.socialnotifications.notifications.iagovernance.model.DeviationMeasurement;
import com.utn.socialnotifications.notifications.iagovernance.model.GovernanceEventType;
import com.utn.socialnotifications.notifications.iagovernance.model.GovernanceRecipientType;
import com.utn.socialnotifications.notifications.iagovernance.model.GovernanceSeverity;
import com.utn.socialnotifications.notifications.iagovernance.model.IaGovernanceAlert;
import com.utn.socialnotifications.notifications.iagovernance.model.ProjectedCourseStatus;
import com.utn.socialnotifications.notifications.iagovernance.repository.IaGovernanceAlertRepository;
import com.utn.socialnotifications.support.Organizations;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Threshold simulation for the deviation alert (G02 HU2/6, T07): the story requires checking that
 * the reported deviation actually exceeds the configured tolerance before raising an incident.
 */
@ExtendWith(MockitoExtension.class)
class DeviationAlertProcessorTest {

    private static final UUID COURSE = UUID.fromString("55555555-5555-5555-5555-555555555555");
    private static final UUID DOCENTE = UUID.fromString("66666666-6666-6666-6666-666666666666");
    private static final UUID ADMIN = UUID.fromString("77777777-7777-7777-7777-777777777777");
    private static final Instant NOW = Instant.parse("2026-03-20T03:00:00Z");

    @Mock
    private IaGovernanceAlertRepository alertRepository;

    @Mock
    private GovernanceBellDispatcher bellDispatcher;

    private CourseIaCalibration course;

    @BeforeEach
    void setUp() {
        course = new CourseIaCalibration(Organizations.ORG_A, COURSE, CalibrationStatus.EN_PROCESO, null, null,
                new CourseProjection(ProjectedCourseStatus.ACTIVE, Instant.parse("2026-03-01T09:00:00Z"), DOCENTE),
                NOW);
    }

    private DeviationAlertProcessor processorWithThreshold(final double threshold) {
        return new DeviationAlertProcessor(
                alertRepository,
                new GovernanceRecipientResolver(),
                IaGovernanceProperties.withDefaults(Duration.ofDays(7), Duration.ofHours(48), threshold),
                bellDispatcher);
    }

    private void echoSavedAlerts() {
        when(alertRepository.save(any(IaGovernanceAlert.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
    }

    private DeviationAlertProcessor processorWithCaps(final double average, final double dimension) {
        return new DeviationAlertProcessor(
                alertRepository,
                new GovernanceRecipientResolver(),
                new IaGovernanceProperties(Duration.ofDays(7), Duration.ofHours(48), average, dimension,
                        "COURSE_COHORT_CREATED", "CALIBRATION_SUSPENDED"),
                bellDispatcher);
    }

    @Test
    void raisesAnIncidentWhenOneDimensionBreaksTheCapThoughTheAverageIsFine() {
        echoSavedAlerts();
        // PAR-14's second condition. An average of 2.4 is comfortably inside the 5-point tolerance,
        // but a single dimension 12.5 points off means the evaluator is not calibrated.
        DeviationMeasurement measurement = new DeviationMeasurement(2.4,
                Map.of("claridad", 1.2, "correctitud", 12.5));

        List<IaGovernanceAlert> raised = processorWithCaps(5.0, 10.0).process(course, measurement, NOW, null);

        assertEquals(1, raised.size());
        assertEquals(2.4, raised.get(0).getDeviationMetric(),
                "the alert records the average, which is the number the projection stores");
    }

    @Test
    void aDimensionBelowTheHumanReferenceBreaksTheCapToo() {
        echoSavedAlerts();
        // PAR-14 writes the cap as ±10 points, so the sign of the deviation does not matter.
        DeviationMeasurement measurement = new DeviationMeasurement(2.4, Map.of("correctitud", -12.5));

        assertEquals(1, processorWithCaps(5.0, 10.0).process(course, measurement, NOW, null).size());
    }

    @Test
    void raisesNothingWhenBothHalvesOfParFourteenHold() {
        DeviationMeasurement measurement = new DeviationMeasurement(2.4,
                Map.of("claridad", 1.2, "correctitud", -9.5));

        assertTrue(processorWithCaps(5.0, 10.0).process(course, measurement, NOW, null).isEmpty());
        verify(alertRepository, never()).save(any());
    }

    @Test
    void aDimensionExactlyAtTheCapIsNotAnIncident() {
        DeviationMeasurement measurement = new DeviationMeasurement(2.4, Map.of("correctitud", 10.0));

        assertTrue(processorWithCaps(5.0, 10.0).process(course, measurement, NOW, null).isEmpty(),
                "PAR-14 tolerates a deviation of 10 points; it is exceeding it that breaks calibration");
    }

    @Test
    void aBreachedAverageStillAlertsWhenEveryDimensionIsInsideTheCap() {
        echoSavedAlerts();
        DeviationMeasurement measurement = new DeviationMeasurement(8.2, Map.of("claridad", 9.0));

        assertEquals(1, processorWithCaps(5.0, 10.0).process(course, measurement, NOW, null).size());
    }

    @Test
    void honoursAPerDimensionCapTheCatedraLowers() {
        echoSavedAlerts();
        DeviationMeasurement measurement = new DeviationMeasurement(2.4, Map.of("correctitud", 6.0));

        assertEquals(1, processorWithCaps(5.0, 5.0).process(course, measurement, NOW, null).size());
    }

    @Test
    void raisesAnIncidentWhenTheDeviationExceedsTheThreshold() {
        echoSavedAlerts();

        List<IaGovernanceAlert> raised = processorWithThreshold(5.0).process(course, 8.2, NOW);

        assertEquals(1, raised.size());
        assertEquals(DOCENTE, raised.get(0).getRecipientId());
        assertEquals(GovernanceRecipientType.DOCENTE, raised.get(0).getRecipientType());
        for (IaGovernanceAlert alert : raised) {
            assertEquals(GovernanceEventType.DESVIO_RECALIBRACION, alert.getEventType());
            assertEquals(GovernanceSeverity.CRITICA, alert.getSeverity());
            assertEquals(8.2, alert.getDeviationMetric());
        }
    }

    @Test
    void raisesNothingWhenTheDeviationIsInsideTolerance() {
        List<IaGovernanceAlert> raised = processorWithThreshold(5.0).process(course, 3.1, NOW);

        assertTrue(raised.isEmpty());
        verify(alertRepository, never()).save(any());
    }

    @Test
    void aDeviationExactlyAtTheThresholdIsNotAnIncident() {
        List<IaGovernanceAlert> raised = processorWithThreshold(5.0).process(course, 5.0, NOW);

        assertTrue(raised.isEmpty(), "the story alerts when the deviation exceeds the threshold, not when it meets it");
        verify(alertRepository, never()).save(any());
    }

    @Test
    void honoursAThresholdTheCatedraRaises() {
        List<IaGovernanceAlert> raised = processorWithThreshold(10.0).process(course, 8.2, NOW);

        assertTrue(raised.isEmpty(), "8.2 is tolerated once the cátedra homologates a 10% threshold");
    }

    @Test
    void honoursAThresholdTheCatedraLowers() {
        echoSavedAlerts();

        assertEquals(1, processorWithThreshold(2.0).process(course, 3.1, NOW).size());
    }

    @Test
    void everyRunIsItsOwnIncident() {
        echoSavedAlerts();
        DeviationAlertProcessor processor = processorWithThreshold(5.0);

        processor.process(course, 8.2, NOW);
        List<IaGovernanceAlert> second = processor.process(course, 9.4, NOW.plusSeconds(86400));

        assertEquals(1, second.size(), "a course may legitimately deviate again on a later run");
        assertEquals(9.4, second.get(0).getDeviationMetric());
    }

    @Test
    void aRedeliveredEventRaisesNothing() {
        UUID eventId = UUID.fromString("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee");
        when(alertRepository.existsBySourceEventId(eventId)).thenReturn(true);

        List<IaGovernanceAlert> raised = processorWithThreshold(5.0).process(course, 8.2, NOW, eventId);

        assertTrue(raised.isEmpty(), "Kafka delivers at least once; a replay must not alert twice");
        verify(alertRepository, never()).save(any());
    }

    @Test
    void theFirstDeliveryOfAnEventStampsItOnTheAlert() {
        echoSavedAlerts();
        UUID eventId = UUID.fromString("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee");

        List<IaGovernanceAlert> raised = processorWithThreshold(5.0).process(course, 8.2, NOW, eventId);

        assertEquals(1, raised.size());
        for (IaGovernanceAlert alert : raised) {
            assertEquals(eventId, alert.getSourceEventId());
        }
    }

    @Test
    void anAlertRaisedByTheJobCarriesNoSourceEvent() {
        echoSavedAlerts();

        List<IaGovernanceAlert> raised = processorWithThreshold(5.0).process(course, 8.2, NOW);

        assertEquals(null, raised.get(0).getSourceEventId());
    }

    @Test
    void alertsNobodyWhenTheCourseHasNoKnownTitular() {
        CourseIaCalibration orphan = new CourseIaCalibration(Organizations.ORG_A, COURSE, CalibrationStatus.EN_PROCESO, null, null,
                new CourseProjection(ProjectedCourseStatus.ACTIVE, null, null), NOW);

        List<IaGovernanceAlert> raised = processorWithThreshold(5.0).process(orphan, 8.2, NOW);

        assertEquals(0, raised.size());
    }
}
