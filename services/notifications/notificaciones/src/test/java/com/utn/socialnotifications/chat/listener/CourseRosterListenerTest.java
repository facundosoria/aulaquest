package com.utn.socialnotifications.chat.listener;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.utn.socialnotifications.chat.course.service.CourseProjectionService;
import com.utn.socialnotifications.chat.roster.CourseRosterProjector;
import com.utn.socialnotifications.support.Organizations;
import com.utn.socialnotifications.shared.kafka.ContractEventReader;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.support.Acknowledgment;

@ExtendWith(MockitoExtension.class)
class CourseRosterListenerTest {

    private static final UUID COHORT = UUID.fromString("55555555-5555-5555-5555-555555555555");
    private static final UUID STUDENT = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");

    @Mock
    private CourseRosterProjector projector;

    @Mock
    private Acknowledgment acknowledgment;

    @Mock
    private CourseProjectionService courses;

    private CourseRosterListener listener;

    @BeforeEach
    void setUp() {
        ObjectMapper mapper = JsonMapper.builder()
                .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
                .addModule(new JavaTimeModule())
                .build();
        listener = new CourseRosterListener(projector, new ContractEventReader(mapper), courses);
    }

    @Test
    void anEventOfAnotherOrganizationCannotEnrollIntoACourseItDoesNotOwn() {
        when(courses.ownerOf(COHORT)).thenReturn(Optional.of(Organizations.ORG_A));

        listener.onCourseEvent(event("STUDENT_ENROLLED",
                "{\"course_cohort_id\":\"" + COHORT + "\",\"student_id\":\"" + STUDENT + "\"}")
                .replace(Organizations.ORG_A.toString(), Organizations.ORG_B.toString()),
                acknowledgment);

        verify(projector, never()).apply(any(), any(), any(), any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void anEventWithoutOrganizationIsNeverProjected() {
        final String withoutOrganization = event("STUDENT_ENROLLED",
                "{\"course_cohort_id\":\"" + COHORT + "\",\"student_id\":\"" + STUDENT + "\"}")
                .replace("\"organization_id\":\"" + Organizations.ORG_A + "\",", "");

        org.assertj.core.api.Assertions.assertThatThrownBy(
                () -> listener.onCourseEvent(withoutOrganization, acknowledgment))
                .isInstanceOf(com.utn.socialnotifications.common.security.MissingEventOrganizationException.class);

        verify(projector, never()).apply(any(), any(), any(), any());
    }

    @Test
    void anEnrollmentIsProjectedAndAcknowledged() {
        listener.onCourseEvent(event("STUDENT_ENROLLED",
                "{\"course_cohort_id\":\"" + COHORT + "\",\"student_id\":\"" + STUDENT + "\"}"), acknowledgment);

        verify(projector).apply(any(UUID.class), eq("STUDENT_ENROLLED"), eq(COHORT), eq(STUDENT));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void enrollment_accepts_course_id_and_user_id_fallbacks() {
        listener.onCourseEvent(event("STUDENT_ENROLLED",
                "{\"course_id\":\"" + COHORT + "\",\"user_id\":\"" + STUDENT + "\"}"), acknowledgment);

        verify(projector).apply(any(UUID.class), eq("STUDENT_ENROLLED"), eq(COHORT), eq(STUDENT));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void enrollment_accepts_camel_case_payload_fields() {
        listener.onCourseEvent(event("STUDENT_ENROLLED",
                "{\"courseCohortId\":\"" + COHORT + "\",\"studentId\":\"" + STUDENT + "\"}"), acknowledgment);

        verify(projector).apply(any(UUID.class), eq("STUDENT_ENROLLED"), eq(COHORT), eq(STUDENT));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void aDuplicateDeliveryPassesSameEventIdToProjectorAndIsAcknowledged() {
        UUID eventId = UUID.randomUUID();
        String payload = event(eventId, "STUDENT_ENROLLED",
                "{\"course_cohort_id\":\"" + COHORT + "\",\"student_id\":\"" + STUDENT + "\"}");

        listener.onCourseEvent(payload, acknowledgment);
        listener.onCourseEvent(payload, acknowledgment);

        verify(projector, times(2)).apply(eq(eventId), eq("STUDENT_ENROLLED"), eq(COHORT), eq(STUDENT));
        verify(acknowledgment, times(2)).acknowledge();
    }

    @Test
    void aMalformedEventIsAcknowledgedAndNotProjected() {
        listener.onCourseEvent("not json", acknowledgment);

        verify(projector, never()).apply(any(), any(), any(), any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void aWrongVersionIsIgnored() {
        String payload = event("COURSE_COHORT_ARCHIVED", "{\"course_cohort_id\":\"" + COHORT + "\"}")
                .replace("\"event_version\":1", "\"event_version\":2");

        listener.onCourseEvent(payload, acknowledgment);

        verify(projector, never()).apply(any(), any(), any(), any());
        verify(acknowledgment).acknowledge();
    }

    private static String event(final String eventType, final String payload) {
        return event(UUID.randomUUID(), eventType, payload);
    }

    private static String event(final UUID eventId, final String eventType, final String payload) {
        return "{\"event_id\":\"" + eventId + "\",\"event_type\":\"" + eventType
                + "\",\"event_version\":1,\"timestamp\":\"2026-03-08T04:00:00Z\","
                + "\"organization_id\":\"" + Organizations.ORG_A + "\","
                + "\"producer\":\"tema-02-cursos-matricula\",\"payload\":" + payload + "}";
    }
}
