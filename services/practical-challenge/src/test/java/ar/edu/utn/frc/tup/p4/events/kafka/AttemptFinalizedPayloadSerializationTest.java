package ar.edu.utn.frc.tup.p4.events.kafka;

import ar.edu.utn.frc.tup.p4.events.EventEnvelope;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Wire contract of {@code ATTEMPT_FINALIZED}: the outbox serializer writes
 * plain JSON for the string producer, so {@code submitted_at}
 * must leave as the ISO-8601 UTC string of the freeze instant — the same
 * value {@code GET /attempts/{id}/finalized} exposes as
 * {@code submission_datetime}.
 */
class AttemptFinalizedPayloadSerializationTest {

    private static final Instant SUBMITTED_AT = Instant.parse("2026-10-11T12:34:56.789Z");

    private final JsonMapper mapper = JsonMapper.builder().build();

    @Test
    void serializesSubmittedAtAsTheIso8601UtcStringOfTheFreezeInstant() {
        EventEnvelope<AttemptFinalizedPayload> event = new EventEnvelope<>(UUID.randomUUID(),
                "ATTEMPT_FINALIZED", 1, SUBMITTED_AT, "practical-challenge-service",
                new AttemptFinalizedPayload("attempt-1", SUBMITTED_AT), UUID.randomUUID());

        String json = PlatformEventOutboxService.wireMapper().writeValueAsString(event);

        JsonNode submittedAt = mapper.readTree(json).get("payload").get("submitted_at");
        assertThat(submittedAt.isString()).isTrue();
        assertThat(submittedAt.stringValue()).endsWith("Z");
        assertThat(Instant.parse(submittedAt.stringValue())).isEqualTo(SUBMITTED_AT);
    }
}
