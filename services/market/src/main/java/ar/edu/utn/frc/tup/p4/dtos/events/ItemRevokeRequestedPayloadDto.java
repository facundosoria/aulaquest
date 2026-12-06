package ar.edu.utn.frc.tup.p4.dtos.events;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import java.util.UUID;

/**
 * Market-side revocation contract pending Accounting ratification.
 *
 * @param correlationId command event identifier, filled by the client
 * @param orderId canonical external order UUID
 * @param studentId account student identifier
 * @param courseId account course identifier
 * @param revokeReason compensation cause
 */
@JsonPropertyOrder({"correlation_id", "order_id", "student_id", "course_id", "revoke_reason"})
public record ItemRevokeRequestedPayloadDto(
        @JsonProperty("correlation_id") String correlationId,
        @JsonProperty("order_id") String orderId,
        @JsonProperty("student_id") String studentId,
        @JsonProperty("course_id") String courseId,
        @JsonProperty("revoke_reason") String revokeReason) {

    /**
     * Validates the frozen command identity and compensation reason.
     */
    public ItemRevokeRequestedPayloadDto {
        ExternalId.requireOrderId(orderId);
        if (!UUID.fromString(orderId).toString().equalsIgnoreCase(orderId)) {
            throw new IllegalArgumentException("orderId must be a canonical UUID");
        }
        ExternalId.require("studentId", studentId);
        ExternalId.require("courseId", courseId);
        if (!"PURCHASE_NOT_COMPLETED".equals(revokeReason)) {
            throw new IllegalArgumentException("revokeReason must be PURCHASE_NOT_COMPLETED");
        }
    }
}
