package com.utn.socialnotifications.notifications.calibration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.notifications.calibration.listener.CalibrationOutcomeNotificationListener;
import com.utn.socialnotifications.support.PostgresIntegrationTest;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.support.Acknowledgment;

/**
 * Avisos al docente por resultados de calibración (V140) sobre PostgreSQL con todas las migraciones.
 *
 * <p>Invoca el listener real con el JSON del sobre y su ACK; no levanta Kafka. Así se ejercitan la
 * lectura del sobre, el filtro por tipo y alcance, el servicio, la proyección de cursos y la tabla de
 * idempotencia propia.</p>
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals", "PMD.TooManyMethods"})
class CalibrationOutcomeNotificationPostgresIntegrationTest extends PostgresIntegrationTest {

    private static final String PRODUCER = "tema-07-llm-service";
    private static final String TITLE_APPROVED = "Calibración aprobada";

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private CalibrationOutcomeNotificationListener listener;

    private final UUID organizationId = UUID.randomUUID();
    private final UUID titular = UUID.randomUUID();
    private final UUID course = UUID.randomUUID();
    private final UUID courseWithoutTitular = UUID.randomUUID();
    private final UUID courseNotProjected = UUID.randomUUID();
    private final UUID challengeTeacher = UUID.randomUUID();
    private List<String> teachersOfChallenges = List.of();

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM user_notifications WHERE user_id IN (?, ?)", titular, challengeTeacher);
        // La tabla de idempotencia es exclusiva de este consumidor: se vacía entera entre tests.
        jdbc.update("DELETE FROM calibration_outcome_processed_event");
        jdbc.update("DELETE FROM course_ia_calibration WHERE organization_id = ?", organizationId);
    }

    @Test
    void approvedCalibrationNotifiesTheTitularOnceInCoursesCategory() throws Exception {
        projectCourse(course, titular);
        UUID eventId = UUID.randomUUID();

        deliver(eventId, "CALIBRATION_APPROVED", course, null);

        List<Map<String, Object>> rows = notificationsFor(titular);
        assertEquals(1, rows.size());
        assertEquals("CALIBRATION_APPROVED", rows.get(0).get("notification_type"));
        assertEquals(TITLE_APPROVED, rows.get(0).get("title"));
        assertEquals(organizationId, rows.get(0).get("organization_id"));
        assertEquals("COURSES", categoryOf(titular));
    }

    @Test
    void driftDetectedNotifiesTheTitularOnceInCoursesCategory() throws Exception {
        projectCourse(course, titular);
        UUID eventId = UUID.randomUUID();

        deliver(eventId, "CALIBRATION_DRIFT_DETECTED", course, null);
        deliver(eventId, "CALIBRATION_DRIFT_DETECTED", course, null);

        List<Map<String, Object>> rows = notificationsFor(titular);
        assertEquals(1, rows.size());
        assertEquals("CALIBRATION_DRIFT_DETECTED", rows.get(0).get("notification_type"));
        assertEquals("Conviene recalibrar el evaluador de IA", rows.get(0).get("title"));
        assertEquals("COURSES", categoryOf(titular));
    }

    @Test
    void teamChangedNotifiesTheTitularOnceInCoursesCategoryAndMentionsTheChallenges() throws Exception {
        projectCourse(course, titular);
        UUID eventId = UUID.randomUUID();

        deliver(eventId, "CALIBRATION_TEAM_CHANGED", course, null);
        deliver(eventId, "CALIBRATION_TEAM_CHANGED", course, null);

        List<Map<String, Object>> rows = notificationsFor(titular);
        assertEquals(1, rows.size());
        assertEquals("CALIBRATION_TEAM_CHANGED", rows.get(0).get("notification_type"));
        assertEquals("Cambió el equipo de evaluación: conviene recalibrar", rows.get(0).get("title"));
        assertEquals("COURSES", categoryOf(titular));
        String body = jdbc.queryForObject(
                "SELECT body FROM user_notifications WHERE user_id = ?", String.class, titular);
        assertTrue(body.endsWith("Esto alcanza a 1 desafío del curso que tiene su propia calibración."));
    }

    @Test
    void teamChangedAlsoNotifiesTheTeachersOfTheAffectedChallengesOnceEach() throws Exception {
        projectCourse(course, titular);
        UUID eventId = UUID.randomUUID();
        teachersOfChallenges = List.of(challengeTeacher.toString(), titular.toString());

        deliver(eventId, "CALIBRATION_TEAM_CHANGED", course, null);
        deliver(eventId, "CALIBRATION_TEAM_CHANGED", course, null);

        assertEquals(1, notificationsFor(titular).size(), "el titular que también calibró no recibe dos avisos");
        List<Map<String, Object>> teacherRows = notificationsFor(challengeTeacher);
        assertEquals(1, teacherRows.size());
        assertEquals("CALIBRATION_TEAM_CHANGED", teacherRows.get(0).get("notification_type"));
        assertEquals(organizationId, teacherRows.get(0).get("organization_id"));
        assertEquals("COURSES", categoryOf(challengeTeacher));
    }

    @Test
    void redeliveryOfTheSameEventDoesNotDuplicateTheNotice() throws Exception {
        projectCourse(course, titular);
        UUID eventId = UUID.randomUUID();

        deliver(eventId, "CALIBRATION_APPROVED", course, null);
        deliver(eventId, "CALIBRATION_APPROVED", course, null);

        assertEquals(1, notificationsFor(titular).size());
    }

    @Test
    void platformScopedActivationDoesNotNotify() throws Exception {
        projectCourse(course, titular);

        deliver(UUID.randomUUID(), "CALIBRATION_ACTIVATED", course, "PLATFORM");

        assertEquals(0, notificationsFor(titular).size());
    }

    @Test
    void courseScopedActivationNotifiesTheTitular() throws Exception {
        projectCourse(course, titular);

        deliver(UUID.randomUUID(), "CALIBRATION_ACTIVATED", course, "COURSE");

        List<Map<String, Object>> rows = notificationsFor(titular);
        assertEquals(1, rows.size());
        assertEquals("CALIBRATION_ACTIVATED", rows.get(0).get("notification_type"));
        assertEquals("COURSES", categoryOf(titular));
    }

    @Test
    void courseNotProjectedDoesNotBreakNorNotify() throws Exception {
        UUID eventId = UUID.randomUUID();

        deliver(eventId, "CALIBRATION_OUT_OF_TOLERANCE", courseNotProjected, null);

        assertEquals(0, notificationsFor(titular).size());
        assertEquals(0, markedCount(eventId));
    }

    @Test
    void projectedCourseWithoutTitularDoesNotBreakNorNotify() throws Exception {
        projectCourse(courseWithoutTitular, null);
        UUID eventId = UUID.randomUUID();

        deliver(eventId, "CALIBRATION_RUN_FAILED", courseWithoutTitular, null);

        assertEquals(0, notificationsFor(titular).size());
        // Sin titular el evento no se marca: una entrega posterior todavía puede avisar.
        assertEquals(0, markedCount(eventId));
    }

    @Test
    void sharedProcessedEventsAreNotMarkedByThisConsumer() throws Exception {
        projectCourse(course, titular);
        UUID eventId = UUID.randomUUID();

        deliver(eventId, "CALIBRATION_APPROVED", course, null);

        assertEquals(1, markedCount(eventId));
        assertEquals(0, sharedProcessedCount(eventId));
    }

    /**
     * Entrega un sobre de llm.events al listener real y verifica que el mensaje quedó confirmado.
     */
    private void deliver(final UUID eventId, final String eventType, final UUID courseId, final String scope)
            throws Exception {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("course_id", courseId.toString());
        if (scope != null) {
            payload.put("scope", scope);
        }
        if ("CALIBRATION_TEAM_CHANGED".equals(eventType)) {
            payload.put("function", "EVALUATOR_B");
            payload.put("challenge_ids", List.of(UUID.randomUUID().toString()));
            if (!teachersOfChallenges.isEmpty()) {
                payload.put("teacher_ids", teachersOfChallenges);
            }
        }
        Map<String, Object> envelope = new LinkedHashMap<>();
        // La app usa SNAKE_CASE (spring.jackson.property-naming-strategy): el sobre llega con estas claves.
        envelope.put("event_id", eventId.toString());
        envelope.put("event_type", eventType);
        envelope.put("event_version", 1);
        envelope.put("producer", PRODUCER);
        envelope.put("organization_id", organizationId.toString());
        envelope.put("payload", payload);
        Acknowledgment acknowledgment = mock(Acknowledgment.class);

        listener.onLlmEvent(objectMapper.writeValueAsString(envelope), acknowledgment);

        verify(acknowledgment).acknowledge();
    }

    private void projectCourse(final UUID courseId, final UUID titularId) {
        jdbc.update("INSERT INTO course_ia_calibration (course_id, organization_id, status, course_status, "
                        + "titular_docente_id, updated_at) VALUES (?, ?, 'NO_CALIBRADA', 'ACTIVE', ?, now())",
                courseId, organizationId, titularId);
    }

    private List<Map<String, Object>> notificationsFor(final UUID userId) {
        return jdbc.queryForList(
                "SELECT notification_type, title, organization_id FROM user_notifications WHERE user_id = ?",
                userId);
    }

    private String categoryOf(final UUID userId) {
        return jdbc.queryForObject(
                "SELECT c.category_code FROM user_notifications n "
                        + "JOIN notification_type_category c ON c.notification_type = n.notification_type "
                        + "WHERE n.user_id = ? LIMIT 1",
                String.class, userId);
    }

    private int markedCount(final UUID eventId) {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM calibration_outcome_processed_event WHERE event_id = ?",
                Integer.class, eventId);
    }

    private int sharedProcessedCount(final UUID eventId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM processed_events WHERE event_id = ?",
                Integer.class, eventId);
    }
}
