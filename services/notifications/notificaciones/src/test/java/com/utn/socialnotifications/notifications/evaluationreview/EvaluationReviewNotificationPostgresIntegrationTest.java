package com.utn.socialnotifications.notifications.evaluationreview;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.notifications.evaluationreview.listener.EvaluationReviewNotificationListener;
import com.utn.socialnotifications.support.PostgresIntegrationTest;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.support.Acknowledgment;

/**
 * Aviso agrupado de notas de la IA en revisión (V141) sobre PostgreSQL con todas las migraciones.
 *
 * <p>Invoca el listener real con el JSON del sobre y su ACK; no levanta Kafka.</p>
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals", "PMD.TooManyMethods"})
class EvaluationReviewNotificationPostgresIntegrationTest extends PostgresIntegrationTest {

    private static final String TYPE = "EVALUATION_REVIEW_PENDING";

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private EvaluationReviewNotificationListener listener;

    private final UUID organizationId = UUID.randomUUID();
    private final UUID teacher = UUID.randomUUID();
    private final UUID course = UUID.randomUUID();
    private final UUID challenge = UUID.randomUUID();

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM user_notifications WHERE user_id = ?", teacher);
        jdbc.update("DELETE FROM evaluation_review_pending WHERE organization_id = ?", organizationId);
        jdbc.update("DELETE FROM evaluation_review_processed_event");
        jdbc.update("DELETE FROM course_ia_calibration WHERE organization_id = ?", organizationId);
    }

    @Test
    void severalAttemptsOfTheSameChallengeShareOneUnreadNoticeThatCountsThem() throws Exception {
        projectCourse();

        deliver("SCORE_UNDER_REVIEW", UUID.randomUUID(), challenge);
        deliver("SCORE_UNDER_REVIEW", UUID.randomUUID(), challenge);
        deliver("SCORE_UNDER_REVIEW", UUID.randomUUID(), challenge);

        List<Map<String, Object>> rows = notices();
        assertEquals(1, rows.size());
        assertEquals("Tenés 3 notas de la IA para revisar en un desafío del curso.", rows.get(0).get("body"));
        assertEquals(challenge.toString(), rows.get(0).get("reference_key"));
        assertEquals("/courses/" + course + "/review-queue?challengeId=" + challenge,
                rows.get(0).get("target_url"));
        assertEquals("COURSES", categoryOf());
        assertEquals(3, pendingCount());
    }

    @Test
    void differentChallengesGetTheirOwnNotice() throws Exception {
        projectCourse();

        deliver("SCORE_UNDER_REVIEW", UUID.randomUUID(), challenge);
        deliver("SCORE_UNDER_REVIEW", UUID.randomUUID(), UUID.randomUUID());

        assertEquals(2, notices().size());
    }

    @Test
    void scoreCalculatedLowersTheCountAndTheLastOneMarksTheNoticeRead() throws Exception {
        projectCourse();
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        deliver("SCORE_UNDER_REVIEW", first, challenge);
        deliver("SCORE_UNDER_REVIEW", second, challenge);

        deliver("SCORE_CALCULATED", first, challenge);

        List<Map<String, Object>> afterFirst = notices();
        assertEquals("Tenés 1 nota de la IA para revisar en un desafío del curso.", afterFirst.get(0).get("body"));
        assertEquals(false, afterFirst.get(0).get("is_read"));

        deliver("SCORE_CALCULATED", second, challenge);

        List<Map<String, Object>> afterLast = notices();
        assertEquals(1, afterLast.size());
        assertEquals(true, afterLast.get(0).get("is_read"));
        assertEquals(0, pendingCount());
    }

    @Test
    void anUnderReviewAfterTheNoticeWasReadCreatesANewUnreadNotice() throws Exception {
        projectCourse();
        deliver("SCORE_UNDER_REVIEW", UUID.randomUUID(), challenge);
        jdbc.update("UPDATE user_notifications SET is_read = true WHERE user_id = ?", teacher);

        deliver("SCORE_UNDER_REVIEW", UUID.randomUUID(), challenge);

        assertEquals(2, notices().size());
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM user_notifications WHERE user_id = ? AND is_read = false",
                Integer.class, teacher));
    }

    @Test
    void scoreCalculatedOfAnAttemptNeverRegisteredChangesNothing() throws Exception {
        projectCourse();
        deliver("SCORE_UNDER_REVIEW", UUID.randomUUID(), challenge);

        deliver("SCORE_CALCULATED", UUID.randomUUID(), challenge);

        assertEquals(1, notices().size());
        assertEquals(1, pendingCount());
    }

    @Test
    void redeliveryOfTheSameEventAndOfTheSameAttemptCountsOnce() throws Exception {
        projectCourse();
        UUID attempt = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();

        deliver(eventId, "SCORE_UNDER_REVIEW", attempt, challenge);
        deliver(eventId, "SCORE_UNDER_REVIEW", attempt, challenge);
        deliver(UUID.randomUUID(), "SCORE_UNDER_REVIEW", attempt, challenge);

        assertEquals(1, pendingCount());
        assertEquals("Tenés 1 nota de la IA para revisar en un desafío del curso.", notices().get(0).get("body"));
    }

    @Test
    void courseWithoutTitularDoesNotNoticeNorRegister() throws Exception {
        deliver("SCORE_UNDER_REVIEW", UUID.randomUUID(), challenge);

        assertEquals(0, notices().size());
        assertEquals(0, pendingCount());
    }

    @Test
    void theUniqueIndexRejectsASecondUnreadNoticeOfTheSameGroup() throws Exception {
        projectCourse();
        deliver("SCORE_UNDER_REVIEW", UUID.randomUUID(), challenge);

        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
                "INSERT INTO user_notifications (id, user_id, organization_id, title, body, is_read, created_at, "
                        + "notification_type, reference_key, archived) "
                        + "VALUES (?, ?, ?, 't', 'b', false, now(), ?, ?, false)",
                UUID.randomUUID(), teacher, organizationId, TYPE, challenge.toString()));
    }

    @Test
    void concurrentEventsOfTheSameGroupProduceOneNoticeWithTheRightCount() throws Exception {
        projectCourse();
        int attempts = 8;
        ExecutorService pool = Executors.newFixedThreadPool(attempts);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<?>> futures = new java.util.ArrayList<>();
            for (int i = 0; i < attempts; i++) {
                UUID attempt = UUID.randomUUID();
                futures.add(pool.submit(() -> {
                    start.await();
                    deliver("SCORE_UNDER_REVIEW", attempt, challenge);
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> future : futures) {
                future.get(60, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }

        List<Map<String, Object>> rows = notices();
        assertEquals(1, rows.size());
        assertEquals("Tenés 8 notas de la IA para revisar en un desafío del curso.", rows.get(0).get("body"));
        assertEquals(attempts, pendingCount());
    }

    private void deliver(final String eventType, final UUID attempt, final UUID challengeId) throws Exception {
        deliver(UUID.randomUUID(), eventType, attempt, challengeId);
    }

    private void deliver(final UUID eventId, final String eventType, final UUID attempt, final UUID challengeId)
            throws Exception {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("attempt_id", attempt.toString());
        payload.put("course_cohort_id", course.toString());
        payload.put("learner_id", UUID.randomUUID().toString());
        payload.put("challenge_id", challengeId.toString());
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("event_id", eventId.toString());
        envelope.put("event_type", eventType);
        envelope.put("event_version", 1);
        envelope.put("producer", "tema-07-llm-service");
        envelope.put("organization_id", organizationId.toString());
        envelope.put("payload", payload);
        Acknowledgment acknowledgment = mock(Acknowledgment.class);

        listener.onLlmEvent(objectMapper.writeValueAsString(envelope), acknowledgment);

        verify(acknowledgment).acknowledge();
    }

    private void projectCourse() {
        jdbc.update("INSERT INTO course_ia_calibration (course_id, organization_id, status, course_status, "
                        + "titular_docente_id, updated_at) VALUES (?, ?, 'NO_CALIBRADA', 'ACTIVE', ?, now())",
                course, organizationId, teacher);
    }

    private List<Map<String, Object>> notices() {
        return jdbc.queryForList("SELECT body, reference_key, target_url, is_read FROM user_notifications "
                + "WHERE user_id = ? AND notification_type = ? ORDER BY created_at", teacher, TYPE);
    }

    private int pendingCount() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM evaluation_review_pending WHERE organization_id = ?",
                Integer.class, organizationId);
    }

    private String categoryOf() {
        return jdbc.queryForObject("SELECT c.category_code FROM user_notifications n "
                + "JOIN notification_type_category c ON c.notification_type = n.notification_type "
                + "WHERE n.user_id = ? LIMIT 1", String.class, teacher);
    }
}
