package ar.edu.utn.frc.tup.p4.attempts.events;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.shared.events.ChallengeEventTypes;
import ar.edu.utn.frc.tup.p4.shared.events.ClosurePerformer;
import ar.edu.utn.frc.tup.p4.shared.events.Event;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.OutboxEventEntity;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/** Verifies that a reversal repeats the settled closure payload without changing it. */
class AttemptReversalEventAssemblerTest {

    private static final UUID CLOSURE_ID = UUID.randomUUID();
    private static final UUID PROFESSOR_ID = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-10-19T12:00:00Z");
    private static final String REASON = "Solution shared before the deadline";

    private final ObjectMapper mapper = new ObjectMapper();
    private AttemptReversalEventAssembler assembler;

    @BeforeEach
    void setUp() {
        assembler = new AttemptReversalEventAssembler(mapper, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    @DisplayName("Repeats the original closure payload and appends the reason and the requester")
    void repeatsOriginalPayloadAndAppendsRequester() throws Exception {
        JsonNode envelope = mapper.readTree(originalEnvelope());
        OutboxEventEntity closure = closureWithPayload(envelope.toString());

        Event<JsonNode> event = assembler.reversed(closure, REASON, ClosurePerformer.staff(PROFESSOR_ID, false));

        assertThat(event.eventType()).isEqualTo(ChallengeEventTypes.CHALLENGE_REVERSED);
        assertThat(event.eventVersion()).isEqualTo(1);
        assertThat(event.producer()).isEqualTo(Event.DEFAULT_PRODUCER);
        assertThat(event.timestamp()).isEqualTo(NOW);

        ObjectNode expected = (ObjectNode) envelope.path("payload").deepCopy();
        expected.put("reason", REASON);
        expected.put("requested_by", PROFESSOR_ID.toString());
        expected.put("requested_by_role", ClosurePerformer.ROLE_PROFESSOR);
        assertThat(event.payload()).isEqualTo(expected);
    }

    @Test
    @DisplayName("Publishes the requester role as the literal the platform already uses")
    void publishesTheAdministratorRoleWhenAnAdminRequests() throws Exception {
        JsonNode envelope = mapper.readTree(originalEnvelope());
        OutboxEventEntity closure = closureWithPayload(envelope.toString());

        Event<JsonNode> event = assembler.reversed(closure, REASON, ClosurePerformer.staff(PROFESSOR_ID, true));

        assertThat(event.payload().path("requested_by_role").asText()).isEqualTo(ClosurePerformer.ROLE_ADMIN);
        assertThat(event.payload().path("id_attempt").asText())
                .isEqualTo(envelope.path("payload").path("id_attempt").asText());
    }

    @Test
    @DisplayName("Rejects a performer without identity because requested_by is mandatory")
    void rejectsPerformerWithoutIdentity() {
        OutboxEventEntity closure = closureWithPayload(originalEnvelope());

        assertThatThrownBy(() -> assembler.reversed(closure, REASON, ClosurePerformer.system()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Reversal needs an identified staff performer");
    }

    @Test
    @DisplayName("Fails when the stored closure payload cannot be read")
    void failsWhenStoredPayloadIsMalformed() {
        OutboxEventEntity closure = closureWithPayload("{\"payload\": ");

        assertThatThrownBy(() -> assembler.reversed(closure, REASON, ClosurePerformer.staff(PROFESSOR_ID, false)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Failed to read the original closure payload");
    }

    @Test
    @DisplayName("Fails when the stored envelope has no payload object to repeat")
    void failsWhenStoredPayloadIsNotAnObject() {
        OutboxEventEntity closure = closureWithPayload("{\"payload\":\"unexpected\"}");

        assertThatThrownBy(() -> assembler.reversed(closure, REASON, ClosurePerformer.staff(PROFESSOR_ID, false)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Original closure payload is not an object");
    }

    private OutboxEventEntity closureWithPayload(String payload) {
        return OutboxEventEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(CLOSURE_ID)
                .eventType(ChallengeEventTypes.CHALLENGE_COMPLETED)
                .payload(payload)
                .build();
    }

    private String originalEnvelope() {
        return """
                {
                  "event_id": "11111111-1111-1111-1111-111111111111",
                  "event_type": "CHALLENGE_COMPLETED",
                  "event_version": 1,
                  "timestamp": "2026-10-19T11:00:00Z",
                  "producer": "tema-03-challenges-service",
                  "payload": {
                    "resources": {
                      "coins": 10.00,
                      "xp": 50,
                      "add_live": false,
                      "subtract_live": true,
                      "active_item": []
                    },
                    "id_user": "22222222-2222-2222-2222-222222222222",
                    "id_course": "33333333-3333-3333-3333-333333333333",
                    "id_attempt": "44444444-4444-4444-4444-444444444444",
                    "challenge_type": "NORMAL",
                    "performed_by_user_id": "22222222-2222-2222-2222-222222222222",
                    "performed_by_role": "STUDENT",
                    "result": {
                      "status": "DISAPPROVE",
                      "score": 40,
                      "closure_reason": null
                    }
                  }
                }
                """;
    }
}
