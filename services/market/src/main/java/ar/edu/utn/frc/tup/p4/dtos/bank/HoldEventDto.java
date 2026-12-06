package ar.edu.utn.frc.tup.p4.dtos.bank;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Wire payload Banco answers with on {@code accounting.holds.events}
 * (US-138 T07, design KD9/KD10). Flat shape covering every outcome,
 * discriminated by the enclosing envelope's {@code eventType} rather than a
 * sealed hierarchy, mirroring {@code ItemProvisionEventDto}.
 *
 * @param correlationId the originating command's envelope {@code eventId} (D5)
 * @param holdId Banco-issued hold identifier
 * @param expiresAt instant the hold expires ({@code HOLD_CREATED} only)
 * @param reason raw Banco rejection/failure code ({@code HOLD_REJECTED} only)
 * @param message raw rejection/failure detail ({@code HOLD_REJECTED} only)
 * @param amount the amount debited ({@code HOLD_CONFIRMED} only)
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record HoldEventDto(
        @JsonProperty("correlation_id") String correlationId,
        @JsonProperty("hold_id") String holdId,
        @JsonProperty("expires_at") Instant expiresAt,
        @JsonProperty("reason") String reason,
        @JsonProperty("message") String message,
        @JsonProperty("amount") BigDecimal amount) {
}
