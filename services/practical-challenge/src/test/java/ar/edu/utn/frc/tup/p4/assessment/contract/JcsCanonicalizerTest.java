package ar.edu.utn.frc.tup.p4.assessment.contract;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** RFC 8785 canonical serialization of the JSON trees the signed contracts hash. */
class JcsCanonicalizerTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @Test
    void rejectsANullTree() {
        assertThrows(IllegalArgumentException.class, () -> JcsCanonicalizer.canonicalize(null));
    }

    @Test
    void rejectsANodeTypeTheCanonicalFormDoesNotSupport() {
        assertThrows(IllegalArgumentException.class,
                () -> JcsCanonicalizer.canonicalize(JsonNodeFactory.instance.missingNode()));
    }

    @Test
    void ordersObjectMembersByNameWithUtf16CodeUnits() {
        ObjectNode object = MAPPER.createObjectNode();
        object.put("b", 2);
        object.put("a", 1);
        object.put("C", 3);

        assertEquals("{\"C\":3,\"a\":1,\"b\":2}", canonical(object));
    }

    @Test
    void canonicalizesNestedObjectsAndArrays() {
        ObjectNode object = MAPPER.createObjectNode();
        object.put("z", true);
        object.putNull("n");
        object.putArray("a").add(1).add("x").add(false);

        assertEquals("{\"a\":[1,\"x\",false],\"n\":null,\"z\":true}", canonical(object));
    }

    @Test
    void formatsZeroAndNegativeZeroAsASingleZero() {
        assertEquals("0", JcsNumberFormatter.format(tools.jackson.databind.node.DoubleNode.valueOf(0.0)));
        assertEquals("0", JcsNumberFormatter.format(tools.jackson.databind.node.DoubleNode.valueOf(-0.0)));
    }

    @Test
    void refusesNonFiniteNumbers() {
        for (double value : new double[] {Double.POSITIVE_INFINITY, Double.NaN}) {
            IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
                    () -> JcsNumberFormatter.format(tools.jackson.databind.node.DoubleNode.valueOf(value)));
            assertEquals("JCS does not support non-finite numbers", thrown.getMessage());
        }
    }

    @Test
    void formatsFractionsBelowOneWithALeadingZero() {
        assertEquals("0.5", JcsNumberFormatter.format(tools.jackson.databind.node.DoubleNode.valueOf(0.5)));
        assertEquals("-0.25", JcsNumberFormatter.format(tools.jackson.databind.node.DoubleNode.valueOf(-0.25)));
        assertEquals("0.000001", JcsNumberFormatter.format(tools.jackson.databind.node.DoubleNode.valueOf(1e-6)));
    }

    @Test
    void switchesToExponentialNotationAtTheEcmaScriptThresholds() {
        assertEquals("1e-7", JcsNumberFormatter.format(tools.jackson.databind.node.DoubleNode.valueOf(1e-7)));
        assertEquals("1.5e-7", JcsNumberFormatter.format(tools.jackson.databind.node.DoubleNode.valueOf(1.5e-7)));
        assertEquals("1e+21", JcsNumberFormatter.format(tools.jackson.databind.node.DoubleNode.valueOf(1e21)));
        assertEquals("100000000000000000000",
                JcsNumberFormatter.format(tools.jackson.databind.node.DoubleNode.valueOf(1e20)));
    }

    @Test
    void serializesNumbersThroughTheNumberFormatter() {
        ObjectNode object = MAPPER.createObjectNode();
        object.put("i", 1);
        object.put("f", 1.5);

        assertEquals("{\"f\":1.5,\"i\":1}", canonical(object));
    }

    @Test
    void keepsNonAsciiCharactersAsUtf8Bytes() {
        JsonNode node = MAPPER.readTree("\"ñandú\"");

        assertEquals("\"ñandú\"", canonical(node));
        assertEquals(9, JcsCanonicalizer.canonicalize(node).length);
    }

    @Test
    void escapesControlCharactersAndQuotesThroughTheStringEscaper() {
        JsonNode node = MAPPER.readTree("\"line\\n\\\"tab\\t\"");

        assertEquals("\"line\\n\\\"tab\\t\"", canonical(node));
    }

    @Test
    void emitsCanonicalBytesDecodableAsUtf8() {
        JsonNode node = MAPPER.readTree("\"ñ\"");

        assertEquals("\"ñ\"", new String(JcsCanonicalizer.canonicalize(node), StandardCharsets.UTF_8));
    }

    private String canonical(JsonNode value) {
        return new String(JcsCanonicalizer.canonicalize(value), StandardCharsets.UTF_8);
    }
}
