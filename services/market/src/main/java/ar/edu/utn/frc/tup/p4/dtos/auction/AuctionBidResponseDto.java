package ar.edu.utn.frc.tup.p4.dtos.auction;

import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidAttemptStatus;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Stable response returned when a bid attempt is accepted or replayed.
 * @param attemptId persisted attempt identity
 * @param auctionId auction receiving the attempt
 * @param status current attempt status
 * @param requestedTotalAmount requested total amount
 * @param sealedPhase whether the admission used sealed rules
 * @param createdAt stable creation timestamp
 */
@Schema(description = "Intento pendiente de oferta registrado")
public record AuctionBidResponseDto(
        @JsonProperty("attempt_id") Long attemptId,
        @JsonProperty("auction_id") UUID auctionId,
        @JsonProperty("status") AuctionBidAttemptStatus status,
        @JsonProperty("requested_total_amount") BigDecimal requestedTotalAmount,
        @JsonProperty("sealed_phase") boolean sealedPhase,
        @JsonProperty("created_at") LocalDateTime createdAt) {
}
