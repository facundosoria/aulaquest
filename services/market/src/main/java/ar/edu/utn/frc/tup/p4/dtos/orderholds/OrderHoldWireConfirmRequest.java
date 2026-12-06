package ar.edu.utn.frc.tup.p4.dtos.orderholds;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.UUID;

/**
 * Wire request body for
 * {@code POST /api/accounting/holds/{holdId}/confirm}.
 *
 * @param requestId idempotency key
 * @param settlement optional settlement strategy
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record OrderHoldWireConfirmRequest(
        @JsonProperty("request_id") UUID requestId,
        @JsonProperty("settlement") String settlement
) {
}
