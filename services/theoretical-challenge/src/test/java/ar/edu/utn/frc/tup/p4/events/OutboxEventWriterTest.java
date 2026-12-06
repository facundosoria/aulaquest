package ar.edu.utn.frc.tup.p4.events;

import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class OutboxEventWriterTest {

    private static final Instant OCCURRED_AT = Instant.parse("2026-09-25T15:00:00Z");

    private final OutboxEventRepository repository = mock(OutboxEventRepository.class);
    private final JsonMapper mapper = JsonMapper.builder().build();
    private final PlatformEventProperties properties = new PlatformEventProperties();
    private final OutboxEventWriter writer = new OutboxEventWriter(repository, mapper, properties);

    @Test
    @DisplayName("the row stores the whole envelope, with the same eventId as the row")
    void writesTheEnvelope() {
        when(repository.save(any(OutboxEventEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        final OutboxEventEntity row = writer.write(new OutboxEventWriter.PendingEvent(TestOrganizations.PRIMARY,
                "CHALLENGE_CORRECTED", "EVALUATION", "evaluation-1", "attempt-1",
                new ChallengeCorrectedPayload("attempt-1", new BigDecimal("87.50"), "COMPLETED"), OCCURRED_AT));

        assertThat(row.getStatus()).isEqualTo(OutboxEventEntity.STATUS_PENDING);
        assertThat(row.getNextAttemptAt()).isEqualTo(row.getCreatedAt());
        assertThat(row.getDestinationTopic()).isEqualTo("challenges.events");
        assertThat(row.getKafkaKey()).isEqualTo("attempt-1");
        assertThat(row.getCreatedAt()).isEqualTo(OCCURRED_AT);

        final JsonNode envelope = mapper.readTree(row.getPayload());
        assertThat(envelope.path("event_id").asText()).isEqualTo(row.getEventId().toString());
        assertThat(envelope.path("event_type").asText()).isEqualTo("CHALLENGE_CORRECTED");
        assertThat(envelope.path("event_version").asInt()).isEqualTo(1);
        assertThat(envelope.path("timestamp").asText()).isEqualTo("2026-09-25T15:00:00Z");
        assertThat(envelope.path("producer").asText()).isEqualTo("theoretical-challenge-service");
        assertThat(envelope.path("payload").path("attempt_id").asText()).isEqualTo("attempt-1");
        assertThat(envelope.path("payload").path("quality").decimalValue()).isEqualByComparingTo("87.50");
        assertThat(envelope.path("payload").path("status").asText()).isEqualTo("COMPLETED");
    }

    @Test
    @DisplayName("topic and producer come from the configuration")
    void usesTheConfiguredTopicAndProducer() {
        when(repository.save(any(OutboxEventEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        properties.setTopic("platform.events");
        properties.setProducer("another-name");

        final OutboxEventEntity row = writer.write(new OutboxEventWriter.PendingEvent(TestOrganizations.PRIMARY,
                "ATTEMPT_FINALIZED", "EVALUATION", "evaluation-1", "attempt-1",
                java.util.Map.of("attempt_id", "attempt-1"), OCCURRED_AT));

        assertThat(row.getDestinationTopic()).isEqualTo("platform.events");
        assertThat(mapper.readTree(row.getPayload()).path("producer").asText()).isEqualTo("another-name");
    }
}
