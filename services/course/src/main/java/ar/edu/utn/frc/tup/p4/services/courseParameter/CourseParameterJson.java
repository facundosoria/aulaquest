package ar.edu.utn.frc.tup.p4.services.courseParameter;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

/** Explicit JSON conversion used by parameter persistence across H2 and PostgreSQL. */
@SuppressWarnings("PMD.CommentRequired")
public final class CourseParameterJson {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private CourseParameterJson() {
    }

    public static String write(Object value) {
        try {
            return MAPPER.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Course parameter value cannot be serialized", exception);
        }
    }

    public static Object read(String value) {
        try {
            return MAPPER.readValue(value, Object.class);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Stored course parameter value is invalid JSON", exception);
        }
    }
}
