package ar.edu.utn.frc.tup.p4.dtos.bank;

import ar.edu.utn.frc.tup.p4.models.enums.BankHoldStatus;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Banco's answer to a hold-status query
 * ({@code GET /api/accounting/holds/{holdId}} →
 * {@code CoinHoldStatusResponseDto}, read-only, contingency only).
 *
 * @param holdId Banco-issued identifier of the queried hold
 * @param orderId Mercado order identifier, Banco wire format (as in
 *                {@link BankHoldRequestDto})
 * @param orderType raw Banco order-type wire value, unmapped to any Mercado
 *                   enum
 * @param amount the held amount
 * @param status typed hold status, resolved via
 *               {@link BankHoldStatus#fromWireCode(String)}
 * @param expiresAt instant at which the hold expires (or expired)
 * @param releaseReason raw Banco release-reason wire value, nullable,
 *                       unmapped to any Mercado enum
 */
public record BankHoldStatusResponseDto(
        @JsonProperty("hold_id") String holdId,
        @JsonProperty("order_id") String orderId,
        @JsonProperty("order_type") String orderType,
        @JsonProperty("amount") BigDecimal amount,
        @JsonProperty("status") BankHoldStatus status,
        @JsonProperty("expires_at") Instant expiresAt,
        @JsonProperty("release_reason") String releaseReason) {
}
