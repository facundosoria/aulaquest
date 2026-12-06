package ar.edu.utn.frc.tup.p4.workspace.web.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Pending execution of one save; content has not been committed.
 * @param operationId identifier to resume the same save
 * @param validationId execution to poll
 */
public record TemplateSavePendingResponse(
        @JsonProperty("operation_id") String operationId,
        @JsonProperty("validation_id") String validationId) {
}
