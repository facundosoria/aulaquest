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
import com.utn.socialnotifications.notifications.iagovernance.model.IaGovernanceProcessedEvent;
import com.utn.socialnotifications.notifications.iagovernance.model.ProjectedCourseStatus;
import com.utn.socialnotifications.notifications.iagovernance.repository.IaGovernanceProcessedEventRepository;
import com.utn.socialnotifications.notifications.iagovernance.service.CourseCalibrationProjectionService;
import com.utn.socialnotifications.notifications.iagovernance.service.PreventiveCalibrationScanner;
import com.utn.socialnotifications.support.Organizations;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.support.Acknowledgment;

/**
 * Covers the projection against the events the courses domain really publishes
 * (COURSE_COHORT_ACTIVATED, PROFESSOR_ASSIGNED), with the field names and types of its contract.
 */
@ExtendWith(MockitoExtension.class)
class CourseProjectionListenerTest {

    private static final UUID COHORT = UUID.fromString("55555555-5555-5555-5555-555555555555");
    private static final UUID PROFESSOR = UUID.fromString("66666666-6666-6666-6666-666666666666");
    private static final Instant CONSUMED_AT = Instant.parse("2026-03-08T04:00:00Z");

    @Mock
    private CourseCalibrationProjectionService projectionService;

    @Mock
    private PreventiveCalibrationScanner preventiveScanner;

    @Mock
    private IaGovernanceProcessedEventRepository processedEventRepository;

    @Mock
    private Acknowledgment acknowledgment;

    private ObjectMapper objectMapper;

    private CourseProjectionListener listener;

    @BeforeEach
    void setUp() {
        objectMapper = JsonMapper.builder()
                .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
                .addModule(new JavaTimeModule())
                .build();
        listener = listenerExpecting("COURSE_COHORT_CREATED");
    }

    /**
     * Builds the listener for a given name of the still-unpublished DRAFT cohort event.
     *
     * @param draftCohortEvent configured event name.
     * @return the listener under test.
     */
    private CourseProjectionListener listenerExpecting(final String draftCohortEvent) {
        return new CourseProjectionListener(projectionService, preventiveScanner,
                new IaGovernanceProperties(Duration.ofDays(7), Duration.ofHours(48), 5.0, 10.0,
                        draftCohortEvent, "CALIBRATION_SUSPENDED"),
                objectMapper, processedEventRepository);
    }

    private static CourseIaCalibration draftCohort(final UUID titular) {
        return new CourseIaCalibration(Organizations.ORG_A, COHORT, CalibrationStatus.NO_CALIBRADA, null, null,
                new CourseProjection(ProjectedCourseStatus.DRAFT,
                        Instant.parse("2026-03-15T00:00:00Z"), titular),
                CONSUMED_AT);
    }

    private static String event(final String eventType, final String payload) {
        return "{\"event_id\":\"" + UUID.randomUUID() + "\",\"event_type\":\"" + eventType
                + "\",\"event_version\":1,\"timestamp\":\"2026-03-08T04:00:00Z\","
                + "\"producer\":\"tema-02-cursos-matricula\",\"organization_id\":\"" + Organizations.ORG_A
                + "\",\"payload\":" + payload + "}";
    }

    private static String event(final UUID eventId, final String eventType, final String payload) {
        return "{\"event_id\":\"" + eventId + "\",\"event_type\":\"" + eventType
                + "\",\"event_version\":1,\"timestamp\":\"2026-03-08T04:00:00Z\","
                + "\"producer\":\"tema-02-cursos-matricula\",\"organization_id\":\"" + Organizations.ORG_A
                + "\",\"payload\":" + payload + "}";
    }

    @Test
    void anEventWithoutOrganizationIsNotProjectedAndIsLeftForRetry() {
        final String withoutOrganization = event("COURSE_COHORT_ACTIVATED", "{\"course_cohort_id\":\"" + COHORT
                + "\"}").replaceFirst("\"organization_id\":\"[^\"]*\",", "");

        try {
            listener.onCourseEvent(withoutOrganization, acknowledgment);
        } catch (MissingEventOrganizationException expected) {
            // Rethrowing is what lets the error handler send the message to the dead-letter topic.
        }

        verify(projectionService, never()).projectCohortCalendar(any(), any(), any(), any(), any());
    }

    @Test
    void recordsTheCalendarWhenACohortIsActivated() {
        listener.onCourseEvent(event("COURSE_COHORT_ACTIVATED", "{\"course_cohort_id\":\"" + COHORT
                + "\",\"start_date\":\"2026-03-15\"}"), acknowledgment);

        verify(projectionService).projectCohortCalendar(Organizations.ORG_A, COHORT, ProjectedCourseStatus.ACTIVE,
                Instant.parse("2026-03-15T00:00:00Z"), CONSUMED_AT);
        verify(acknowledgment).acknowledge();
    }

    @Test
    void evaluatesTheCohortImmediatelyWhenCreatedInsideTheAlertWindow() {
        when(projectionService.projectCohortCalendar(any(), any(), any(), any(), any()))
                .thenReturn(draftCohort(null));

        listener.onCourseEvent(event("COURSE_COHORT_CREATED", "{\"course_cohort_id\":\"" + COHORT
                + "\",\"start_date\":\"2026-03-15\"}"), acknowledgment);

        verify(projectionService).projectCohortCalendar(Organizations.ORG_A, COHORT, ProjectedCourseStatus.DRAFT,
                Instant.parse("2026-03-15T00:00:00Z"), CONSUMED_AT);
        verify(preventiveScanner).evaluate(any(CourseIaCalibration.class), eq(CONSUMED_AT));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void evaluatesTheCohortImmediatelyWhenTheTitularArrives() {
        when(projectionService.assignTitular(any(), any(), any(), any()))
                .thenReturn(draftCohort(PROFESSOR));

        listener.onCourseEvent(event("PROFESSOR_ASSIGNED", "{\"course_cohort_id\":\"" + COHORT
                + "\",\"professor_id\":\"" + PROFESSOR + "\",\"role\":\"PROFESSOR\"}"), acknowledgment);

        verify(projectionService).assignTitular(Organizations.ORG_A, COHORT, PROFESSOR, CONSUMED_AT);
        verify(preventiveScanner).evaluate(any(CourseIaCalibration.class), eq(CONSUMED_AT));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void remembersTheTitularIfTheCreationEventNamesOne() {
        when(projectionService.projectCohortCalendar(any(), any(), any(), any(), any()))
                .thenReturn(draftCohort(null));
        when(projectionService.assignTitular(any(), any(), any(), any()))
                .thenReturn(draftCohort(PROFESSOR));

        listener.onCourseEvent(event("COURSE_COHORT_CREATED", "{\"course_cohort_id\":\"" + COHORT
                + "\",\"start_date\":\"2026-03-15\",\"professor_id\":\"" + PROFESSOR + "\"}"), acknowledgment);

        ArgumentCaptor<Instant> moment = ArgumentCaptor.forClass(Instant.class);
        verify(projectionService).assignTitular(eq(Organizations.ORG_A), eq(COHORT), eq(PROFESSOR), moment.capture());
        assertEquals(CONSUMED_AT, moment.getValue());
        verify(preventiveScanner).evaluate(any(CourseIaCalibration.class), eq(CONSUMED_AT));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void supportsConfiguringTheProvisionalDraftEventName() {
        CourseProjectionListener customListener = listenerExpecting("DRAFT_COHORT_PUBLISHED");
        when(projectionService.projectCohortCalendar(any(), any(), any(), any(), any()))
                .thenReturn(draftCohort(null));

        customListener.onCourseEvent(event("DRAFT_COHORT_PUBLISHED", "{\"course_cohort_id\":\"" + COHORT
                + "\",\"start_date\":\"2026-03-15\"}"), acknowledgment);

        verify(projectionService).projectCohortCalendar(Organizations.ORG_A, COHORT, ProjectedCourseStatus.DRAFT,
                Instant.parse("2026-03-15T00:00:00Z"), CONSUMED_AT);
        verify(preventiveScanner).evaluate(any(CourseIaCalibration.class), eq(CONSUMED_AT));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void recordsTheTitularWhenAProfessorIsAssigned() {
        listener.onCourseEvent(event("PROFESSOR_ASSIGNED", "{\"course_cohort_id\":\"" + COHORT
                + "\",\"professor_id\":\"" + PROFESSOR + "\",\"role\":\"PROFESSOR\"}"), acknowledgment);

        verify(projectionService).assignTitular(Organizations.ORG_A, COHORT, PROFESSOR, CONSUMED_AT);
        verify(acknowledgment).acknowledge();
    }

    @Test
    void ignoresAssignmentsThatAreNotTheTitular() {
        // The courses domain assigns GESTOR and PROFESSOR_READ_ONLY through the same event, and the
        // story alerts only the docente titular.
        listener.onCourseEvent(event("PROFESSOR_ASSIGNED", "{\"course_cohort_id\":\"" + COHORT
                + "\",\"professor_id\":\"" + PROFESSOR + "\",\"role\":\"GESTOR\"}"), acknowledgment);
        listener.onCourseEvent(event("PROFESSOR_ASSIGNED", "{\"course_cohort_id\":\"" + COHORT
                + "\",\"professor_id\":\"" + PROFESSOR + "\",\"role\":\"PROFESSOR_READ_ONLY\"}"), acknowledgment);

        verify(projectionService, never()).assignTitular(any(), any(), any(), any());
    }

    @Test
    void ignoresAnAssignmentWithoutProfessor() {
        listener.onCourseEvent(event("PROFESSOR_ASSIGNED", "{\"course_cohort_id\":\"" + COHORT
                + "\",\"role\":\"PROFESSOR\"}"), acknowledgment);

        verify(projectionService, never()).assignTitular(any(), any(), any(), any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void ignoresEventTypesThatCarryNothingForTheProjection() {
        listener.onCourseEvent(event("STUDENT_ENROLLED", "{\"course_cohort_id\":\"" + COHORT
                + "\",\"student_id\":\"" + PROFESSOR + "\"}"), acknowledgment);

        verify(projectionService, never()).projectCohortCalendar(any(), any(), any(), any(), any());
        verify(projectionService, never()).assignTitular(any(), any(), any(), any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void ignoresAnEventWithoutCohort() {
        listener.onCourseEvent(event("COURSE_COHORT_ACTIVATED", "{\"start_date\":\"2026-03-15\"}"),
                acknowledgment);

        verify(projectionService, never()).projectCohortCalendar(any(), any(), any(), any(), any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void rejectsAnEnvelopeVersionTheContractDoesNotSupport() {
        String v2 = event("COURSE_COHORT_ACTIVATED", "{\"course_cohort_id\":\"" + COHORT + "\"}")
                .replace("\"event_version\":1", "\"event_version\":2");

        listener.onCourseEvent(v2, acknowledgment);

        verify(projectionService, never()).projectCohortCalendar(any(), any(), any(), any(), any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void rejectsAnEnvelopeWithoutVersion() {
        String noVersion = event("COURSE_COHORT_ACTIVATED", "{\"course_cohort_id\":\"" + COHORT + "\"}")
                .replace("\"event_version\":1,", "");

        listener.onCourseEvent(noVersion, acknowledgment);

        verify(projectionService, never()).projectCohortCalendar(any(), any(), any(), any(), any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void acknowledgesAMalformedEventInsteadOfBlockingThePartition() {
        listener.onCourseEvent("not json at all", acknowledgment);

        verify(projectionService, never()).projectCohortCalendar(any(), any(), any(), any(), any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void toleratesAMalformedCohortId() {
        listener.onCourseEvent(event("COURSE_COHORT_ACTIVATED",
                "{\"course_cohort_id\":\"not-a-uuid\"}"), acknowledgment);

        verify(projectionService, never()).projectCohortCalendar(any(), eq(null), any(), any(), any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void whenEventWasAlreadyProcessedItIsAcknowledgedAndSkippedWithoutProjecting() {
        UUID eventId = UUID.randomUUID();
        when(processedEventRepository.existsById(eventId)).thenReturn(true);

        listener.onCourseEvent(event(eventId, "COURSE_COHORT_ACTIVATED", "{\"course_cohort_id\":\"" + COHORT
                + "\",\"start_date\":\"2026-03-15\"}"), acknowledgment);

        verify(acknowledgment).acknowledge();
        verify(projectionService, never()).projectCohortCalendar(any(), any(), any(), any(), any());
        verify(preventiveScanner, never()).evaluate(any(), any());
        verify(processedEventRepository, never()).save(any());
    }

    @Test
    void whenEventIsProcessedSuccessfullyItIsRecordedInProcessedEvents() {
        UUID eventId = UUID.randomUUID();
        when(processedEventRepository.existsById(eventId)).thenReturn(false);

        listener.onCourseEvent(event(eventId, "COURSE_COHORT_ACTIVATED", "{\"course_cohort_id\":\"" + COHORT
                + "\",\"start_date\":\"2026-03-15\"}"), acknowledgment);

        verify(acknowledgment).acknowledge();
        verify(projectionService).projectCohortCalendar(Organizations.ORG_A, COHORT, ProjectedCourseStatus.ACTIVE,
                Instant.parse("2026-03-15T00:00:00Z"), CONSUMED_AT);
        ArgumentCaptor<IaGovernanceProcessedEvent> captor = ArgumentCaptor.forClass(IaGovernanceProcessedEvent.class);
        verify(processedEventRepository).save(captor.capture());
        assertEquals(eventId, captor.getValue().getEventId());
        assertEquals(CONSUMED_AT, captor.getValue().getProcessedAt());
    }
}
