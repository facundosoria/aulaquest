package ar.edu.utn.frc.tup.p4.listeners;

import ar.edu.utn.frc.tup.p4.configs.MappersConfig;
import ar.edu.utn.frc.tup.p4.dtos.events.CourseCohortArchivedDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.events.StudentUnenrolledDto;
import ar.edu.utn.frc.tup.p4.exceptions.MalformedEventException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * Unit tests for {@link CoursesEventsKafkaListener} (US-9476 T02,
 * DEC-029 D24).
 */
@ExtendWith(MockitoExtension.class)
@SuppressWarnings("unchecked")
class CoursesEventsKafkaListenerTest {

    private static final String ENVELOPE_TEMPLATE = "{\"event_id\":\"%s\","
            + "\"event_type\":\"%s\",\"event_version\":1,\"timestamp\":\"%s\","
            + "\"producer\":\"%s\",\"payload\":%s}";

    @Mock
    private CoursesEventHandler coursesEventHandler;

    private SagaEventParser sagaEventParser;
    private CoursesEventsKafkaListener listener;

    @BeforeEach
    void setUp() {
        sagaEventParser = new SagaEventParser(new MappersConfig().objectMapper());
        listener = new CoursesEventsKafkaListener(sagaEventParser, coursesEventHandler);
    }

    @Test
    @DisplayName("onMessage: valid COURSE_COHORT_ARCHIVED delegates to handler")
    void onMessage_validCourseCohortArchived_delegatesToHandler() {
        UUID eventId = UUID.fromString("6f1c2b9e-3d4a-4b8e-9f00-1a2b3c4d5e6f");
        UUID cohortId = UUID.fromString("11111111-1111-1111-1111-111111111111");
        UUID organizationId = UUID.fromString("0a0a0a0a-0a0a-4a0a-8a0a-0a0a0a0a0a0a");
        UUID baseId = UUID.fromString("22222222-2222-2222-2222-222222222222");
        String payloadJson = String.format("{\"course_cohort_id\":\"%s\",\"course_base_id\":\"%s\","
                + "\"archived_at\":\"2026-10-17T12:00:00Z\"}", cohortId, baseId);
        String message = String.format(ENVELOPE_TEMPLATE, eventId,
                CoursesEventHandler.EVENT_TYPE_COURSE_COHORT_ARCHIVED,
                "2026-10-17T12:00:00Z", "course-service", payloadJson);

        listener.onMessage(message, organizationId.toString().getBytes(StandardCharsets.UTF_8));

        ArgumentCaptor<EventEnvelope<CourseCohortArchivedDto>> captor =
                ArgumentCaptor.forClass(EventEnvelope.class);
        verify(coursesEventHandler).handle(captor.capture());

        EventEnvelope<CourseCohortArchivedDto> captured = captor.getValue();
        assertThat(captured.eventId()).isEqualTo(eventId);
        assertThat(captured.eventType()).isEqualTo(CoursesEventHandler.EVENT_TYPE_COURSE_COHORT_ARCHIVED);
        assertThat(captured.producer()).isEqualTo("course-service");
        assertThat(captured.organizationId()).isEqualTo(organizationId);
        assertThat(captured.payload().courseCohortId()).isEqualTo(cohortId);
        assertThat(captured.payload().courseBaseId()).isEqualTo(baseId);
        assertThat(captured.payload().archivedAt()).isEqualTo(Instant.parse("2026-10-17T12:00:00Z"));
    }

    @Test
    @DisplayName("onMessage: STUDENT_UNENROLLED as Cursos publishes it, aliases included, reaches its handler")
    void onMessage_studentUnenrolled_delegatesToUnenrollmentHandler() {
        UUID eventId = UUID.fromString("7a1c2b9e-3d4a-4b8e-9f00-1a2b3c4d5e6f");
        UUID enrollmentId = UUID.fromString("33333333-3333-3333-3333-333333333333");
        UUID cohortId = UUID.fromString("11111111-1111-1111-1111-111111111111");
        UUID studentId = UUID.fromString("44444444-4444-4444-4444-444444444444");
        UUID actorId = UUID.fromString("55555555-5555-5555-5555-555555555555");
        String payloadJson = String.format("{\"enrollment_id\":\"%1$s\",\"course_cohort_id\":\"%2$s\","
                + "\"student_id\":\"%3$s\",\"user_id\":\"%3$s\",\"reason\":\"Baja solicitada por el alumno\","
                + "\"performed_by_user_id\":\"%4$s\",\"actor_id\":\"%4$s\","
                + "\"unenrolled_at\":\"2026-10-22T03:00:00Z\"}", enrollmentId, cohortId, studentId, actorId);
        String message = String.format(ENVELOPE_TEMPLATE, eventId,
                CoursesEventHandler.EVENT_TYPE_STUDENT_UNENROLLED,
                "2026-10-22T03:00:01Z", "tema-02-cursos-matricula", payloadJson);

        listener.onMessage(message);

        ArgumentCaptor<EventEnvelope<StudentUnenrolledDto>> captor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(coursesEventHandler).handleStudentUnenrolled(captor.capture());
        verify(coursesEventHandler, never()).handle(any());
        EventEnvelope<StudentUnenrolledDto> captured = captor.getValue();
        assertThat(captured.eventId()).isEqualTo(eventId);
        assertThat(captured.producer()).isEqualTo("tema-02-cursos-matricula");
        assertThat(captured.payload()).isEqualTo(new StudentUnenrolledDto(enrollmentId, cohortId, studentId,
                "Baja solicitada por el alumno", actorId, Instant.parse("2026-10-22T03:00:00Z")));
    }

    @Test
    @DisplayName("onMessage: STUDENT_ENROLLED is not consumed yet")
    void onMessage_studentEnrolled_ignored() {
        String message = String.format(ENVELOPE_TEMPLATE, UUID.randomUUID(), "STUDENT_ENROLLED",
                "2026-10-22T03:00:00Z", "tema-02-cursos-matricula", "{}");

        listener.onMessage(message);

        verifyNoInteractions(coursesEventHandler);
    }

    @Test
    @DisplayName("onMessage: non-whitelisted event is ignored without delegating to handler")
    void onMessage_unhandledEventType_ignored() {
        UUID eventId = UUID.randomUUID();
        String message = String.format(ENVELOPE_TEMPLATE, eventId, "COURSE_COHORT_CREATED",
                "2026-10-17T12:00:00Z", "course-service", "{}");

        listener.onMessage(message);

        verifyNoInteractions(coursesEventHandler);
    }

    @Test
    @DisplayName("onMessage: malformed JSON throws MalformedEventException")
    void onMessage_malformedJson_throwsMalformedEventException() {
        assertThatThrownBy(() -> listener.onMessage("{malformed json"))
                .isInstanceOf(MalformedEventException.class);
        verifyNoInteractions(coursesEventHandler);
    }

    @Test
    @DisplayName("onMessage: missing event_type throws MalformedEventException")
    void onMessage_missingEventType_throwsMalformedEventException() {
        String message = "{\"event_id\":\"6f1c2b9e-3d4a-4b8e-9f00-1a2b3c4d5e6f\","
                + "\"event_version\":1,\"timestamp\":\"2026-10-17T12:00:00Z\","
                + "\"producer\":\"course-service\",\"payload\":{}}";

        assertThatThrownBy(() -> listener.onMessage(message))
                .isInstanceOf(MalformedEventException.class)
                .hasMessageContaining("has no event_type");
        verifyNoInteractions(coursesEventHandler);
    }

    @Test
    @DisplayName("onMessage: envelope missing required header throws MalformedEventException")
    void onMessage_missingHeader_throwsMalformedEventException() {
        String message = "{\"event_type\":\"COURSE_COHORT_ARCHIVED\","
                + "\"event_version\":1,\"producer\":\"course-service\",\"payload\":{}}";

        assertThatThrownBy(() -> listener.onMessage(message))
                .isInstanceOf(MalformedEventException.class);
        verifyNoInteractions(coursesEventHandler);
    }
}
