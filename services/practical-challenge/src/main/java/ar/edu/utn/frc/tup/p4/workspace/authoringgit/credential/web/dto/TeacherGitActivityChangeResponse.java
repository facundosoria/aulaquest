package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * One field change of a lifecycle history entry.
 *
 * @param field changed field
 * @param oldValue previous value, or {@code null}
 * @param newValue new value, or {@code null}
 */
public record TeacherGitActivityChangeResponse(
        @JsonProperty("field") String field,
        @JsonProperty("old_value") String oldValue,
        @JsonProperty("new_value") String newValue) {
}
