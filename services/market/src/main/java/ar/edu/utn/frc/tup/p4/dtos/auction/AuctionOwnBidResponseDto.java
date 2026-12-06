package ar.edu.utn.frc.tup.p4.dtos.auction;

import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Answer to the student's own bid query (US-8396, Task-11470).
 * Phase-aware privacy: only the student's own bid is ever returned.
 *
 * @param bidId identity of the bid
 * @param auctionId auction the bid belongs to
 * @param status current bid status
 * @param amount confirmed total of the bid
 * @param holdId Accounting hold identifier, if granted
 * @param holdExpiresAt expiry of the Accounting hold, in UTC
 * @param createdAt bid creation timestamp
 * @param withdrawnAt withdrawal timestamp, if withdrawn
 */
@Schema(description = "Propia oferta del alumno en una subasta")
public record AuctionOwnBidResponseDto(
        @JsonProperty("bid_id") Long bidId,
        @JsonProperty("auction_id") UUID auctionId,
        @JsonProperty("status") AuctionBidStatus status,
        @JsonProperty("amount") BigDecimal amount,
        @JsonProperty("hold_id") String holdId,
        @JsonProperty("hold_expires_at") LocalDateTime holdExpiresAt,
        @JsonProperty("created_at") LocalDateTime createdAt,
        @JsonProperty("withdrawn_at") LocalDateTime withdrawnAt) {
}
