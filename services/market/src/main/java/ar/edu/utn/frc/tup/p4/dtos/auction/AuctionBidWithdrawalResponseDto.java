package ar.edu.utn.frc.tup.p4.dtos.auction;

import ar.edu.utn.frc.tup.p4.models.enums.AuctionBidStatus;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Answer to the voluntary withdrawal of a confirmed bid (US-8395,
 * Task-8413). A withdrawn bid keeps its hold until Accounting releases it, so
 * {@code refundPending} tells the client whether the coins are already back.
 * The withdrawal stores no timestamp of its own: {@code withdrawnAt} is the
 * server instant of this answer, which keeps an idempotent replay answering
 * the current state of the bid.
 *
 * @param bidId identity of the withdrawn bid
 * @param auctionId auction the bid belongs to
 * @param status current bid status, {@code WITHDRAWN} while the refund is
 *               pending and {@code RELEASED} once the hold was released
 * @param amount confirmed total of the withdrawn bid
 * @param refundPending whether the hold release is still in flight
 * @param withdrawnAt instant of this answer on the server clock
 */
@Schema(description = "Retiro de una oferta confirmada de subasta")
public record AuctionBidWithdrawalResponseDto(
        @JsonProperty("bid_id") Long bidId,
        @JsonProperty("auction_id") UUID auctionId,
        @JsonProperty("status") AuctionBidStatus status,
        @JsonProperty("amount") BigDecimal amount,
        @JsonProperty("refund_pending") boolean refundPending,
        @JsonProperty("withdrawn_at") LocalDateTime withdrawnAt) {
}
