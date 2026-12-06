package ar.edu.utn.frc.tup.p4.dtos.orderholds;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Wire response body for Accounting's synchronous coin hold endpoints
 * ({@code POST /api/accounting/courses/{courseId}/coin-holds} and
 * {@code POST /api/accounting/holds/{holdId}/confirm}).
 *
 * @param holdId hold UUID
 * @param orderId order UUID
 * @param orderType order type string
 * @param status hold status (e.g. {@code PENDING}, {@code COMMITTED})
 * @param amount coin amount
 * @param expiresAt hold expiration instant, or {@code null} on confirmation
 * @param studentId student identifier
 * @param courseId course identifier
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record OrderHoldWireResponse(
        @JsonProperty("hold_id") UUID holdId,
        @JsonProperty("order_id") UUID orderId,
        @JsonProperty("order_type") String orderType,
        @JsonProperty("status") String status,
        @JsonProperty("amount") BigDecimal amount,
        @JsonProperty("expires_at") Instant expiresAt,
        @JsonProperty("student_id") String studentId,
        @JsonProperty("course_id") String courseId
) {
}
