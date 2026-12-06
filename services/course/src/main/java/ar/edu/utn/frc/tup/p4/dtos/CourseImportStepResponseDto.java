package ar.edu.utn.frc.tup.p4.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * State of one expected import step.
 *
 * @param stepKey step key, for example {@code challenge:d1}
 * @param service service that executes the step
 * @param resourceId identifier created by the step
 * @param status PENDING, COMPLETED, FAILED or SKIPPED
 * @param errorCode stable error code when the step failed
 */
public record CourseImportStepResponseDto(
        @JsonProperty("step_key") String stepKey,
        String service,
        @JsonProperty("resource_id") String resourceId,
        String status,
        @JsonProperty("error_code") String errorCode) {
}
