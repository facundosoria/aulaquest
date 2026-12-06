package ar.edu.utn.frc.tup.p4.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * State of a course import, or the outcome of a dry run.
 *
 * @param importId import identifier
 * @param cohortId created cohort; null on a dry run
 * @param courseBaseId subject used or created; null on a dry run that would create it
 * @param status IN_PROGRESS, INCOMPLETE, COMPLETED, or VALID/INVALID on a dry run
 * @param valid whether the document passed validation
 * @param violations validation failures, empty when valid
 * @param payloadHash SHA-256 of the canonical document
 * @param payload canonical document
 * @param sectionIds unit and section ref to section identifier
 * @param materialIds material ref to content identifier
 * @param steps recorded steps
 * @param expectedSteps step keys required to complete the import
 * @param lastErrorCode code of a failed creation, or null
 * @param createdByAgent whether an AI agent created the import; the document is never sent to an agent
 */
public record CourseImportResponseDto(
        @JsonProperty("import_id") UUID importId,
        @JsonProperty("cohort_id") UUID cohortId,
        @JsonProperty("course_base_id") UUID courseBaseId,
        String status,
        Boolean valid,
        List<CourseImportViolationDto> violations,
        @JsonProperty("payload_hash") String payloadHash,
        Map<String, Object> payload,
        @JsonProperty("section_ids") Map<String, UUID> sectionIds,
        @JsonProperty("material_ids") Map<String, UUID> materialIds,
        List<CourseImportStepResponseDto> steps,
        @JsonProperty("expected_steps") List<String> expectedSteps,
        @JsonProperty("last_error_code") String lastErrorCode,
        @JsonProperty("created_by_agent") boolean createdByAgent) {
}
