package ar.edu.utn.frc.tup.p4.dtos.common;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.deser.std.StdDeserializer;
import tools.jackson.databind.exc.MismatchedInputException;

/**
 * Reads an exact JSON integer into a {@link Long}, rejecting fractions,
 * quoted numbers and values outside the {@code long} range instead of
 * truncating or coercing them. Null keeps Jackson's default handling.
 */
public class StrictLongDeserializer extends StdDeserializer<Long> {

    /** Serialization identifier for this Jackson deserializer. */
    private static final long serialVersionUID = 1L;

    /** Creates the field-scoped strict long deserializer. */
    public StrictLongDeserializer() {
        super(Long.class);
    }

    /**
     * Reads an exact integer or reports a mismatch on the current field.
     *
     * @param parser JSON parser positioned on the value
     * @param context current deserialization context
     * @return the exact long value
     */
    @Override
    public Long deserialize(JsonParser parser, DeserializationContext context) {
        if (!parser.hasToken(JsonToken.VALUE_NUMBER_INT)
                || parser.getNumberType() == JsonParser.NumberType.BIG_INTEGER) {
            throw MismatchedInputException.from(parser, Long.class, StrictIntegerDeserializer.MESSAGE);
        }
        return parser.getLongValue();
    }
}
