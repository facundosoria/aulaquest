package ar.edu.utn.frc.tup.p4.dtos.manage;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.deser.std.StdDeserializer;
import tools.jackson.databind.exc.MismatchedInputException;

/**
 * Accepts integer JSON tokens for the publication duration in whole minutes
 * without coercion or truncation (Task #9331), like
 * {@link StrictCoinPriceDeserializer}. Null keeps Jackson's default handling:
 * it means "until the cohort ends".
 */
public class StrictPublicationDurationDeserializer extends StdDeserializer<Integer> {

    /** Serialization identifier for this Jackson deserializer. */
    private static final long serialVersionUID = 1L;

    /** Creates the field-scoped HTTP publication duration deserializer. */
    public StrictPublicationDurationDeserializer() {
        super(Integer.class);
    }

    /**
     * Reads an exact integer, rejecting fractions, exponents, strings,
     * booleans, objects, arrays and values outside the int range.
     *
     * @param parser HTTP JSON parser positioned on the duration value
     * @param context current deserialization context
     * @return the exact duration in minutes
     */
    @Override
    public Integer deserialize(JsonParser parser, DeserializationContext context) {
        if (!parser.hasToken(JsonToken.VALUE_NUMBER_INT) || parser.getNumberType() != JsonParser.NumberType.INT) {
            // The HTTP advice maps this marker to a validation-error on the field.
            throw new PublicationDurationInputException(parser);
        }
        return parser.getIntValue();
    }

    /**
     * Marker of a publication duration parsing failure; the HTTP advice
     * answers it as a {@code validation-error} on
     * {@code publicationDurationMinutes}, like the coin price.
     */
    public static final class PublicationDurationInputException extends MismatchedInputException {

        /** User-facing validation message without the submitted value. */
        public static final String MESSAGE =
                "La duración de la publicación debe ser un número entero de minutos, 0 o mayor.";

        /** Serialization identifier for this Jackson exception. */
        private static final long serialVersionUID = 1L;

        /**
         * Creates a duration parsing failure without echoing the submitted value.
         *
         * @param parser parser positioned on the invalid duration token
         */
        public PublicationDurationInputException(JsonParser parser) {
            super(parser, MESSAGE, Integer.class);
        }
    }
}
