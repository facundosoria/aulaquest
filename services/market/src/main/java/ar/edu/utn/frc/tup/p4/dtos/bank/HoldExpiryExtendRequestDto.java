package ar.edu.utn.frc.tup.p4.dtos.bank;

import ar.edu.utn.frc.tup.p4.dtos.events.ExternalId;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.util.Objects;

/**
 * Command Mercado sends to Banco to request the expiration extension of all
 * pending unexpired holds for a collective goal (US-9477 T01 / Task-9551).
 * Carries {@code order_id}, {@code course_id} and the new expiration instant.
 * Correlation uses the envelope's {@code eventId}, resolved back to the
 * {@code GOAL} aggregate through the outbox row.
 *
 * @param orderId collective order UUID string ({@code goal.bankOrderId()})
 * @param courseId course cohort identifier the goal belongs to
 * @param newExpiresAt the requested new expiration instant in UTC
 */
public record HoldExpiryExtendRequestDto(
        @JsonProperty("order_id") String orderId,
        @JsonProperty("course_id") String courseId,
        @JsonProperty("new_expires_at")
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant newExpiresAt) {

    /**
     * Compact constructor validating the identifiers and timestamp per the
     * Accounting contract.
     *
     * @throws NullPointerException if an identifier or {@code newExpiresAt} is null
     * @throws IllegalArgumentException if an identifier is blank or exceeds
     *     Accounting limits
     */
    public HoldExpiryExtendRequestDto {
        ExternalId.requireOrderId(orderId);
        ExternalId.require("courseId", courseId);
        Objects.requireNonNull(newExpiresAt, "newExpiresAt must not be null");
    }
}
