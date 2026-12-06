package ar.edu.utn.frc.tup.p4.consumers;

import ar.edu.utn.frc.tup.p4.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.events.KafkaEventWire;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InvitationEnvelopeReaderTest {

    private InvitationEnvelopeReader reader;

    private final InvitationEnvelopeReader.Contract<Map> contract =
            new InvitationEnvelopeReader.Contract<>("INVITATION_SENT", 1, "tema-02-course", Map.class);

    @BeforeEach
    void setUp() {
        reader = new InvitationEnvelopeReader(new KafkaEventWire());
    }

    @Test
    void readReturnsEmptyWhenEventTypeDoesNotMatch() {
        String msg = """
                {
                  "event_id": "4b0f5c7e-0000-0000-0000-000000000000",
                  "event_type": "OTHER_EVENT",
                  "event_version": 1,
                  "producer": "tema-02-course",
                  "payload": { "key": "value" }
                }
                """;
        Optional<EventEnvelope<Map>> result = reader.read(msg, contract);
        assertTrue(result.isEmpty());
    }

    @Test
    void readReturnsEnvelopeWhenContractMatches() {
        UUID eventId = UUID.randomUUID();
        String msg = """
                {
                  "event_id": "%s",
                  "event_type": "INVITATION_SENT",
                  "event_version": 1,
                  "producer": "tema-02-course",
                  "payload": { "key": "value" }
                }
                """.formatted(eventId);

        Optional<EventEnvelope<Map>> result = reader.read(msg, contract);
        assertTrue(result.isPresent());
        assertEquals(eventId, result.get().eventId());
        assertEquals("INVITATION_SENT", result.get().eventType());
        assertEquals(1, result.get().eventVersion());
        assertEquals("tema-02-course", result.get().producer());
        assertThat(result.get().payload()).containsEntry("key", "value");
    }

    @Test
    void readThrowsWhenVersionMismatch() {
        String msg = """
                {
                  "event_id": "4b0f5c7e-0000-0000-0000-000000000000",
                  "event_type": "INVITATION_SENT",
                  "event_version": 2,
                  "producer": "tema-02-course",
                  "payload": { "key": "value" }
                }
                """;
        assertThrows(IllegalArgumentException.class, () -> reader.read(msg, contract));
    }

    @Test
    void readThrowsWhenProducerMismatch() {
        String msg = """
                {
                  "event_id": "4b0f5c7e-0000-0000-0000-000000000000",
                  "event_type": "INVITATION_SENT",
                  "event_version": 1,
                  "producer": "other-producer",
                  "payload": { "key": "value" }
                }
                """;
        assertThrows(IllegalArgumentException.class, () -> reader.read(msg, contract));
    }

    @Test
    void readThrowsWhenEventIdMissing() {
        String msg = """
                {
                  "event_type": "INVITATION_SENT",
                  "event_version": 1,
                  "producer": "tema-02-course",
                  "payload": { "key": "value" }
                }
                """;
        assertThrows(IllegalArgumentException.class, () -> reader.read(msg, contract));
    }

    @Test
    void readThrowsWhenEnvelopeIsInvalidJson() {
        assertThrows(IllegalArgumentException.class, () -> reader.read("invalid-json", contract));
    }

    @Test
    void readThrowsWhenPayloadIsNull() {
        String msg = """
                {
                  "event_id": "4b0f5c7e-0000-0000-0000-000000000000",
                  "event_type": "INVITATION_SENT",
                  "event_version": 1,
                  "producer": "tema-02-course",
                  "payload": null
                }
                """;
        assertThrows(IllegalArgumentException.class, () -> reader.read(msg, contract));
    }

    @Test
    void readThrowsWhenPayloadIsMalformed() {
        String msg = """
                {
                  "event_id": "4b0f5c7e-0000-0000-0000-000000000000",
                  "event_type": "INVITATION_SENT",
                  "event_version": 1,
                  "producer": "tema-02-course",
                  "payload": "not-a-map"
                }
                """;
        assertThrows(IllegalArgumentException.class, () -> reader.read(msg, contract));
    }
}
