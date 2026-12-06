package ar.edu.utn.frc.tup.p4.dtos.manage;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.deser.std.StdDeserializer;
import tools.jackson.databind.exc.MismatchedInputException;

/**
 * Accepts integer JSON tokens for offer stock without coercion
 * or truncation.
 * Null values retain Jackson's default handling for optional stock fields.
 */
public class StrictStockDeserializer extends StdDeserializer<Integer> {

    /** Serialization identifier for this Jackson deserializer. */
    private static final long serialVersionUID = 1L;

    /** Creates the field-scoped HTTP stock deserializer. */
    public StrictStockDeserializer() {
        super(Integer.class);
    }

    /**
     * Reads an exact integer, rejecting fractions, exponents and values
     * outside the int range.
     *
     * @param parser HTTP JSON parser positioned on the stock value
     * @param context current deserialization context
     * @return the exact integer stock value
     */
    @Override
    public Integer deserialize(JsonParser parser, DeserializationContext context) {
        if (!parser.hasToken(JsonToken.VALUE_NUMBER_INT)) {
            throw new StockInputException(parser);
        }
        try {
            return Integer.valueOf(parser.getText());
        } catch (NumberFormatException ex) {
            StockInputException failure = new StockInputException(parser);
            failure.initCause(ex);
            throw failure;
        }
    }

    /**
     * Marker used by the HTTP advice to expose stock parsing failures
     * as field errors.
     */
    public static final class StockInputException extends MismatchedInputException {

        /** User-facing validation message without the submitted value. */
        public static final String MESSAGE = "El stock total debe ser un número entero entre 1 y 500.";

        /** Serialization identifier for this Jackson exception. */
        private static final long serialVersionUID = 1L;

        /**
         * Creates a stock parsing failure without echoing the submitted value.
         *
         * @param parser parser positioned on the invalid stock token
         */
        public StockInputException(JsonParser parser) {
            super(parser, MESSAGE, Integer.class);
        }
    }
}
