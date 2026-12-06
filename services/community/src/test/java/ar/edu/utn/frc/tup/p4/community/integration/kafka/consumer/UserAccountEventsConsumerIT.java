package ar.edu.utn.frc.tup.p4.community.integration.kafka.consumer;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.community.integration.kafka.envelope.Envelope;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.support.AbstractKafkaIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.core.KafkaTemplate;

// No @MockitoBean on purpose: it reuses KafkaMessagingIT's context instead of adding one (issue #41).
class UserAccountEventsConsumerIT extends AbstractKafkaIntegrationTest {

    private static final String USERS_PRODUCER = "tema-01-users-service";
    private static final UUID ANA = UUID.fromString("3fa85f64-5717-4562-b3fc-2c963f66afa6");
    private static final UUID TEACHER = UUID.fromString("1c2d3e4f-2222-4b3c-8d4e-000000000003");
    private static final UUID ADMIN = UUID.fromString("9f8e7d6c-9999-4b5a-8c3d-000000000080");
    private static final UUID COHORT_ID = UUID.fromString("7d2c5e1a-9b2c-4c8d-a1e2-3f4b5c6d7e8f");
    private static final Instant DEACTIVATED_AT = Instant.parse("2026-10-15T20:00:00Z");
    private static final long AWAIT_MS = 15_000L;
    private static final long SETTLE_MS = 1_500L;

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Test
    @DisplayName("ACCOUNT_DEACTIVATED por users.events revoca la moderacion y el mismo event_id se procesa una vez")
    void revokesTheModeratorOncePerEventId() throws Exception {
        jdbc.update("INSERT INTO cohort_communities (cohort_id, course_base_id, name, organization_id) VALUES (?, ?, ?, ?)",
                COHORT_ID, UUID.randomUUID(), "Users events community", TestOrganizations.ORGANIZATION_ID);
        final UUID assignment = UUID.randomUUID();
        jdbc.update("INSERT INTO cohort_moderator_assignments (id, cohort_id, student_user_id, assigned_by_user_id) "
                + "VALUES (?, ?, ?, ?)", assignment, COHORT_ID, ANA, TEACHER);
        final String eventId = UUID.randomUUID().toString();

        publish(eventId);
        publish(eventId);
        awaitRevoked(assignment);
        Thread.sleep(SETTLE_MS);

        assertThat(jdbc.queryForObject("SELECT revocation_reason FROM cohort_moderator_assignments WHERE id = ?",
                String.class, assignment)).isEqualTo("ACCOUNT_DEACTIVATED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM processed_events WHERE event_id = ?",
                Integer.class, UUID.fromString(eventId))).isEqualTo(1);
    }

    private void publish(final String eventId) throws Exception {
        final Envelope envelope = new Envelope(
                eventId,
                "ACCOUNT_DEACTIVATED",
                1,
                OffsetDateTime.now(ZoneOffset.UTC).toString(),
                USERS_PRODUCER,
                objectMapper.valueToTree(Map.of(
                        "user_id", ANA.toString(),
                        "role", "STUDENT",
                        "deactivated_by", ADMIN.toString(),
                        "deactivated_at", DEACTIVATED_AT.toString())), TestOrganizations.ORGANIZATION_ID);
        // tpi-users keys the message by the user id.
        kafkaTemplate.send(TOPIC_USERS, ANA.toString(), objectMapper.writeValueAsString(envelope)).get();
    }

    private void awaitRevoked(final UUID assignment) throws InterruptedException {
        final long deadline = System.currentTimeMillis() + AWAIT_MS;
        while (System.currentTimeMillis() < deadline && !isRevoked(assignment)) {
            Thread.sleep(200);
        }
    }

    private boolean isRevoked(final UUID assignment) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT revoked_at IS NOT NULL FROM cohort_moderator_assignments WHERE id = ?",
                Boolean.class, assignment));
    }
}
