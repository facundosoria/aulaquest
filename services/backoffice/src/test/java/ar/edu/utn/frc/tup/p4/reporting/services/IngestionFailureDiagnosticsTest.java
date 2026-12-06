package ar.edu.utn.frc.tup.p4.reporting.services;

import ar.edu.utn.frc.tup.p4.reporting.dtos.events.ChallengeCompletedPayload;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.sql.SQLException;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("unit")
class IngestionFailureDiagnosticsTest {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private static final String SENSITIVE = "alumno@example.com";

    @Test
    @DisplayName("A value of the wrong type keeps the class and the field path, never the value")
    void describe_invalidFormat_keepsFieldPathWithoutTheValue() {
        // GIVEN
        String json = "{\"tiempo_resolucion_segundos\":\"" + SENSITIVE + "\"}";
        JsonProcessingException error = assertThrows(JsonProcessingException.class,
                () -> OBJECT_MAPPER.readValue(json, ChallengeCompletedPayload.class));

        // WHEN
        String diagnostic = IngestionFailureDiagnostics.describe(error);

        // THEN
        assertTrue(error.getMessage().contains(SENSITIVE), "the raw Jackson message quotes the value");
        assertFalse(diagnostic.contains(SENSITIVE));
        assertTrue(diagnostic.startsWith("InvalidFormatException at tiempo_resolucion_segundos (line 1, column "),
                diagnostic);
    }

    @Test
    @DisplayName("A JSON that does not parse keeps the class and the position, never the text around it")
    void describe_parseError_keepsPositionWithoutTheText() {
        // GIVEN
        JsonProcessingException error = assertThrows(JsonProcessingException.class,
                () -> OBJECT_MAPPER.readTree("{\"student\":\"" + SENSITIVE + "\" oops}"));

        // WHEN
        String diagnostic = IngestionFailureDiagnostics.describe(error);

        // THEN
        assertFalse(diagnostic.contains(SENSITIVE));
        assertFalse(diagnostic.contains("oops"));
        assertTrue(diagnostic.startsWith("JsonParseException (line 1, column "), diagnostic);
    }

    @Test
    @DisplayName("A map key that is not a plain field name is hidden from the path")
    void describe_unsafeFieldName_isHidden() {
        // GIVEN
        String json = "{\"" + SENSITIVE + "\":\"not-a-number\"}";
        JsonProcessingException error = assertThrows(JsonProcessingException.class,
                () -> OBJECT_MAPPER.readValue(json, OBJECT_MAPPER.getTypeFactory()
                        .constructMapType(Map.class, String.class, Integer.class)));

        // WHEN
        String diagnostic = IngestionFailureDiagnostics.describe(error);

        // THEN
        assertFalse(diagnostic.contains(SENSITIVE));
        assertTrue(diagnostic.contains(" at ?"), diagnostic);
    }

    @Test
    @DisplayName("A list element is named by its index")
    void describe_listElement_isNamedByIndex() {
        // GIVEN
        JsonProcessingException error = assertThrows(JsonProcessingException.class,
                () -> OBJECT_MAPPER.readValue("{\"values\":[1,\"x\"]}", Values.class));

        // WHEN
        String diagnostic = IngestionFailureDiagnostics.describe(error);

        // THEN
        assertTrue(diagnostic.contains(" at values.[1]"), diagnostic);
    }

    @Test
    @DisplayName("A SQL failure keeps its SQLState, never the values quoted by the driver")
    void describe_sqlException_keepsSqlState() {
        // GIVEN
        SQLException error = new SQLException("Key (student_id)=(" + SENSITIVE + ") already exists", "23505");

        // WHEN
        String diagnostic = IngestionFailureDiagnostics.describe(error);

        // THEN
        assertEquals("SQLException (SQLState 23505)", diagnostic);
    }

    @Test
    @DisplayName("Any other failure keeps only its class")
    void describe_otherException_keepsOnlyItsClass() {
        assertEquals("IllegalStateException",
                IngestionFailureDiagnostics.describe(new IllegalStateException(SENSITIVE)));
        assertEquals("SQLException", IngestionFailureDiagnostics.describe(new SQLException(SENSITIVE)));
    }

    @Test
    @DisplayName("No failure, no diagnostic")
    void describe_null_returnsNull() {
        assertNull(IngestionFailureDiagnostics.describe(null));
    }

    /** Target of the list test. */
    record Values(List<Integer> values) {
    }
}
