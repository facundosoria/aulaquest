package ar.edu.utn.frc.tup.p4.dtos.common;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.deser.std.StdDeserializer;
import tools.jackson.databind.exc.MismatchedInputException;

/**
 * Reads an exact JSON integer into an {@link Integer}, rejecting fractions,
 * quoted numbers and values outside the {@code int} range instead of
 * truncating or coercing them. Null keeps Jackson's default handling.
 */
public class StrictIntegerDeserializer extends StdDeserializer<Integer> {

    /** Serialization identifier for this Jackson deserializer. */
    private static final long serialVersionUID = 1L;

    /** Message of the mismatch reported for a non-integer value. */
    public static final String MESSAGE = "Debe ser un número entero.";

    /** Creates the field-scoped strict integer deserializer. */
    public StrictIntegerDeserializer() {
        super(Integer.class);
    }

    /**
     * Reads an exact integer or reports a mismatch on the current field.
     *
     * @param parser JSON parser positioned on the value
     * @param context current deserialization context
     * @return the exact integer
     */
    @Override
    public Integer deserialize(JsonParser parser, DeserializationContext context) {
        if (!parser.hasToken(JsonToken.VALUE_NUMBER_INT)
                || parser.getNumberType() != JsonParser.NumberType.INT) {
            throw MismatchedInputException.from(parser, Integer.class, MESSAGE);
        }
        return parser.getIntValue();
    }
}
