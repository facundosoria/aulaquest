package ar.edu.utn.frc.tup.p4.reporting.services;

import com.fasterxml.jackson.core.JsonLocation;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonMappingException;

import java.sql.SQLException;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

// The messages of Jackson and of the JDBC driver quote the values they could
// not use ("Cannot deserialize value of type int from String
// \"alumno@example.com\"", "Key (student_id)=(...) already exists"), and a
// payload may carry student data. Only what describes the failure without the
// record is kept: the exception class, the path of field names, the position
// in the JSON and the SQLState.
/**
 * Safe diagnostic of an ingestion failure (ingestion monitor, V155): what is
 * stored in {@code ingestion_failure.detail} and shown by the monitor, never a
 * value of the record.
 */
public final class IngestionFailureDiagnostics {

    // An email, a name with spaces or any other value used as a map key
    // does not match, so it is never copied into the path.
    /** Field names copied into the path as they are. */
    private static final Pattern SAFE_FIELD_NAME = Pattern.compile("[A-Za-z0-9_]{1,64}");

    /** Path segment of a field name that is not safe to copy. */
    private static final String HIDDEN_FIELD = "?";

    private IngestionFailureDiagnostics() {
    }

    /**
     * Describes a failure by its class, field path, JSON position or SQLState.
     *
     * @param error what failed, may be null
     * @return the diagnostic, null when there is no error
     */
    public static String describe(Throwable error) {
        if (error == null) {
            return null;
        }
        StringBuilder diagnostic = new StringBuilder(error.getClass().getSimpleName());
        if (error instanceof JsonMappingException mapping && !mapping.getPath().isEmpty()) {
            diagnostic.append(" at ").append(pathOf(mapping.getPath()));
        }
        if (error instanceof JsonProcessingException processing && processing.getLocation() != null) {
            JsonLocation location = processing.getLocation();
            diagnostic.append(" (line ").append(location.getLineNr())
                    .append(", column ").append(location.getColumnNr()).append(')');
        }
        if (error instanceof SQLException sql && sql.getSQLState() != null) {
            diagnostic.append(" (SQLState ").append(sql.getSQLState()).append(')');
        }
        return diagnostic.toString();
    }

    private static String pathOf(List<JsonMappingException.Reference> path) {
        return path.stream()
                .map(IngestionFailureDiagnostics::segmentOf)
                .collect(Collectors.joining("."));
    }

    private static String segmentOf(JsonMappingException.Reference reference) {
        String fieldName = reference.getFieldName();
        if (fieldName != null) {
            return SAFE_FIELD_NAME.matcher(fieldName).matches() ? fieldName : HIDDEN_FIELD;
        }
        return reference.getIndex() >= 0 ? "[" + reference.getIndex() + "]" : HIDDEN_FIELD;
    }
}
