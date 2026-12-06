package ar.edu.utn.frc.tup.p4.dtos.orders;

import ar.edu.utn.frc.tup.p4.models.enums.OrderRejectionReason;

import java.util.Objects;

/**
 * Immutable seam value carrying a typed rejection reason and its resolved
 * student-facing message, embeddable unchanged in a future SSE terminal
 * frame or 422 body.
 *
 * @param reason typed rejection reason
 * @param message student-facing Spanish text resolved for that reason
 */
public record OrderRejectionDto(OrderRejectionReason reason, String message) {

    /**
     * Compact canonical constructor validating both components.
     *
     * @throws NullPointerException if reason is null
     * @throws IllegalArgumentException if message is null or blank
     */
    public OrderRejectionDto {
        Objects.requireNonNull(reason, "reason must not be null");
        if (message == null || message.isBlank()) {
            throw new IllegalArgumentException("message must not be null or blank");
        }
    }
}
