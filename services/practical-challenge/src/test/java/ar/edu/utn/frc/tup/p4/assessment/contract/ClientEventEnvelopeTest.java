package ar.edu.utn.frc.tup.p4.assessment.contract;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.exc.ValueInstantiationException;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Contract boundary tests shared with the TypeScript agent fixture. */
class ClientEventEnvelopeTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @Test
    void readsThePortableUnicodeEventFixtureWithoutChangingWireFields() throws IOException {
        JsonNode fixture = readFixture();
        JsonNode input = fixture.get("input");
        JsonNode expected = fixture.get("expected");
        ObjectNode clientEvent = toWire((ObjectNode) input);
        clientEvent.put("stream", "CLIENT");
        clientEvent.put("payload_hash", expected.get("payloadHash").asString());
        clientEvent.put("prev_hash", expected.get("prevHash").asString());
        clientEvent.put("hash", expected.get("eventHash").asString());

        ClientEventEnvelope event = MAPPER.treeToValue(clientEvent, ClientEventEnvelope.class);
        JsonNode roundTrip = MAPPER.valueToTree(event);

        assertEquals(AssessmentStream.CLIENT, event.stream());
        assertEquals(1L, event.seq());
        assertEquals("2026-10-03T12:30:45.123Z", event.clientTs());
        assertEquals("src/ñandú.java", event.payload().get("path").asString());
        assertEquals(expected.get("payloadHash").asString(), event.payloadHash());
        assertEquals(expected.get("eventHash").asString(), event.hash());
        assertEquals(event.payloadHash(), sha256(expected.get("canonicalPayload").asString()));
        assertEquals(event.hash(), sha256(expected.get("canonicalEvent").asString()));
        assertFalse(roundTrip.has("serverTs"));
        assertFalse(roundTrip.has("confidence"));
    }

    @Test
    void rejectsServerStreamAndInvalidSequenceValues() {
        JsonNode fixture = readFixture();
        JsonNode input = fixture.get("input");
        JsonNode expected = fixture.get("expected");
        ObjectNode clientEvent = toWire((ObjectNode) input);
        clientEvent.put("stream", "SERVER");
        clientEvent.put("payload_hash", expected.get("payloadHash").asString());
        clientEvent.put("prev_hash", expected.get("prevHash").asString());
        clientEvent.put("hash", expected.get("eventHash").asString());

        assertThrows(ValueInstantiationException.class,
                () -> MAPPER.treeToValue(clientEvent, ClientEventEnvelope.class));
        clientEvent.put("stream", "CLIENT");
        clientEvent.put("seq", 0);
        assertThrows(ValueInstantiationException.class,
                () -> MAPPER.treeToValue(clientEvent, ClientEventEnvelope.class));
        clientEvent.put("seq", 9_007_199_254_740_992L);
        assertThrows(ValueInstantiationException.class,
                () -> MAPPER.treeToValue(clientEvent, ClientEventEnvelope.class));
    }

    private static final UUID EVENT_ID = UUID.fromString("0f9e4e3a-1a2b-4c3d-8e4f-5a6b7c8d9e0f");
    private static final UUID SESSION_ID = UUID.fromString("d9428888-122b-4a3b-8b5a-55b1e3f6a102");
    private static final String CLIENT_TS = "2026-10-03T12:30:45.123Z";
    private static final String HASH = "0".repeat(64);

    @Test
    void acceptsAStructurallyValidClientEvent() {
        assertDoesNotThrow(() -> event(EVENT_ID, AssessmentStream.CLIENT, 1L, CLIENT_TS,
                "HEARTBEAT", 1, MAPPER.createObjectNode(), AssessmentEventSource.AGENT));
    }

    @Test
    void acceptsTheLargestSequenceJavaScriptRepresentsExactly() {
        assertDoesNotThrow(() -> event(EVENT_ID, AssessmentStream.CLIENT, 9_007_199_254_740_991L,
                CLIENT_TS, "HEARTBEAT", 1, MAPPER.createObjectNode(), AssessmentEventSource.AGENT));
    }

    @Test
    void rejectsMissingRequiredReferences() {
        assertThrows(NullPointerException.class, () -> event(null, AssessmentStream.CLIENT, 1L,
                CLIENT_TS, "HEARTBEAT", 1, MAPPER.createObjectNode(), AssessmentEventSource.AGENT));
        assertThrows(NullPointerException.class, () -> new ClientEventEnvelope(EVENT_ID, null,
                AssessmentStream.CLIENT, 1L, CLIENT_TS, "HEARTBEAT", 1, MAPPER.createObjectNode(),
                HASH, HASH, HASH, AssessmentEventSource.AGENT));
        assertThrows(NullPointerException.class, () -> event(EVENT_ID, null, 1L, CLIENT_TS,
                "HEARTBEAT", 1, MAPPER.createObjectNode(), AssessmentEventSource.AGENT));
        assertThrows(NullPointerException.class, () -> event(EVENT_ID, AssessmentStream.CLIENT, 1L,
                null, "HEARTBEAT", 1, MAPPER.createObjectNode(), AssessmentEventSource.AGENT));
        assertThrows(NullPointerException.class, () -> event(EVENT_ID, AssessmentStream.CLIENT, 1L,
                CLIENT_TS, null, 1, MAPPER.createObjectNode(), AssessmentEventSource.AGENT));
        assertThrows(NullPointerException.class, () -> event(EVENT_ID, AssessmentStream.CLIENT, 1L,
                CLIENT_TS, "HEARTBEAT", 1, null, AssessmentEventSource.AGENT));
        assertThrows(NullPointerException.class, () -> event(EVENT_ID, AssessmentStream.CLIENT, 1L,
                CLIENT_TS, "HEARTBEAT", 1, MAPPER.createObjectNode(), null));
    }

    @Test
    void rejectsABlankTypeOrNonPositiveVersion() {
        assertThrows(IllegalArgumentException.class, () -> event(EVENT_ID, AssessmentStream.CLIENT, 1L,
                CLIENT_TS, "  ", 1, MAPPER.createObjectNode(), AssessmentEventSource.AGENT));
        assertThrows(IllegalArgumentException.class, () -> event(EVENT_ID, AssessmentStream.CLIENT, 1L,
                CLIENT_TS, "HEARTBEAT", 0, MAPPER.createObjectNode(), AssessmentEventSource.AGENT));
    }

    @Test
    void rejectsATimestampWithoutUtcMillisecondPrecision() {
        assertThrows(IllegalArgumentException.class, () -> event(EVENT_ID, AssessmentStream.CLIENT, 1L,
                "2026-10-03T12:30:45Z", "HEARTBEAT", 1, MAPPER.createObjectNode(),
                AssessmentEventSource.AGENT));
        assertThrows(IllegalArgumentException.class, () -> event(EVENT_ID, AssessmentStream.CLIENT, 1L,
                "2026-10-03T12:30:45.1234Z", "HEARTBEAT", 1, MAPPER.createObjectNode(),
                AssessmentEventSource.AGENT));
    }

    @Test
    void rejectsANonObjectPayload() {
        assertThrows(IllegalArgumentException.class, () -> event(EVENT_ID, AssessmentStream.CLIENT, 1L,
                CLIENT_TS, "HEARTBEAT", 1, MAPPER.createArrayNode(), AssessmentEventSource.AGENT));
    }

    @Test
    void rejectsMalformedHashFields() {
        assertThrows(NullPointerException.class, () -> new ClientEventEnvelope(EVENT_ID, SESSION_ID,
                AssessmentStream.CLIENT, 1L, CLIENT_TS, "HEARTBEAT", 1, MAPPER.createObjectNode(),
                null, HASH, HASH, AssessmentEventSource.AGENT));
        assertThrows(IllegalArgumentException.class, () -> new ClientEventEnvelope(EVENT_ID, SESSION_ID,
                AssessmentStream.CLIENT, 1L, CLIENT_TS, "HEARTBEAT", 1, MAPPER.createObjectNode(),
                "ABC", HASH, HASH, AssessmentEventSource.AGENT));
        assertThrows(IllegalArgumentException.class, () -> new ClientEventEnvelope(EVENT_ID, SESSION_ID,
                AssessmentStream.CLIENT, 1L, CLIENT_TS, "HEARTBEAT", 1, MAPPER.createObjectNode(),
                HASH, "not-hex", HASH, AssessmentEventSource.AGENT));
        assertThrows(IllegalArgumentException.class, () -> new ClientEventEnvelope(EVENT_ID, SESSION_ID,
                AssessmentStream.CLIENT, 1L, CLIENT_TS, "HEARTBEAT", 1, MAPPER.createObjectNode(),
                HASH, HASH, "0".repeat(63), AssessmentEventSource.AGENT));
    }

    private ClientEventEnvelope event(UUID eventId, AssessmentStream stream, long seq, String clientTs,
            String type, int typeVersion, JsonNode payload, AssessmentEventSource source) {
        return new ClientEventEnvelope(eventId, SESSION_ID, stream, seq, clientTs, type, typeVersion,
                payload, HASH, HASH, HASH, source);
    }

    private ObjectNode toWire(ObjectNode input) {
        ObjectNode wire = input.deepCopy();
        rename(wire, "eventId", "event_id");
        rename(wire, "sessionId", "session_id");
        rename(wire, "clientTs", "client_ts");
        rename(wire, "typeVersion", "type_version");
        return wire;
    }

    private void rename(ObjectNode object, String source, String target) {
        JsonNode value = object.remove(source);
        if (value != null) object.set(target, value);
    }

    private JsonNode readFixture() {
        try (InputStream fixtureStream = getClass().getResourceAsStream(
                "/assessment-contract/client-event-v1.json")) {
            if (fixtureStream == null) {
                throw new IllegalStateException("Assessment contract fixture is missing");
            }
            return MAPPER.readTree(fixtureStream);
        } catch (IOException exception) {
            throw new IllegalStateException("Assessment contract fixture is unreadable", exception);
        }
    }

    private String sha256(String canonicalJson) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(canonicalJson.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte value : digest) {
                hex.append(String.format("%02x", value));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException exception) {
            throw new AssertionError("SHA-256 must be available in the Java runtime", exception);
        }
    }
}
