package com.utn.socialnotifications.chat.course.listener;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.course.exception.CorruptCourseEventException;
import com.utn.socialnotifications.chat.course.model.CourseStatus;
import com.utn.socialnotifications.chat.course.service.CourseProjectionWriter;
import com.utn.socialnotifications.common.security.IdentityHeaders;
import com.utn.socialnotifications.common.security.MissingEventOrganizationException;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.support.Acknowledgment;

/**
 * Unit tests of {@link CourseLifecycleEventListener} (HU3/12, T04): the events the courses domain
 * publishes are projected, everything that carries nothing is skipped, and a broken contract is
 * left to escape so the poller's error handler can send it to the dead letter topic.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("HU3/12 / T04 — Course lifecycle listener")
class CourseLifecycleEventListenerTest {

    /** Course (cohort) used by every scenario. */
    private static final UUID COHORT = UUID.fromString("55555555-5555-5555-5555-555555555555");

    /** User used by the membership scenarios. */
    private static final UUID USER = UUID.fromString("66666666-6666-6666-6666-666666666666");

    /** Event time. */
    private static final Instant AT = Instant.parse("2026-03-08T04:00:00Z");

    @Mock
    private CourseProjectionWriter writer;

    @Mock
    private Acknowledgment acknowledgment;

    private CourseLifecycleEventListener listener;

    @BeforeEach
    void setUp() {
        final ObjectMapper objectMapper = JsonMapper.builder()
                .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
                .addModule(new JavaTimeModule())
                .build();
        listener = new CourseLifecycleEventListener(writer, objectMapper, "COURSE_COHORT_CREATED");
    }

    @Test
    @DisplayName("An activated course is projected as ACTIVE")
    void activatedCourseIsProjectedAsActive() {
        listener.onCourseEvent(event("COURSE_COHORT_ACTIVATED", course()), acknowledgment);

        verify(writer).applyCourseState(any(), eq(COHORT), eq(Organizations.ORG_A), eq(CourseStatus.ACTIVE), eq(AT),
                nullable(String.class));
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("A visible name on the event is stored with the projection")
    void storesTheDisplayNameWhenTheEventCarriesOne() {
        listener.onCourseEvent(event("COURSE_COHORT_ACTIVATED",
                "{\"course_cohort_id\":\"" + COHORT + "\",\"display_name\":\"Algoritmos\"}"), acknowledgment);

        verify(writer).applyCourseState(any(), eq(COHORT), eq(Organizations.ORG_A), eq(CourseStatus.ACTIVE), eq(AT), eq("Algoritmos"));
    }

    @Test
    @DisplayName("An archived course is projected as ARCHIVED")
    void archivedCourseIsProjectedAsArchived() {
        listener.onCourseEvent(event("COURSE_COHORT_ARCHIVED", course()), acknowledgment);

        verify(writer).applyCourseState(any(), eq(COHORT), eq(Organizations.ORG_A), eq(CourseStatus.ARCHIVED), eq(AT),
                nullable(String.class));
    }

    @Test
    @DisplayName("A generic state change is normalized through the canonical states")
    void genericStateChangeIsNormalized() {
        listener.onCourseEvent(event("COURSE_COHORT_STATUS_CHANGED",
                "{\"course_cohort_id\":\"" + COHORT + "\",\"status\":\"ACTIVO\"}"), acknowledgment);

        verify(writer).applyCourseState(any(), eq(COHORT), eq(Organizations.ORG_A), eq(CourseStatus.ACTIVE), eq(AT),
                nullable(String.class));
    }

    @Test
    void disabled_and_deactivated_events_are_projected_as_disabled() {
        listener.onCourseEvent(event("COURSE_COHORT_DISABLED", course()), acknowledgment);
        listener.onCourseEvent(event("COURSE_COHORT_DEACTIVATED", course()), acknowledgment);

        verify(writer, org.mockito.Mockito.times(2)).applyCourseState(any(), eq(COHORT), eq(Organizations.ORG_A),
                eq(CourseStatus.DISABLED), eq(AT), nullable(String.class));
    }

    @Test
    void course_id_fallback_and_missing_timestamp_are_accepted() {
        String raw = event("COURSE_COHORT_ACTIVATED", "{\"course_id\":\"" + COHORT + "\"}")
                .replace(",\"timestamp\":\"2026-03-08T04:00:00Z\"", "");

        listener.onCourseEvent(raw, acknowledgment);

        verify(writer).applyCourseState(any(), eq(COHORT), eq(Organizations.ORG_A), eq(CourseStatus.ACTIVE), any(),
                nullable(String.class));
    }

    @Test
    void invalid_timestamp_falls_back_to_now() {
        String raw = event("COURSE_COHORT_ARCHIVED", course())
                .replace("2026-03-08T04:00:00Z", "not-an-instant");

        listener.onCourseEvent(raw, acknowledgment);

        verify(writer).applyCourseState(any(), eq(COHORT), eq(Organizations.ORG_A), eq(CourseStatus.ARCHIVED), any(),
                nullable(String.class));
    }

    @Test
    @DisplayName("A draft cohort from the configured event is projected as DRAFT")
    void draftCohortFromConfiguration() {
        listener.onCourseEvent(event("COURSE_COHORT_CREATED", course()), acknowledgment);

        verify(writer).applyCourseState(any(), eq(COHORT), eq(Organizations.ORG_A), eq(CourseStatus.DRAFT), eq(AT),
                nullable(String.class));
    }

    @Test
    @DisplayName("An enrollment projects an active student membership")
    void enrollmentProjectsAnActiveStudent() {
        listener.onCourseEvent(event("STUDENT_ENROLLED", "{\"course_cohort_id\":\"" + COHORT
                + "\",\"student_id\":\"" + USER + "\"}"), acknowledgment);

        verify(writer).applyMembership(any(), eq(COHORT), eq(Organizations.ORG_A), eq(USER), eq(ParticipantRole.STUDENT), eq(true), eq(AT));
    }

    @Test
    @DisplayName("A leave closes the student membership")
    void leaveClosesTheMembership() {
        listener.onCourseEvent(event("STUDENT_UNENROLLED", "{\"course_cohort_id\":\"" + COHORT
                + "\",\"student_id\":\"" + USER + "\"}"), acknowledgment);

        verify(writer).applyMembership(any(), eq(COHORT), eq(Organizations.ORG_A), eq(USER), eq(ParticipantRole.STUDENT), eq(false), eq(AT));
    }

    @Test
    void alternate_student_leave_names_close_the_membership() {
        String body = "{\"course_cohort_id\":\"" + COHORT + "\",\"user_id\":\"" + USER + "\"}";

        listener.onCourseEvent(event("STUDENT_DROPPED", body), acknowledgment);
        listener.onCourseEvent(event("STUDENT_DISENROLLED", body), acknowledgment);

        verify(writer, org.mockito.Mockito.times(2)).applyMembership(any(), eq(COHORT), eq(Organizations.ORG_A), eq(USER),
                eq(ParticipantRole.STUDENT), eq(false), eq(AT));
    }

    @Test
    @DisplayName("A professor assignment projects an active professor membership")
    void professorAssignmentProjectsAnActiveProfessor() {
        listener.onCourseEvent(event("PROFESSOR_ASSIGNED", "{\"course_cohort_id\":\"" + COHORT
                + "\",\"professor_id\":\"" + USER + "\",\"role\":\"PROFESSOR\"}"), acknowledgment);

        verify(writer).applyMembership(any(), eq(COHORT), eq(Organizations.ORG_A), eq(USER), eq(ParticipantRole.PROFESSOR), eq(true), eq(AT));
    }

    @Test
    @DisplayName("A read-only professor assignment also projects an active professor membership")
    void readOnlyProfessorAssignmentProjectsAnActiveProfessor() {
        listener.onCourseEvent(event("PROFESSOR_ASSIGNED", "{\"course_cohort_id\":\"" + COHORT
                + "\",\"professor_id\":\"" + USER + "\",\"role\":\"PROFESSOR_READ_ONLY\"}"), acknowledgment);

        verify(writer).applyMembership(any(), eq(COHORT), eq(Organizations.ORG_A), eq(USER), eq(ParticipantRole.PROFESSOR), eq(true), eq(AT));
    }

    @Test
    void professor_assignment_without_role_and_unassignment_are_projected() {
        String body = "{\"course_cohort_id\":\"" + COHORT + "\",\"user_id\":\"" + USER + "\"}";

        listener.onCourseEvent(event("PROFESSOR_ASSIGNED", body), acknowledgment);
        listener.onCourseEvent(event("PROFESSOR_UNASSIGNED", body), acknowledgment);
        listener.onCourseEvent(event("PROFESSOR_REMOVED", body), acknowledgment);

        verify(writer).applyMembership(any(), eq(COHORT), eq(Organizations.ORG_A), eq(USER), eq(ParticipantRole.PROFESSOR), eq(true), eq(AT));
        verify(writer, org.mockito.Mockito.times(2)).applyMembership(any(), eq(COHORT), eq(Organizations.ORG_A), eq(USER),
                eq(ParticipantRole.PROFESSOR), eq(false), eq(AT));
    }

    @Test
    @DisplayName("An assignment that is not the titular is ignored")
    void nonTitularAssignmentIsIgnored() {
        listener.onCourseEvent(event("PROFESSOR_ASSIGNED", "{\"course_cohort_id\":\"" + COHORT
                + "\",\"professor_id\":\"" + USER + "\",\"role\":\"GESTOR\"}"), acknowledgment);

        verify(writer, never()).applyMembership(any(), any(), any(), any(), any(), eq(true), any());
    }

    @Test
    @DisplayName("An event type with nothing to project is acknowledged and ignored")
    void unknownEventTypeIsIgnored() {
        listener.onCourseEvent(event("SOMETHING_ELSE", course()), acknowledgment);

        verify(writer, never()).applyCourseState(any(), any(), any(), any(), any(), any());
        verify(writer, never()).applyMembership(any(), any(), any(), any(), any(), eq(true), any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("An unsupported envelope version is acknowledged and ignored")
    void unsupportedVersionIsIgnored() {
        final String v2 = event("COURSE_COHORT_ACTIVATED", course())
                .replace("\"event_version\":1", "\"event_version\":2");

        listener.onCourseEvent(v2, acknowledgment);

        verify(writer, never()).applyCourseState(any(), any(), any(), any(), any(), any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("A malformed payload is rejected so it reaches the dead letter topic")
    void malformedPayloadIsRejected() {
        assertThrows(CorruptCourseEventException.class,
                () -> listener.onCourseEvent("not json at all", acknowledgment));

        verify(acknowledgment, never()).acknowledge();
    }

    @Test
    @DisplayName("An event without a course is rejected")
    void missingCourseIsRejected() {
        assertThrows(CorruptCourseEventException.class,
                () -> listener.onCourseEvent(event("COURSE_COHORT_ACTIVATED", "{}"), acknowledgment));
    }

    @Test
    @DisplayName("A membership event without a user is rejected")
    void missingUserIsRejected() {
        assertThrows(CorruptCourseEventException.class,
                () -> listener.onCourseEvent(event("STUDENT_ENROLLED", course()), acknowledgment));
    }

    @Test
    void missing_event_type_status_or_event_id_is_rejected() {
        assertThrows(CorruptCourseEventException.class,
                () -> listener.onCourseEvent(event("", course()), acknowledgment));
        assertThrows(CorruptCourseEventException.class,
                () -> listener.onCourseEvent(event("COURSE_COHORT_STATUS_CHANGED", course()), acknowledgment));
        assertThrows(CorruptCourseEventException.class,
                () -> listener.onCourseEvent(event("COURSE_COHORT_ACTIVATED", course())
                        .replaceFirst("[0-9a-f-]{36}", "not-a-uuid"), acknowledgment));
        verifyNoInteractions(writer);
    }

    @Test
    @DisplayName("Archiving does not start a retention clock")
    void archivingDoesNotStartRetention() {
        final com.utn.socialnotifications.chat.retention.service.RetentionStartService retentionService =
                org.mockito.Mockito.mock(com.utn.socialnotifications.chat.retention.service.RetentionStartService.class);
        final ObjectMapper mapper = JsonMapper.builder()
                .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
                .addModule(new JavaTimeModule())
                .build();
        final CourseLifecycleEventListener listenerWithRetention =
                new CourseLifecycleEventListener(writer, mapper, "COURSE_COHORT_CREATED", retentionService);

        final UUID eventId = UUID.randomUUID();
        final String raw = "{\"event_id\":\"" + eventId + "\",\"event_type\":\"COURSE_COHORT_ARCHIVED\","
                + "\"event_version\":1,\"timestamp\":\"2026-03-08T04:00:00Z\","
                + "\"organization_id\":\"" + Organizations.ORG_A + "\","
                + "\"producer\":\"tema-02-cursos\",\"payload\":" + course() + "}";

        listenerWithRetention.onCourseEvent(raw, acknowledgment);

        verifyNoInteractions(retentionService);
    }

    @Test
    @DisplayName("Status changed to ARCHIVED does not start a retention clock")
    void statusChangedToArchivedDoesNotStartRetention() {
        final com.utn.socialnotifications.chat.retention.service.RetentionStartService retentionService =
                org.mockito.Mockito.mock(com.utn.socialnotifications.chat.retention.service.RetentionStartService.class);
        final ObjectMapper mapper = JsonMapper.builder()
                .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
                .addModule(new JavaTimeModule())
                .build();
        final CourseLifecycleEventListener listenerWithRetention =
                new CourseLifecycleEventListener(writer, mapper, "COURSE_COHORT_CREATED", retentionService);

        final UUID eventId = UUID.randomUUID();
        final String raw = "{\"event_id\":\"" + eventId + "\",\"event_type\":\"COURSE_COHORT_STATUS_CHANGED\","
                + "\"event_version\":1,\"timestamp\":\"2026-03-08T04:00:00Z\","
                + "\"organization_id\":\"" + Organizations.ORG_A + "\","
                + "\"producer\":\"tema-02-cursos\",\"payload\":{\"course_cohort_id\":\"" + COHORT + "\",\"status\":\"ARCHIVED\"}}";

        listenerWithRetention.onCourseEvent(raw, acknowledgment);

        verifyNoInteractions(retentionService);
    }

    @Test
    @DisplayName("Non-archive event does not trigger retention start service")
    void nonArchiveEventDoesNotTriggerRetentionStartService() {
        final com.utn.socialnotifications.chat.retention.service.RetentionStartService retentionService =
                org.mockito.Mockito.mock(com.utn.socialnotifications.chat.retention.service.RetentionStartService.class);
        final ObjectMapper mapper = JsonMapper.builder()
                .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
                .addModule(new JavaTimeModule())
                .build();
        final CourseLifecycleEventListener listenerWithRetention =
                new CourseLifecycleEventListener(writer, mapper, "COURSE_COHORT_CREATED", retentionService);

        listenerWithRetention.onCourseEvent(event("COURSE_COHORT_ACTIVATED", course()), acknowledgment);

        verifyNoInteractions(retentionService);
    }

    @Test
    @DisplayName("The event organization reaches the projection")
    void theEnvelopeOrganizationIsProjected() {
        listener.onCourseEvent(event("COURSE_COHORT_ACTIVATED", course())
                .replace(Organizations.ORG_A.toString(), Organizations.ORG_B.toString()),
                acknowledgment);

        verify(writer).applyCourseState(any(), eq(COHORT), eq(Organizations.ORG_B), eq(CourseStatus.ACTIVE),
                eq(AT), nullable(String.class));
    }

    @Test
    @DisplayName("Events without organization enter retry and dead-letter handling")
    void anEventWithoutOrganizationIsRejected() {
        assertThrows(MissingEventOrganizationException.class,
                () -> listener.onCourseEvent(eventWithoutOrganization("COURSE_COHORT_ACTIVATED", course()),
                        acknowledgment));

        verifyNoInteractions(writer);
        verify(acknowledgment, never()).acknowledge();
    }

    private static String course() {
        return "{\"course_cohort_id\":\"" + COHORT + "\"}";
    }

    private static String event(final String eventType, final String payload) {
        return "{\"event_id\":\"" + UUID.randomUUID() + "\",\"event_type\":\"" + eventType
                + "\",\"event_version\":1,\"timestamp\":\"2026-03-08T04:00:00Z\","
                + "\"organization_id\":\"" + Organizations.ORG_A + "\","
                + "\"producer\":\"tema-02-cursos\",\"payload\":" + payload + "}";
    }

    private static String eventWithoutOrganization(final String eventType, final String payload) {
        return event(eventType, payload).replace("\"organization_id\":\"" + Organizations.ORG_A + "\",", "");
    }

    @Test
    @DisplayName("Projects parent course ID and cohort name when both are present in payload")
    void projectsParentCourseAndCohortNameWhenPresent() {
        final UUID parentId = UUID.randomUUID();
        final String rawPayload = "{\"course_cohort_id\":\"" + COHORT + "\",\"course_id\":\"" + parentId
                + "\",\"display_name\":\"Programacion\",\"cohort_name\":\"Grupo 1\"}";

        listener.onCourseEvent(event("COURSE_COHORT_ACTIVATED", rawPayload), acknowledgment);

        verify(writer).applyCourseState(any(), eq(COHORT), eq(Organizations.ORG_A), eq(CourseStatus.ACTIVE), eq(AT),
                eq("Programacion"), eq(parentId), eq("Grupo 1"));
    }

    @Test
    @DisplayName("Projects base course ID as parent course when course_cohort_id is present")
    void projectsBaseCourseAsParentWhenCourseCohortIdIsPresent() {
        final UUID baseId = UUID.randomUUID();
        final String rawPayload = "{\"course_cohort_id\":\"" + COHORT + "\",\"base_course_id\":\"" + baseId
                + "\",\"commission_name\":\"Comision 2K1\"}";

        listener.onCourseEvent(event("COURSE_COHORT_ACTIVATED", rawPayload), acknowledgment);

        verify(writer).applyCourseState(any(), eq(COHORT), eq(Organizations.ORG_A), eq(CourseStatus.ACTIVE), eq(AT),
                nullable(String.class), eq(baseId), eq("Comision 2K1"));
    }
}