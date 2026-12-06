package ar.edu.utn.frc.tup.p4.dtos.accounting;

import ar.edu.utn.frc.tup.p4.dtos.events.ExternalId;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/**
 * Accounting reply payload confirming item revocation (US-7697 T05).
 * Market assumption pending Accounting ratification.
 *
 * @param correlationId command event identifier of ITEM_REVOKE_REQUESTED
 * @param orderId canonical external order UUID
 * @param studentId account student identifier
 * @param courseId account course identifier
 * @param revokedItemCount number of items revoked (0 represents idempotent
 *     nothing-to-revoke)
 */
public record ItemRevokedPayloadDto(
        @JsonProperty("correlation_id") String correlationId,
        @JsonProperty("order_id") String orderId,
        @JsonProperty("student_id") String studentId,
        @JsonProperty("course_id") String courseId,
        @JsonProperty("revoked_item_count") int revokedItemCount) {

    /**
     * Validates required identities and count.
     */
    public ItemRevokedPayloadDto {
        ExternalId.require("correlationId", correlationId);
        ExternalId.requireOrderId(orderId);
        if (!UUID.fromString(orderId).toString().equalsIgnoreCase(orderId)) {
            throw new IllegalArgumentException("orderId must be a canonical UUID");
        }
        ExternalId.require("studentId", studentId);
        ExternalId.require("courseId", courseId);
        if (revokedItemCount < 0) {
            throw new IllegalArgumentException("revokedItemCount must not be negative");
        }
    }
}
