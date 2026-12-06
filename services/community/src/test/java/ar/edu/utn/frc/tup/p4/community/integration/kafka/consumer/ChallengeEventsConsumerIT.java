package ar.edu.utn.frc.tup.p4.community.integration.kafka.consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.integration.courses.CourseClient;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.envelope.Envelope;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.support.AbstractKafkaIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.time.Instant;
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

// The only override is CourseClient, the same one CourseCohortEventsConsumerIT declares, so both share one context (issue #41).
class ChallengeEventsConsumerIT extends AbstractKafkaIntegrationTest {

    private static final String CHALLENGES_PRODUCER = "tema-03-challenges-service";
    private static final UUID USER_1 = UUID.fromString("3fa85f64-5717-4562-b3fc-2c963f66afa6");
    private static final UUID USER_2 = UUID.fromString("b7d9e2f1-4c6a-4e8b-9d3f-1a2b3c4d5e6f");
    private static final UUID USER_ABORT = UUID.fromString("a1b2c3d4-e5f6-4a7b-8c9d-0e1f2a3b4c5d");
    private static final UUID CHALLENGE_ID = UUID.fromString("e5f6a7b8-8888-4c9d-8e0f-000000000070");
    private static final UUID COHORT_ID = UUID.fromString("7d2c5e1a-9b2c-4c8d-a1e2-3f4b5c6d7e8f");
    private static final Instant CLOSED_AT = Instant.parse("2026-10-21T18:00:00Z");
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
                UUID.randomUUID(), "TDD", "ACTIVE"));
    }

    @Test
    @DisplayName("CHALLENGE_COMPLETED por challenges.events registra en challenge_closures y deduplica por event_id")
    void challengeCompletedInsertsClosureOncePerEventId() throws Exception {
        final String eventId = UUID.randomUUID().toString();

        publish(eventId, "CHALLENGE_COMPLETED", USER_1, CHALLENGE_ID, COHORT_ID, CLOSED_AT);
        publish(eventId, "CHALLENGE_COMPLETED", USER_1, CHALLENGE_ID, COHORT_ID, CLOSED_AT);
        awaitClosure(USER_1, CHALLENGE_ID, COHORT_ID);
        Thread.sleep(SETTLE_MS);

        final String eventType = jdbc.queryForObject(
                "SELECT source_event_type FROM challenge_closures WHERE user_id = ? AND challenge_id = ? AND cohort_id = ?",
                String.class, USER_1, CHALLENGE_ID, COHORT_ID);
        assertThat(eventType).isEqualTo("CHALLENGE_COMPLETED");

        final Integer processedCount = jdbc.queryForObject(
                "SELECT count(*) FROM processed_events WHERE event_id = ?",
                Integer.class, UUID.fromString(eventId));
        assertThat(processedCount).isEqualTo(1);
    }

    @Test
    @DisplayName("ATTEMPT_EXPIRED por challenges.events se ignora y no inserta en challenge_closures ni processed_events (D18)")
    void attemptExpiredIsIgnoredWithoutDbInsert() throws Exception {
        final String eventId = UUID.randomUUID().toString();
        final UUID sentinelChallengeId = UUID.randomUUID();
        final String sentinelEventId = UUID.randomUUID().toString();

        publish(eventId, "ATTEMPT_EXPIRED", USER_2, CHALLENGE_ID, COHORT_ID, CLOSED_AT);
        publish(sentinelEventId, "CHALLENGE_COMPLETED", USER_2, sentinelChallengeId, COHORT_ID, CLOSED_AT);
        awaitClosure(USER_2, sentinelChallengeId, COHORT_ID);

        final Integer closureCount = jdbc.queryForObject(
                "SELECT count(*) FROM challenge_closures WHERE user_id = ? AND challenge_id = ? AND cohort_id = ?",
                Integer.class, USER_2, CHALLENGE_ID, COHORT_ID);
        assertThat(closureCount).isEqualTo(0);

        final Integer processedCount = jdbc.queryForObject(
                "SELECT count(*) FROM processed_events WHERE event_id = ?",
                Integer.class, UUID.fromString(eventId));
        assertThat(processedCount).isEqualTo(0);
    }

    @Test
    @DisplayName("CHALLENGE_ABORTED por challenges.events se ignora y no inserta en challenge_closures ni processed_events")
    void challengeAbortedIsIgnoredWithoutDbInsert() throws Exception {
        final String eventId = UUID.randomUUID().toString();
        final UUID sentinelChallengeId = UUID.randomUUID();
        final String sentinelEventId = UUID.randomUUID().toString();

        publish(eventId, "CHALLENGE_ABORTED", USER_ABORT, CHALLENGE_ID, COHORT_ID, CLOSED_AT);
        publish(sentinelEventId, "CHALLENGE_COMPLETED", USER_ABORT, sentinelChallengeId, COHORT_ID, CLOSED_AT);
        awaitClosure(USER_ABORT, sentinelChallengeId, COHORT_ID);

        final Integer closureCount = jdbc.queryForObject(
                "SELECT count(*) FROM challenge_closures WHERE user_id = ? AND challenge_id = ? AND cohort_id = ?",
                Integer.class, USER_ABORT, CHALLENGE_ID, COHORT_ID);
        assertThat(closureCount).isEqualTo(0);

        final Integer processedCount = jdbc.queryForObject(
                "SELECT count(*) FROM processed_events WHERE event_id = ?",
                Integer.class, UUID.fromString(eventId));
        assertThat(processedCount).isEqualTo(0);
    }

    @Test
    @DisplayName("Cierre duplicado para la misma tupla compuesto (user_id, challenge_id, cohort_id) no falla")
    void duplicateClosureTupleDoesNotThrow() throws Exception {
        final UUID user = UUID.randomUUID();
        final UUID sentinelChallengeId = UUID.randomUUID();
        final String eventId1 = UUID.randomUUID().toString();
        final String eventId2 = UUID.randomUUID().toString();
        final String sentinelEventId = UUID.randomUUID().toString();

        publish(eventId1, "CHALLENGE_COMPLETED", user, CHALLENGE_ID, COHORT_ID, CLOSED_AT);
        awaitClosure(user, CHALLENGE_ID, COHORT_ID);

        publish(eventId2, "CHALLENGE_COMPLETED", user, CHALLENGE_ID, COHORT_ID, CLOSED_AT);
        publish(sentinelEventId, "CHALLENGE_COMPLETED", user, sentinelChallengeId, COHORT_ID, CLOSED_AT);
        awaitClosure(user, sentinelChallengeId, COHORT_ID);

        final Integer closureCount = jdbc.queryForObject(
                "SELECT count(*) FROM challenge_closures WHERE user_id = ? AND challenge_id = ? AND cohort_id = ?",
                Integer.class, user, CHALLENGE_ID, COHORT_ID);
        assertThat(closureCount).isEqualTo(1);
    }

    private void publish(final String eventId,
                         final String eventType,
                         final UUID userId,
                         final UUID challengeId,
                         final UUID cohortId,
                         final Instant timestamp) throws Exception {
        final Envelope envelope = new Envelope(
                eventId,
                eventType,
                1,
                OffsetDateTime.ofInstant(timestamp, ZoneOffset.UTC).toString(),
                CHALLENGES_PRODUCER,
                objectMapper.valueToTree(Map.of(
                        "id_user", userId.toString(),
                        "challenge_id", challengeId.toString(),
                        "id_course", cohortId.toString())), TestOrganizations.ORGANIZATION_ID);
        kafkaTemplate.send(TOPIC_CHALLENGES, userId.toString(), objectMapper.writeValueAsString(envelope)).get();
    }

    private void awaitClosure(final UUID userId, final UUID challengeId, final UUID cohortId) throws InterruptedException {
        final long deadline = System.currentTimeMillis() + AWAIT_MS;
        while (System.currentTimeMillis() < deadline && !hasClosure(userId, challengeId, cohortId)) {
            Thread.sleep(200);
        }
    }

    private boolean hasClosure(final UUID userId, final UUID challengeId, final UUID cohortId) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT count(*) > 0 FROM challenge_closures WHERE user_id = ? AND challenge_id = ? AND cohort_id = ?",
                Boolean.class, userId, challengeId, cohortId));
    }
}
