package ar.edu.utn.frc.tup.p4.inline.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * JSON form of the answers and answer keys stored by the inline module. It
 * owns its mapper, so the stored shape never depends on the HTTP settings.
 */
final class InlineJson {

    /**
     * Mapper of the stored documents.
     */
    private static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
            .configure(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS, true);

    private InlineJson() {
    }

    /**
     * Writes a value as JSON.
     * @param value the value
     * @return its JSON form
     */
    static String write(Object value) {
        try {
            return MAPPER.writeValueAsString(value);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Could not write the inline document", failure);
        }
    }

    /**
     * Reads a value from JSON.
     * @param json the JSON form
     * @param type the type to read
     * @param <T> the type to read
     * @return the value
     */
    static <T> T read(String json, Class<T> type) {
        try {
            return MAPPER.readValue(json, type);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Could not read the inline document", failure);
        }
    }
}
