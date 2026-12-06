package ar.edu.utn.frc.tup.p4.dtos.manage;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.deser.std.StdDeserializer;
import tools.jackson.databind.exc.MismatchedInputException;

/**
 * Accepts integer JSON tokens for offer coin prices without coercion
 * or truncation.
 * Null values retain Jackson's default handling for optional price fields.
 */
public class StrictCoinPriceDeserializer extends StdDeserializer<Integer> {

    /** Serialization identifier for this Jackson deserializer. */
    private static final long serialVersionUID = 1L;

    /** Creates the field-scoped HTTP coin price deserializer. */
    public StrictCoinPriceDeserializer() {
        super(Integer.class);
    }

    /**
     * Reads an exact integer, rejecting fractions, exponents and values
     * outside the int range.
     *
     * @param parser HTTP JSON parser positioned on the price value
     * @param context current deserialization context
     * @return the exact integer coin price
     */
    @Override
    public Integer deserialize(JsonParser parser, DeserializationContext context) {
        if (!parser.hasToken(JsonToken.VALUE_NUMBER_INT)) {
            throw new CoinPriceInputException(parser);
        }
        try {
            return Integer.valueOf(parser.getText());
        } catch (NumberFormatException ex) {
            CoinPriceInputException failure = new CoinPriceInputException(parser);
            failure.initCause(ex);
            throw failure;
        }
    }

    /**
     * Marker used by the HTTP advice to expose coin price parsing failures
     * as field errors.
     */
    public static final class CoinPriceInputException extends MismatchedInputException {

        /** User-facing validation message without the submitted value. */
        public static final String MESSAGE = "El precio debe ser un número entero entre 1 y 999.999 monedas.";

        /** Serialization identifier for this Jackson exception. */
        private static final long serialVersionUID = 1L;

        /**
         * Creates a price parsing failure without echoing the submitted value.
         *
         * @param parser parser positioned on the invalid price token
         */
        public CoinPriceInputException(JsonParser parser) {
            super(parser, MESSAGE, Integer.class);
        }
    }
}
