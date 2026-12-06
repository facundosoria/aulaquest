package ar.edu.utn.frc.tup.p4.dtos;

import lombok.NoArgsConstructor;
import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

/**
 * Reads a boolean field only from a JSON true or false; strings, numbers,
 * objects and arrays are rejected instead of being coerced.
 */
@NoArgsConstructor
public class StrictBooleanDeserializer extends ValueDeserializer<Boolean> {

    /**
     * Deserializes a JSON boolean, keeping null when the field is explicitly null.
     *
     * @param parser current JSON parser
     * @param context deserialization context
     * @return the boolean value, or null for an explicit JSON null
     * @throws JacksonException when the token is not a JSON boolean or null
     */
    @Override
    public Boolean deserialize(JsonParser parser, DeserializationContext context) throws JacksonException {
        JsonToken token = parser.currentToken();
        if (token == JsonToken.VALUE_TRUE) {
            return Boolean.TRUE;
        }
        if (token == JsonToken.VALUE_FALSE) {
            return Boolean.FALSE;
        }
        if (token == JsonToken.VALUE_NULL) {
            return null;
        }
        return context.reportInputMismatch(Boolean.class, "authoring_enabled must be a JSON boolean");
    }
}
