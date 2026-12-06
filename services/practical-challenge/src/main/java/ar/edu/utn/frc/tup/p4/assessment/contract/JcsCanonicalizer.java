package ar.edu.utn.frc.tup.p4.assessment.contract;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import tools.jackson.databind.JsonNode;

/** RFC 8785 canonical JSON serialization for Jackson 3 JSON trees. */
public final class JcsCanonicalizer {

    private JcsCanonicalizer() {
    }

    /**
     * Returns canonical JSON encoded as UTF-8 bytes.
     *
     * @param value JSON tree to canonicalize
     * @return canonical UTF-8 JSON representation
     */
    public static byte[] canonicalize(JsonNode value) {
        if (value == null) {
            throw new IllegalArgumentException("JSON value must not be null");
        }
        StringBuilder output = new StringBuilder();
        appendValue(value, output);
        return output.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static void appendValue(JsonNode value, StringBuilder output) {
        if (value.isObject()) {
            appendObject(value, output);
        } else if (value.isArray()) {
            appendArray(value, output);
        } else if (value.isTextual()) {
            JcsStringEscaper.append(value.asString(), output);
        } else if (value.isNumber()) {
            output.append(JcsNumberFormatter.format(value));
        } else if (value.isBoolean()) {
            output.append(value.booleanValue());
        } else if (value.isNull()) {
            output.append("null");
        } else {
            throw new IllegalArgumentException("Unsupported JSON node type: " + value.getNodeType());
        }
    }

    private static void appendObject(JsonNode value, StringBuilder output) {
        List<String> names = new ArrayList<>();
        value.properties().forEach(entry -> names.add(entry.getKey()));
        names.sort(Comparator.naturalOrder());
        output.append('{');
        boolean first = true;
        for (String name : names) {
            if (!first) {
                output.append(',');
            }
            JcsStringEscaper.append(name, output);
            output.append(':');
            appendValue(value.get(name), output);
            first = false;
        }
        output.append('}');
    }

    private static void appendArray(JsonNode value, StringBuilder output) {
        output.append('[');
        boolean first = true;
        for (JsonNode item : value) {
            if (!first) {
                output.append(',');
            }
            appendValue(item, output);
            first = false;
        }
        output.append(']');
    }

}
