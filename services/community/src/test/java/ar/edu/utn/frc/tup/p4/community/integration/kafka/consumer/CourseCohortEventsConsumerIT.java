package ar.edu.utn.frc.tup.p4.community.integration.kafka.consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.integration.courses.CourseClient;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.envelope.Envelope;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.support.AbstractKafkaIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

class CourseCohortEventsConsumerIT extends AbstractKafkaIntegrationTest {

    private static final String COURSES_PRODUCER = "tema-02-cursos-matricula";
    private static final String ACTIVATED = "COURSE_COHORT_ACTIVATED";
    private static final int EVENT_VERSION = 1;
    private static final UUID COHORT_ID = UUID.fromString("7d2c5e1a-9b2c-4c8d-a1e2-3f4b5c6d7e8f");
    private static final UUID COURSE_BASE_ID = UUID.fromString("1a2b3c4d-6666-4e5f-8a9b-000000000050");
    private static final long AWAIT_MS = 15_000L;
    private static final long SETTLE_MS = 1_500L;

    @MockitoBean
    private CourseClient courseClient;

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @BeforeEach
    void stubCourseCohort() {
        reset(courseClient);
        when(courseClient.getCohort(any(), any())).thenReturn(new CourseClient.CourseCohort(
                COURSE_BASE_ID, "TDD", "ACTIVE"));
    }

    @Test
    @DisplayName("El evento crea la comunidad y repetir el mismo event_id no la duplica")
    void createsCommunityOncePerEventId() throws Exception {
        final String eventId = UUID.randomUUID().toString();

        publish(eventId, COHORT_ID);
        publish(eventId, COHORT_ID);

        awaitCommunityCount(COHORT_ID);
        settle();

        assertThat(communityCount(COHORT_ID)).isEqualTo(1);
        assertThat(processedEventCount(UUID.fromString(eventId))).isEqualTo(1);
    }

    @Test
    @DisplayName("Dos eventos distintos de la misma cohorte dejan una comunidad; tpi-course se consulta para validar cada evento")
    void createsSingleCommunityForRepeatedCohort() throws Exception {
        final String firstEventId = UUID.randomUUID().toString();
        final String secondEventId = UUID.randomUUID().toString();

        publish(firstEventId, COHORT_ID);
        awaitCommunityCount(COHORT_ID);

        publish(secondEventId, COHORT_ID);
        settle();

        assertThat(processedEventCount(UUID.fromString(firstEventId))).isEqualTo(1);
        assertThat(processedEventCount(UUID.fromString(secondEventId))).isEqualTo(1);
        assertThat(communityCount(COHORT_ID)).isEqualTo(1);
        // One lookup per event to validate its organization, plus one to provision the community.
        verify(courseClient, times(3)).getCohort(eq(COHORT_ID), any());
    }

    @Test
    @DisplayName("COURSE_COHORT_ARCHIVED pasa la comunidad existente a READ_ONLY y guarda archived_at")
    void archivesExistingCommunity() throws Exception {
        final String activationEventId = UUID.randomUUID().toString();
        publish(activationEventId, COHORT_ID);
        awaitCommunityCount(COHORT_ID);

        final String archiveEventId = UUID.randomUUID().toString();
        final String archivedAt = "2026-12-20T03:00:00Z";
        publishArchived(archiveEventId, COHORT_ID, archivedAt);
        awaitCommunityStatus(COHORT_ID, "READ_ONLY");
        settle();

        final Map<String, Object> row = jdbc.queryForMap(
                "SELECT status, archived_at FROM cohort_communities WHERE cohort_id = ?", COHORT_ID);
        assertThat(row).containsEntry("status", "READ_ONLY");
        assertThat(row.get("archived_at")).isNotNull();
        assertThat(processedEventCount(UUID.fromString(archiveEventId))).isEqualTo(1);

        publishArchived(archiveEventId, COHORT_ID, archivedAt);
        settle();
        assertThat(processedEventCount(UUID.fromString(archiveEventId))).isEqualTo(1);
    }

    @Test
    @DisplayName("COURSE_COHORT_ARCHIVED provisiona en READ_ONLY una comunidad que todavia no existia")
    void archivesNonExistentCommunityByProvisioningItAsReadOnly() throws Exception {
        final UUID newCohortId = UUID.randomUUID();
        when(courseClient.getCohort(eq(newCohortId), any())).thenReturn(new CourseClient.CourseCohort(
                COURSE_BASE_ID, "Arquitectura", "ACTIVE"));

        final String archiveEventId = UUID.randomUUID().toString();
        final String archivedAt = "2026-12-20T03:00:00Z";
        publishArchived(archiveEventId, newCohortId, archivedAt);
        awaitCommunityCount(newCohortId);
        awaitCommunityStatus(newCohortId, "READ_ONLY");

        final Map<String, Object> row = jdbc.queryForMap(
                "SELECT status, archived_at FROM cohort_communities WHERE cohort_id = ?", newCohortId);
        assertThat(row).containsEntry("status", "READ_ONLY");
        assertThat(row.get("archived_at")).isNotNull();
    }

    @Test
    @DisplayName("STUDENT_UNENROLLED revoca la asignacion de moderador en la base de datos e invalida la cache")
    void studentUnenrolledRevokesModeratorAndInvalidatesCache() throws Exception {
        final UUID studentId = UUID.randomUUID();
        final UUID assignedById = UUID.randomUUID();

        // Aseguramos que la comunidad exista en DB
        final String activationEventId = UUID.randomUUID().toString();
        publish(activationEventId, COHORT_ID);
        awaitCommunityCount(COHORT_ID);

        // Insertamos asignación activa de moderador
        jdbc.update("""
                INSERT INTO cohort_moderator_assignments (id, cohort_id, student_user_id, assigned_by_user_id, assigned_at)
                VALUES (gen_random_uuid(), ?, ?, ?, now())
                """, COHORT_ID, studentId, assignedById);

        final int activeBefore = count("""
                SELECT count(*) FROM cohort_moderator_assignments
                WHERE cohort_id = ? AND student_user_id = ? AND revoked_at IS NULL
                """, COHORT_ID, studentId);
        assertThat(activeBefore).isEqualTo(1);

        final String eventId = UUID.randomUUID().toString();
        final String unenrolledAt = "2026-10-18T18:00:00Z";
        publishStudentUnenrolled(eventId, COHORT_ID, studentId, unenrolledAt);
        awaitProcessedEvent(UUID.fromString(eventId));
        settle();

        final Map<String, Object> assignment = jdbc.queryForMap("""
                SELECT revoked_at, revocation_reason FROM cohort_moderator_assignments
                WHERE cohort_id = ? AND student_user_id = ?
                """, COHORT_ID, studentId);

        assertThat(assignment.get("revoked_at")).isNotNull();
        assertThat(assignment.get("revocation_reason")).isEqualTo("STUDENT_UNENROLLED");
        verify(courseClient).invalidateMembership(eq(COHORT_ID), eq(studentId), any());
        assertThat(processedEventCount(UUID.fromString(eventId))).isEqualTo(1);
    }

    @Test
    @DisplayName("PROFESSOR_UNASSIGNED invalida la cache de membresia en courseClient")
    void professorUnassignedInvalidatesCache() throws Exception {
        final UUID professorId = UUID.randomUUID();
        final String eventId = UUID.randomUUID().toString();

        publishProfessorUnassigned(eventId, COHORT_ID, professorId);
        awaitProcessedEvent(UUID.fromString(eventId));
        settle();

        verify(courseClient).invalidateMembership(eq(COHORT_ID), eq(professorId), any());
        assertThat(processedEventCount(UUID.fromString(eventId))).isEqualTo(1);
    }

    private void publish(final String eventId, final UUID cohortId) throws Exception {
        final Envelope envelope = new Envelope(
                eventId,
                ACTIVATED,
                EVENT_VERSION,
                OffsetDateTime.now(ZoneOffset.UTC).toString(),
                COURSES_PRODUCER,
                objectMapper.valueToTree(Map.of(
                "course_cohort_id", cohortId.toString(),
                "course_base_id", COURSE_BASE_ID.toString(),
                "institution_id", UUID.randomUUID().toString(),
                "start_date", "2026-08-01",
                "end_date", "2026-12-15")), TestOrganizations.ORGANIZATION_ID);
        kafkaTemplate.send(TOPIC_COURSES, cohortId.toString(),
                objectMapper.writeValueAsString(envelope)).get();
    }

    private void publishArchived(final String eventId, final UUID cohortId, final String archivedAt) throws Exception {
        final Envelope envelope = new Envelope(
                eventId,
                "COURSE_COHORT_ARCHIVED",
                EVENT_VERSION,
                OffsetDateTime.now(ZoneOffset.UTC).toString(),
                COURSES_PRODUCER,
                objectMapper.valueToTree(Map.of(
                        "course_cohort_id", cohortId.toString(),
                        "course_base_id", COURSE_BASE_ID.toString(),
                        "archived_at", archivedAt,
                        "actor_id", UUID.randomUUID().toString())), TestOrganizations.ORGANIZATION_ID);
        kafkaTemplate.send(TOPIC_COURSES, cohortId.toString(),
                objectMapper.writeValueAsString(envelope)).get();
    }

    private void publishStudentUnenrolled(final String eventId,
                                          final UUID cohortId,
                                          final UUID studentId,
                                          final String unenrolledAt) throws Exception {
        final Envelope envelope = new Envelope(
                eventId,
                "STUDENT_UNENROLLED",
                EVENT_VERSION,
                OffsetDateTime.now(ZoneOffset.UTC).toString(),
                COURSES_PRODUCER,
                objectMapper.valueToTree(Map.of(
                        "enrollment_id", UUID.randomUUID().toString(),
                        "course_cohort_id", cohortId.toString(),
                        "student_id", studentId.toString(),
                        "reason", "UNENROLLED",
                        "performed_by_user_id", UUID.randomUUID().toString(),
                        "unenrolled_at", unenrolledAt)), TestOrganizations.ORGANIZATION_ID);
        kafkaTemplate.send(TOPIC_COURSES, cohortId.toString(),
                objectMapper.writeValueAsString(envelope)).get();
    }

    private void publishProfessorUnassigned(final String eventId,
                                            final UUID cohortId,
                                            final UUID professorId) throws Exception {
        final Envelope envelope = new Envelope(
                eventId,
                "PROFESSOR_UNASSIGNED",
                EVENT_VERSION,
                OffsetDateTime.now(ZoneOffset.UTC).toString(),
                COURSES_PRODUCER,
                objectMapper.valueToTree(Map.of(
                        "course_cohort_id", cohortId.toString(),
                        "course_base_id", COURSE_BASE_ID.toString(),
                        "professor_id", professorId.toString(),
                        "unassigned_by_user_id", UUID.randomUUID().toString(),
                        "unassigned_at", "2026-10-18T16:00:00Z")), TestOrganizations.ORGANIZATION_ID);
        kafkaTemplate.send(TOPIC_COURSES, cohortId.toString(),
                objectMapper.writeValueAsString(envelope)).get();
    }

    private void awaitCommunityCount(final UUID cohortId) throws InterruptedException {
        final long deadline = System.currentTimeMillis() + AWAIT_MS;
        while (System.currentTimeMillis() < deadline && communityCount(cohortId) == 0) {
            Thread.sleep(200);
        }
    }

    private void awaitProcessedEvent(final UUID eventId) throws InterruptedException {
        final long deadline = System.currentTimeMillis() + AWAIT_MS;
        while (System.currentTimeMillis() < deadline && processedEventCount(eventId) == 0) {
            Thread.sleep(200);
        }
    }

    private void awaitCommunityStatus(final UUID cohortId, final String expectedStatus) throws InterruptedException {
        final long deadline = System.currentTimeMillis() + AWAIT_MS;
        while (System.currentTimeMillis() < deadline) {
            final java.util.List<String> statuses = jdbc.query(
                    "SELECT status FROM cohort_communities WHERE cohort_id = ?",
                    (rs, rowNum) -> rs.getString("status"),
                    cohortId);
            if (!statuses.isEmpty() && expectedStatus.equals(statuses.get(0))) {
                return;
            }
            Thread.sleep(200);
        }
    }

    private void settle() throws InterruptedException {
        Thread.sleep(SETTLE_MS);
    }

    private int communityCount(final UUID cohortId) {
        return count("SELECT count(*) FROM cohort_communities WHERE cohort_id = ?", cohortId);
    }

    private int processedEventCount(final UUID eventId) {
        return count("SELECT count(*) FROM processed_events WHERE event_id = ?", eventId);
    }

    private int count(final String sql, final Object... args) {
        final Integer total = jdbc.queryForObject(sql, Integer.class, args);
        return total == null ? 0 : total;
    }
}

