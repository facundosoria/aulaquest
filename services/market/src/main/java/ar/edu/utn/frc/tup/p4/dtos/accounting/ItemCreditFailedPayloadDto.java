package ar.edu.utn.frc.tup.p4.dtos.accounting;

import ar.edu.utn.frc.tup.p4.dtos.events.ExternalId;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Accounting failure event payload when an item credit fails (US-7697 T05).
 * Market assumption pending Accounting ratification.
 *
 * @param studentId account student identifier
 * @param courseId account course identifier
 * @param sourceReferenceId canonical external order UUID (orderRef)
 *     or numeric fallback
 * @param reason Accounting failure reason code, read through
 *     {@link ar.edu.utn.frc.tup.p4.models.enums.ItemCreditFailureReason}
 * @param message informative failure message
 */
public record ItemCreditFailedPayloadDto(
        @JsonProperty("student_id") String studentId,
        @JsonProperty("course_id") String courseId,
        @JsonProperty("source_reference_id") String sourceReferenceId,
        String reason,
        String message) {

    /**
     * Validates required identities and reason code.
     */
    public ItemCreditFailedPayloadDto {
        ExternalId.require("studentId", studentId);
        ExternalId.require("courseId", courseId);
        ExternalId.require("sourceReferenceId", sourceReferenceId);
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("reason must not be blank");
        }
    }
}
