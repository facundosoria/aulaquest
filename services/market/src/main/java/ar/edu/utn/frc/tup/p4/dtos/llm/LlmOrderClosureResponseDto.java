package ar.edu.utn.frc.tup.p4.dtos.llm;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

/**
 * Response body returned by LLM on order closure
 * (contract {@code b8-candidate-1} / tpi-llm#434).
 *
 * @param orderId external order reference
 * @param reservationId opaque reservation identifier
 * @param state terminal order state (e.g. {@code CLOSED_UNDELIVERED})
 * @param closedAt timestamp when the order was closed in LLM
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record LlmOrderClosureResponseDto(
        @JsonProperty(LlmOrderClosureConstants.FIELD_ORDER_ID) UUID orderId,
        @JsonProperty(LlmOrderClosureConstants.FIELD_RESERVATION_ID) UUID reservationId,
        @JsonProperty(LlmOrderClosureConstants.FIELD_STATE) String state,
        @JsonProperty(LlmOrderClosureConstants.FIELD_CLOSED_AT) Instant closedAt
) {
    /**
     * Converts {@link #closedAt()} to a {@link LocalDateTime} in UTC
     * for domain evidence.
     *
     * @return closure timestamp as LocalDateTime in UTC, or {@code null} if absent
     */
    public LocalDateTime closedAtAsLocalDateTime() {
        return closedAt != null ? LocalDateTime.ofInstant(closedAt, ZoneOffset.UTC) : null;
    }
}
