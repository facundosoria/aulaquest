package ar.edu.utn.frc.tup.p4.administration.entities;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import lombok.NoArgsConstructor;

/**
 * Symmetric JSON converter of the free-form parameter value: serializes any
 * {@code Object} (number, text, map, list) to its JSON text and parses it back
 * into the same Java shape. With {@code Object} and {@code @JdbcTypeCode(JSON)}
 * alone, Hibernate read the jsonb column as text and could not write a plain
 * {@code Integer} back; the converter keeps read and write symmetric on both
 * PostgreSQL and H2.
 */
@Converter
@NoArgsConstructor
public class JsonValueConverter implements AttributeConverter<Object, String> {

    /** Jackson used to serialize and parse the value. */
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    /**
     * Serializes the value to its JSON text.
     *
     * @param attribute the value, or null
     * @return the JSON text, or null
     */
    @Override
    public String convertToDatabaseColumn(Object attribute) {
        if (attribute == null) {
            return null;
        }
        try {
            return OBJECT_MAPPER.writeValueAsString(attribute);
        } catch (JsonProcessingException serialization) {
            throw new IllegalArgumentException("Cannot serialize the parameter value", serialization);
        }
    }

    /**
     * Parses the JSON text back into its Java shape.
     *
     * @param dbData the JSON text, or null
     * @return the value, or null
     */
    @Override
    public Object convertToEntityAttribute(String dbData) {
        if (dbData == null) {
            return null;
        }
        try {
            return OBJECT_MAPPER.readValue(dbData, Object.class);
        } catch (JsonProcessingException parsing) {
            throw new IllegalArgumentException("Cannot parse the parameter value", parsing);
        }
    }
}
