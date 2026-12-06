package ar.edu.utn.frc.tup.p4.community.integration.kafka;

import ar.edu.utn.frc.tup.p4.community.integration.kafka.dedup.ProcessedEventRepository;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.envelope.Envelope;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.fixtures.CoursesRecordingConsumer;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.fixtures.KafkaTestConsumers;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.support.AbstractKafkaIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.shared.security.OrganizationPolicy;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Import(KafkaTestConsumers.class)
class KafkaMessagingIT extends AbstractKafkaIntegrationTest {
    private static final UUID COHORT_ID = UUID.fromString("88888888-8888-4888-8888-888888888888");

    @Autowired
    private OutboxWriter outboxWriter;
    @Autowired
    private CoursesRecordingConsumer coursesConsumer;
    @Autowired
    private ProcessedEventRepository processedEventRepository;
    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void resetState() {
        coursesConsumer.clear();
        jdbcTemplate.update(
                "INSERT INTO cohort_communities (cohort_id, course_base_id, name, organization_id) "
                        + "VALUES (?, ?, ?, ?) ON CONFLICT (cohort_id) DO NOTHING",
                COHORT_ID,
                UUID.randomUUID(),
                "Kafka outbox test cohort",
                TestOrganizations.ORGANIZATION_ID);
    }

    @Test
    void shouldPublishFromOutboxToCoursesTopic() throws Exception {
        final String courseId = UUID.randomUUID().toString();
        final TransactionTemplate txTemplate = new TransactionTemplate(transactionManager);
        txTemplate.executeWithoutResult(status ->
                outboxWriter.append(TOPIC_COURSES, courseId, "course.created",
                        Map.of("id", courseId, "name", "TDD"), COHORT_ID));
        final long deadline = System.currentTimeMillis() + 10_000;
        while (System.currentTimeMillis() < deadline && coursesConsumer.getPayloads().isEmpty()) {
            Thread.sleep(200);
        }
        assertFalse(coursesConsumer.getPayloads().isEmpty());
    }

    @Test
    void shouldNotPublishWhenTransactionRollback() throws Exception {
        final String courseId = UUID.randomUUID().toString();
        final TransactionTemplate txTemplate = new TransactionTemplate(transactionManager);
        txTemplate.execute(status -> {
            outboxWriter.append(TOPIC_COURSES, courseId, "course.created",
                    Map.of("id", courseId, "name", "Rollback"), COHORT_ID);
            status.setRollbackOnly();
            return null;
        });

        // Polling wait to ensure rollbacked event never gets processed
        final long deadline = System.currentTimeMillis() + 2_000;
        while (System.currentTimeMillis() < deadline) {
            Thread.sleep(100);
        }

        final List<JsonNode> payloads = coursesConsumer.getPayloads();
        assertTrue(payloads.stream().noneMatch(
                p -> "Rollback".equals(p.get("name").asText())));
    }

    @Test
    void shouldNotProcessDuplicateSameEventId() throws Exception {
        final String eventId = UUID.randomUUID().toString();
        final Envelope envelope = new Envelope(eventId, "course.created", 1,
                OffsetDateTime.now(ZoneOffset.UTC).toString(),
                "tema-14-community-service",
                objectMapper.valueToTree(Map.of("id", "dup", "name", "Dup")), TestOrganizations.ORGANIZATION_ID);
        final String json = objectMapper.writeValueAsString(envelope);
        kafkaTemplate.send(TOPIC_COURSES, "dup", json).get();
        kafkaTemplate.send(TOPIC_COURSES, "dup", json).get();

        final long deadline = System.currentTimeMillis() + 10_000;
        while (System.currentTimeMillis() < deadline
                && coursesConsumer.getPayloads().stream()
                .noneMatch(p -> "Dup".equals(p.get("name").asText()))) {
            Thread.sleep(200);
        }

        // Brief polling window to let potential duplicates settle
        final long settleDeadline = System.currentTimeMillis() + 1_500;
        while (System.currentTimeMillis() < settleDeadline) {
            Thread.sleep(100);
        }

        final List<JsonNode> payloads = coursesConsumer.getPayloads();
        final long count = payloads.stream()
                .filter(p -> "Dup".equals(p.get("name").asText()))
                .count();
        assertEquals(1, count);
        assertTrue(processedEventRepository.exists(UUID.fromString(eventId), TOPIC_COURSES, TestOrganizations.ORGANIZATION_ID));
    }

    @Test
    void shouldGoToDltAfterRetries() throws Exception {
        final String id = UUID.randomUUID().toString();
        final TransactionTemplate txTemplate = new TransactionTemplate(transactionManager);
        txTemplate.executeWithoutResult(status ->
                outboxWriter.append(TOPIC_FAILING, id, "failing.event", Map.of("id", id), COHORT_ID));
        final long deadline = System.currentTimeMillis() + 15_000;
        List<String> dlt = List.of();
        while (System.currentTimeMillis() < deadline && dlt.isEmpty()) {
            dlt = consumeRaw(TOPIC_FAILING_DLT);
            if (dlt.isEmpty()) {
                Thread.sleep(500);
            }
        }
        assertFalse(dlt.isEmpty());
    }

    @Test
    void shouldRejectEventFromDifferentProducer() throws Exception {
        final String id = UUID.randomUUID().toString();
        final Envelope envelope = new Envelope(UUID.randomUUID().toString(),
                "course.created", 1,
                OffsetDateTime.now(ZoneOffset.UTC).toString(),
                "tema-OTHER-community-service",
                objectMapper.valueToTree(Map.of("id", id, "name", "Other")), TestOrganizations.ORGANIZATION_ID);
        final String json = objectMapper.writeValueAsString(envelope);
        kafkaTemplate.send(TOPIC_COURSES, id, json).get();

        // Polling window to ensure rejected event is ignored
        final long deadline = System.currentTimeMillis() + 2_000;
        while (System.currentTimeMillis() < deadline) {
            Thread.sleep(100);
        }

        final List<JsonNode> payloads = coursesConsumer.getPayloads();
        assertTrue(payloads.stream().noneMatch(
                p -> id.equals(p.get("id").asText())));
    }
}
