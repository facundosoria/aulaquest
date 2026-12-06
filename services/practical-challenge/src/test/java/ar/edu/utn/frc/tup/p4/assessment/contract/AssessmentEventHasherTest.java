package ar.edu.utn.frc.tup.p4.assessment.contract;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Canonical byte and CON-002 hash tests. */
class AssessmentEventHasherTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final String FIXTURE_RESOURCE = "/assessment-contract/client-event-v1.json";

    @Test
    void matchesTheSharedClientEventGoldenVector() throws IOException {
        JsonNode fixture = readFixture();
        JsonNode input = fixture.get("input");
        JsonNode expected = fixture.get("expected");
        JsonNode payload = input.get("payload");

        String payloadHash = AssessmentEventHasher.payloadHash(payload);
        ClientEventEnvelope event = new ClientEventEnvelope(
                UUID.fromString(input.get("eventId").asString()),
                UUID.fromString(input.get("sessionId").asString()),
                AssessmentStream.CLIENT,
                input.get("seq").longValue(),
                input.get("clientTs").asString(),
                input.get("type").asString(),
                input.get("typeVersion").intValue(),
                payload,
                payloadHash,
                expected.get("prevHash").asString(),
                expected.get("eventHash").asString(),
                AssessmentEventSource.AGENT);
        String eventHash = AssessmentEventHasher.eventHash(event);

        assertEquals(expected.get("canonicalPayload").asString(),
                new String(JcsCanonicalizer.canonicalize(payload), StandardCharsets.UTF_8));
        assertEquals(expected.get("payloadHash").asString(), payloadHash);
        assertEquals(expected.get("canonicalEvent").asString(), canonicalEvent(input, payloadHash,
                expected.get("prevHash").asString()));
        assertEquals(expected.get("eventHash").asString(), eventHash);
    }

    @Test
    void sortsPropertiesByUtf16AndEscapesOnlyRequiredCharacters() throws IOException {
        ObjectNode value = MAPPER.createObjectNode();
        value.put("z", "quote\" slash/ backslash\\ line\n tab\t control\u0001 ñ 😀");
        value.put("😀", 1);
        value.put("\ue000", 2);
        value.put("a", 3);

        assertEquals("{\"a\":3,\"z\":\"quote\\\" slash/ backslash\\\\ line\\n tab\\t control\\u0001 ñ 😀\","
                        + "\"😀\":1,\"\ue000\":2}",
                canonical(value));
    }

    @Test
    void usesEcmaScriptNumberRenderingForJcsBoundaryAndExtremeValues() throws IOException {
        JsonNode values = MAPPER.readTree("[333333333.33333329,1E30,4.50,2e-3,1e-27,1e-6,1e-7,"
                + "1e20,1e21,5e-324,2.2250738585072014e-308,-0]");

        assertEquals("[333333333.3333333,1e+30,4.5,0.002,1e-27,0.000001,1e-7,100000000000000000000,"
                + "1e+21,5e-324,2.2250738585072014e-308,0]", canonical(values));
    }

    @Test
    void matchesFiniteNumberSamplesFromRfc8785AppendixB() {
        String[] bitPatterns = {
            "0000000000000000", "8000000000000000", "0000000000000001", "8000000000000001",
            "7fefffffffffffff", "ffefffffffffffff", "4340000000000000", "c340000000000000",
            "4430000000000000", "44b52d02c7e14af5", "44b52d02c7e14af6", "44b52d02c7e14af7",
            "444b1ae4d6e2ef4e", "444b1ae4d6e2ef4f", "444b1ae4d6e2ef50", "3eb0c6f7a0b5ed8c",
            "3eb0c6f7a0b5ed8d", "41b3de4355555553", "41b3de4355555554", "41b3de4355555555",
            "41b3de4355555556", "41b3de4355555557", "becbf647612f3696", "43143ff3c1cb0959"
        };
        String expected = "[0,0,5e-324,-5e-324,1.7976931348623157e+308,-1.7976931348623157e+308,"
                + "9007199254740992,-9007199254740992,295147905179352830000,9.999999999999997e+22,1e+23,"
                + "1.0000000000000001e+23,999999999999999700000,999999999999999900000,1e+21,"
                + "9.999999999999997e-7,0.000001,333333333.3333332,333333333.33333325,333333333.3333333,"
                + "333333333.3333334,333333333.33333343,-0.0000033333333333333333,1424953923781206.2]";
        ArrayNode values = JsonNodeFactory.instance.arrayNode();
        for (String bitPattern : bitPatterns) {
            long bits = Long.parseUnsignedLong(bitPattern, 16);
            values.add(Double.longBitsToDouble(bits));
        }

        assertEquals(expected, canonical(values));
    }

    @Test
    void hashesUseLowercaseSha256AndGenesisIsSixtyFourZeros() {
        assertEquals("44136fa355b3678a1146ad16f7e8649e94fb4fc21fe77e8310c060f61caaff8a",
                AssessmentEventHasher.payloadHash(JsonNodeFactory.instance.objectNode()));
        assertEquals("0".repeat(64), AssessmentEventHasher.genesisHash());
    }

    @Test
    void rejectsMalformedUnicodeAndNonFiniteNumbers() {
        ObjectNode malformedText = MAPPER.createObjectNode();
        malformedText.put("bad", "\ud800");
        ObjectNode nonFinite = MAPPER.createObjectNode();
        nonFinite.set("bad", JsonNodeFactory.instance.numberNode(Double.NaN));

        assertThrows(IllegalArgumentException.class, () -> JcsCanonicalizer.canonicalize(malformedText));
        assertThrows(IllegalArgumentException.class, () -> JcsCanonicalizer.canonicalize(nonFinite));
    }

    private String canonical(JsonNode value) {
        return new String(JcsCanonicalizer.canonicalize(value), StandardCharsets.UTF_8);
    }

    private String canonicalEvent(JsonNode input, String payloadHash, String prevHash) {
        ObjectNode event = MAPPER.createObjectNode();
        event.put("sessionId", input.get("sessionId").asString());
        event.put("stream", AssessmentStream.CLIENT.name());
        event.put("seq", input.get("seq").longValue());
        event.put("clientTs", input.get("clientTs").asString());
        event.put("type", input.get("type").asString());
        event.put("typeVersion", input.get("typeVersion").intValue());
        event.put("payloadHash", payloadHash);
        event.put("prevHash", prevHash);
        event.put("source", AssessmentEventSource.AGENT.name());
        return canonical(event);
    }

    private JsonNode readFixture() throws IOException {
        try (InputStream fixtureStream = getClass().getResourceAsStream(FIXTURE_RESOURCE)) {
            if (fixtureStream == null) {
                throw new IllegalStateException("Assessment contract fixture is missing");
            }
            return MAPPER.readTree(fixtureStream);
        }
    }
}
