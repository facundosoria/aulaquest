package ar.edu.utn.frc.tup.p4.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Result of an import step reported by the frontend orchestrator.
 *
 * @param service service that executed the step, for example {@code engine}
 * @param resourceId identifier created by the step
 * @param status PENDING, COMPLETED, FAILED or SKIPPED
 * @param errorCode stable error code when the step failed
 */
public record CourseImportStepRequestDto(
        String service,
        @JsonProperty("resource_id") String resourceId,
        String status,
        @JsonProperty("error_code") String errorCode) {
}
