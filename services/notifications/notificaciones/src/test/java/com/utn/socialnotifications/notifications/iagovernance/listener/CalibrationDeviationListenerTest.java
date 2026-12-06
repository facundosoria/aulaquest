package com.utn.socialnotifications.notifications.iagovernance.listener;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.utn.socialnotifications.common.security.MissingEventOrganizationException;
import com.utn.socialnotifications.notifications.iagovernance.IaGovernanceProperties;
import com.utn.socialnotifications.notifications.iagovernance.model.CalibrationStatus;
import com.utn.socialnotifications.notifications.iagovernance.model.CourseIaCalibration;
import com.utn.socialnotifications.notifications.iagovernance.model.CourseProjection;
import com.utn.socialnotifications.notifications.iagovernance.model.DeviationMeasurement;
import com.utn.socialnotifications.notifications.iagovernance.model.IaGovernanceProcessedEvent;
import com.utn.socialnotifications.notifications.iagovernance.model.ProjectedCourseStatus;
import com.utn.socialnotifications.notifications.iagovernance.repository.IaGovernanceProcessedEventRepository;
import com.utn.socialnotifications.notifications.iagovernance.service.CourseCalibrationProjectionService;
import com.utn.socialnotifications.notifications.iagovernance.service.DeviationAlertProcessor;
import com.utn.socialnotifications.support.Organizations;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.support.Acknowledgment;

@ExtendWith(MockitoExtension.class)
class CalibrationDeviationListenerTest {

    private static final UUID COURSE = UUID.fromString("55555555-5555-5555-5555-555555555555");
    private static final UUID DOCENTE = UUID.fromString("66666666-6666-6666-6666-666666666666");
    private static final UUID EVENT_ID = UUID.fromString("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee");
    private static final Instant REPORTED_AT = Instant.parse("2026-03-20T03:00:00Z");

    @Mock
    private CourseCalibrationProjectionService projectionService;

    @Mock
    private DeviationAlertProcessor deviationProcessor;

    @Mock
    private IaGovernanceProcessedEventRepository processedEventRepository;

    @Mock
    private Acknowledgment acknowledgment;

    private ObjectMapper objectMapper;

    private CalibrationDeviationListener listener;

    @BeforeEach
    void setUp() {
        objectMapper = JsonMapper.builder()
                .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
                .addModule(new JavaTimeModule())
                .build();
        listener = listenerExpecting("CALIBRATION_SUSPENDED");
    }

    /**
     * Builds the listener for a given name of the still-undocumented deviation event.
     *
     * @param deviationEvent configured event name.
     * @return the listener under test.
     */
    private CalibrationDeviationListener listenerExpecting(final String deviationEvent) {
        return new CalibrationDeviationListener(projectionService,
                new IaGovernanceProperties(Duration.ofDays(7), Duration.ofHours(48), 5.0, 10.0,
                        "COURSE_COHORT_CREATED", deviationEvent),
                deviationProcessor, objectMapper, processedEventRepository);
    }

    private static String event(final String eventType, final String payload) {
        return "{\"event_id\":\"" + EVENT_ID + "\",\"event_type\":\"" + eventType
                + "\",\"event_version\":1,\"timestamp\":\"2026-03-20T03:00:00Z\",\"producer\":\"tema-07-llm\","
                + "\"organization_id\":\"" + Organizations.ORG_A + "\",\"payload\":" + payload + "}";
    }

    private static String event(final UUID eventId, final String eventType, final String payload) {
        return "{\"event_id\":\"" + eventId + "\",\"event_type\":\"" + eventType
                + "\",\"event_version\":1,\"timestamp\":\"2026-03-20T03:00:00Z\",\"producer\":\"tema-07-llm\","
                + "\"organization_id\":\"" + Organizations.ORG_A + "\",\"payload\":" + payload + "}";
    }

    @Test
    void anEventWithoutOrganizationIsNotProcessedAndIsLeftForRetry() {
        final String withoutOrganization = event("CALIBRATION_SUSPENDED",
                "{\"course_id\":\"" + COURSE + "\",\"deviation_metric\":8.2}")
                .replaceFirst("\"organization_id\":\"[^\"]*\",", "");

        try {
            listener.onCalibrationEvent(withoutOrganization, acknowledgment);
        } catch (MissingEventOrganizationException expected) {
            // Rethrowing is what sends the event to retry and dead-letter delivery.
        }

        verify(projectionService, never()).recordRecalibrationResult(any(), any(), any(Double.class), any());
    }

    private CourseIaCalibration projected() {
        return new CourseIaCalibration(Organizations.ORG_A, COURSE, CalibrationStatus.EN_PROCESO, null, null,
                new CourseProjection(ProjectedCourseStatus.ACTIVE, REPORTED_AT, DOCENTE), REPORTED_AT);
    }

    private void projectionAnswers() {
        when(projectionService.recordRecalibrationResult(any(), eq(COURSE), any(Double.class), any()))
                .thenReturn(projected());
    }

    @Test
    void recordsTheDeviationAndDelegatesTheThresholdCheck() {
        projectionAnswers();

        listener.onCalibrationEvent(event("CALIBRATION_SUSPENDED",
                "{\"course_id\":\"" + COURSE + "\",\"deviation_metric\":8.2}"), acknowledgment);

        verify(projectionService).recordRecalibrationResult(Organizations.ORG_A, COURSE, 8.2, REPORTED_AT);
        verify(deviationProcessor).process(any(), eq(DeviationMeasurement.ofAverage(8.2)),
                eq(REPORTED_AT), eq(EVENT_ID));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void delegatesThePerDimensionNumbersWhenThePayloadCarriesThem() {
        projectionAnswers();

        String payload = "{\"course_id\":\"" + COURSE + "\",\"deviation_metric\":8.2,"
                + "\"dimension_deviations\":{\"coherence\":11.0,\"rubric\":-12.0}}";

        listener.onCalibrationEvent(event("CALIBRATION_SUSPENDED", payload), acknowledgment);

        ArgumentCaptor<DeviationMeasurement> measurement =
                ArgumentCaptor.forClass(DeviationMeasurement.class);
        verify(deviationProcessor).process(any(), measurement.capture(), eq(REPORTED_AT), eq(EVENT_ID));

        assertEquals(8.2, measurement.getValue().averageDeviation());
        assertEquals(Map.of("coherence", 11.0, "rubric", -12.0),
                measurement.getValue().dimensionDeviations());
    }

    @Test
    void dropsDimensionsReportedWithoutANumber() {
        projectionAnswers();

        String payload = "{\"course_id\":\"" + COURSE + "\",\"deviation_metric\":8.2,"
                + "\"dimension_deviations\":{\"valid\":9.0,\"not_a_number\":\"ten\"}}";

        listener.onCalibrationEvent(event("CALIBRATION_SUSPENDED", payload), acknowledgment);

        ArgumentCaptor<DeviationMeasurement> measurement =
                ArgumentCaptor.forClass(DeviationMeasurement.class);
        verify(deviationProcessor).process(any(), measurement.capture(), eq(REPORTED_AT), eq(EVENT_ID));

        assertEquals(Map.of("valid", 9.0), measurement.getValue().dimensionDeviations());
    }

    @Test
    void ignoresEventsOtherThanTheConfiguredDeviationName() {
        listener.onCalibrationEvent(event("NOT_A_DEVIATION_EVENT",
                "{\"course_id\":\"" + COURSE + "\",\"deviation_metric\":8.2}"), acknowledgment);

        verify(projectionService, never()).recordRecalibrationResult(any(), any(), any(Double.class), any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void rejectsAnEnvelopeVersionOtherThanOne() {
        String v2 = event("CALIBRATION_SUSPENDED",
                "{\"course_id\":\"" + COURSE + "\",\"deviation_metric\":8.2}")
                .replace("\"event_version\":1", "\"event_version\":2");

        listener.onCalibrationEvent(v2, acknowledgment);

        verify(projectionService, never()).recordRecalibrationResult(any(), any(), any(Double.class), any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void rejectsAnEnvelopeWithoutVersion() {
        String noVersion = event("CALIBRATION_SUSPENDED",
                "{\"course_id\":\"" + COURSE + "\",\"deviation_metric\":8.2}")
                .replace("\"event_version\":1,", "");

        listener.onCalibrationEvent(noVersion, acknowledgment);

        verify(projectionService, never()).recordRecalibrationResult(any(), any(), any(Double.class), any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void ignoresAnEventWithoutCourse() {
        listener.onCalibrationEvent(event("CALIBRATION_SUSPENDED", "{\"deviation_metric\":8.2}"), acknowledgment);

        verify(projectionService, never()).recordRecalibrationResult(any(), any(), any(Double.class), any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void ignoresAnEventWithoutDeviation() {
        listener.onCalibrationEvent(event("CALIBRATION_SUSPENDED",
                "{\"course_id\":\"" + COURSE + "\"}"), acknowledgment);

        verify(projectionService, never()).recordRecalibrationResult(any(), any(), any(Double.class), any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void refusesANegativeDeviationInsteadOfStoringIt() {
        listener.onCalibrationEvent(event("CALIBRATION_SUSPENDED",
                "{\"course_id\":\"" + COURSE + "\",\"deviation_metric\":-2.5}"), acknowledgment);

        verify(projectionService, never()).recordRecalibrationResult(any(), any(), any(Double.class), any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void acknowledgesAMalformedEventInsteadOfBlockingThePartition() {
        listener.onCalibrationEvent("not json at all", acknowledgment);

        verify(projectionService, never()).recordRecalibrationResult(any(), any(), any(Double.class), any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void acceptsAnIntegerDeviation() {
        projectionAnswers();

        listener.onCalibrationEvent(event("CALIBRATION_SUSPENDED",
                "{\"course_id\":\"" + COURSE + "\",\"deviation_metric\":9}"), acknowledgment);

        verify(projectionService).recordRecalibrationResult(Organizations.ORG_A, COURSE, 9.0, REPORTED_AT);
    }

    @Test
    void whenEventWasAlreadyProcessedItIsAcknowledgedAndSkippedWithoutRecalibration() {
        when(processedEventRepository.existsById(EVENT_ID)).thenReturn(true);

        listener.onCalibrationEvent(event("CALIBRATION_SUSPENDED",
                "{\"course_id\":\"" + COURSE + "\",\"deviation_metric\":8.2}"), acknowledgment);

        verify(acknowledgment).acknowledge();
        verify(projectionService, never()).recordRecalibrationResult(any(), any(), any(Double.class), any());
        verify(deviationProcessor, never()).process(any(), any(), any(), any());
        verify(processedEventRepository, never()).save(any());
    }

    @Test
    void whenEventIsProcessedSuccessfullyItIsRecordedInProcessedEvents() {
        when(processedEventRepository.existsById(EVENT_ID)).thenReturn(false);
        projectionAnswers();

        listener.onCalibrationEvent(event("CALIBRATION_SUSPENDED",
                "{\"course_id\":\"" + COURSE + "\",\"deviation_metric\":8.2}"), acknowledgment);

        verify(acknowledgment).acknowledge();
        verify(projectionService).recordRecalibrationResult(Organizations.ORG_A, COURSE, 8.2, REPORTED_AT);
        verify(deviationProcessor).process(any(), eq(DeviationMeasurement.ofAverage(8.2)),
                eq(REPORTED_AT), eq(EVENT_ID));

        ArgumentCaptor<IaGovernanceProcessedEvent> captor = ArgumentCaptor.forClass(IaGovernanceProcessedEvent.class);
        verify(processedEventRepository).save(captor.capture());
        assertEquals(EVENT_ID, captor.getValue().getEventId());
        assertEquals(REPORTED_AT, captor.getValue().getProcessedAt());
    }
}
