package ar.edu.utn.frc.tup.p4.community.integration.kafka;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.tup.p4.community.integration.kafka.envelope.Envelope;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Unit tests verifying serialization contracts and edge cases for Kafka {@link Envelope}
 * against the official contracts defined in {@code docs-community/CONTRATOS-EVENTOS.md}.
 *
 * <p>Note: This test explicitly isolates and verifies the Jackson annotations on {@link Envelope}
 * (specifically {@code @JsonIgnoreProperties(ignoreUnknown = true)} and {@code @JsonProperty} bindings)
 * under a strictly configured {@link ObjectMapper} with {@code FAIL_ON_UNKNOWN_PROPERTIES = true}.
 * Real Spring Kafka consumer factory configuration and end-to-end broker deserialization are exercised
 * in {@code KafkaMessagingIT} and {@code KafkaConsumerConfigTest}.
 */
class KafkaPayloadEdgeCasesTest {

    private ObjectMapper strictObjectMapper;

    @BeforeEach
    void setUp() {
        // Enforce strict deserialization to prove @JsonIgnoreProperties on Envelope protects consumers
        strictObjectMapper = new ObjectMapper();
        strictObjectMapper.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, true);
    }

    @Test
    @DisplayName("Envelope deserializes correctly from official COMMUNITY_ANSWER_RECEIVED contract")
    void envelopeDeserializesFromOfficialCommunityAnswerReceivedContract() throws Exception {
        final String json = """
                {
                  "event_id": "b3a1c0de-0000-4000-8000-000000000001",
                  "event_type": "COMMUNITY_ANSWER_RECEIVED",
                  "event_version": 1,
                  "timestamp": "2026-10-15T18:00:00Z",
                  "producer": "tema-14-community-service",
                  "organization_id": "11111111-1111-4111-8111-111111111111",
                  "payload": {
                    "post_id": "66666666-7777-8888-9999-000000000000",
                    "answer_id": "77777777-8888-9999-0000-111111111111",
                    "author_user_id": "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee",
                    "recipient_user_id": "bbbbbbbb-cccc-dddd-eeee-ffffffffffff"
                  }
                }
                """;

        final Envelope envelope = strictObjectMapper.readValue(json, Envelope.class);

        assertThat(envelope.eventId()).isEqualTo("b3a1c0de-0000-4000-8000-000000000001");
        assertThat(envelope.eventType()).isEqualTo("COMMUNITY_ANSWER_RECEIVED");
        assertThat(envelope.eventVersion()).isEqualTo(1);
        assertThat(envelope.timestamp()).isEqualTo("2026-10-15T18:00:00Z");
        assertThat(envelope.producer()).isEqualTo("tema-14-community-service");
        assertThat(envelope.organizationId()).isEqualTo(UUID.fromString("11111111-1111-4111-8111-111111111111"));

        final JsonNode payload = envelope.payload();
        assertThat(payload.get("post_id").asText()).isEqualTo("66666666-7777-8888-9999-000000000000");
        assertThat(payload.get("answer_id").asText()).isEqualTo("77777777-8888-9999-0000-111111111111");
        assertThat(payload.get("recipient_user_id").asText()).isEqualTo("bbbbbbbb-cccc-dddd-eeee-ffffffffffff");
    }

    @Test
    @DisplayName("Envelope ignores unknown extra fields gracefully even under strict mapper configuration")
    void envelopeIgnoresUnknownExtraFieldsGracefully() throws Exception {
        final String jsonWithExtraFields = """
                {
                  "event_id": "22222222-3333-4444-5555-666666666666",
                  "event_type": "COURSE_COHORT_ACTIVATED",
                  "event_version": 1,
                  "timestamp": "2026-10-31T12:05:00Z",
                  "producer": "tema-02-cursos-matricula",
                  "organization_id": "11111111-1111-4111-8111-111111111111",
                  "payload": {
                    "course_cohort_id": "7d2c5e1a-9b3f-4c8d-a1e2-3f4b5c6d7e8f",
                    "course_base_id": "1a2b3c4d-6666-4e5f-8a9b-000000000050"
                  },
                  "extra_audit_trail": "audit-v2",
                  "kafka_cluster_region": "sa-east-1"
                }
                """;

        final Envelope envelope = strictObjectMapper.readValue(jsonWithExtraFields, Envelope.class);

        assertThat(envelope).isNotNull();
        assertThat(envelope.eventType()).isEqualTo("COURSE_COHORT_ACTIVATED");
        assertThat(envelope.producer()).isEqualTo("tema-02-cursos-matricula");
    }

    @Test
    @DisplayName("Envelope serializes to JSON preserving exact snake_case names for COMMUNITY_CONTENT_MODERATED")
    void envelopeSerializesPreservingSnakeCaseNames() throws Exception {
        final UUID orgId = UUID.randomUUID();
        final JsonNode payloadNode = strictObjectMapper.readTree(
                "{\"action\":\"HIDE\",\"target_type\":\"POST\",\"recipient_user_id\":\"11111111-2222-3333-4444-555555555555\"}"
        );

        final Envelope envelope = new Envelope(
                "evt-123", "COMMUNITY_CONTENT_MODERATED", 1,
                Instant.parse("2026-10-31T12:10:00Z").toString(),
                "tema-14-community-service", payloadNode, orgId
        );

        final String serialized = strictObjectMapper.writeValueAsString(envelope);

        assertThat(serialized)
                .contains("\"event_id\":\"evt-123\"")
                .contains("\"event_type\":\"COMMUNITY_CONTENT_MODERATED\"")
                .contains("\"event_version\":1")
                .contains("\"producer\":\"tema-14-community-service\"")
                .contains("\"organization_id\":\"" + orgId + "\"");
    }

    @Test
    @DisplayName("Envelope deserialization fails on invalid or corrupted JSON syntax")
    void envelopeFailsOnCorruptedJson() {
        final String corruptedJson = "{ \"event_id\": \"incomplete-json\" ";

        assertThatThrownBy(() -> strictObjectMapper.readValue(corruptedJson, Envelope.class))
                .isInstanceOf(JsonProcessingException.class);
    }

    @Test
    @DisplayName("Envelope deserializes ACCOUNT_DEACTIVATED event from users service contract")
    void envelopeDeserializesConsumedAccountDeactivatedEvent() throws Exception {
        final String json = """
                {
                  "event_id": "99999999-8888-7777-6666-555555555555",
                  "event_type": "ACCOUNT_DEACTIVATED",
                  "event_version": 1,
                  "timestamp": "2026-10-31T12:15:00Z",
                  "producer": "tema-01-usuarios",
                  "organization_id": "11111111-1111-4111-8111-111111111111",
                  "payload": {
                    "user_id": "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee"
                  }
                }
                """;

        final Envelope envelope = strictObjectMapper.readValue(json, Envelope.class);

        assertThat(envelope.eventId()).isEqualTo("99999999-8888-7777-6666-555555555555");
        assertThat(envelope.eventType()).isEqualTo("ACCOUNT_DEACTIVATED");
        assertThat(envelope.producer()).isEqualTo("tema-01-usuarios");
        assertThat(envelope.payload().get("user_id").asText()).isEqualTo("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee");
    }
}
