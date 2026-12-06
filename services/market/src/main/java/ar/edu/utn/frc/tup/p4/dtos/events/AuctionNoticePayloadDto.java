package ar.edu.utn.frc.tup.p4.dtos.events;

import ar.edu.utn.frc.tup.p4.models.enums.AuctionCancelCause;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionClosedOutcome;
import ar.edu.utn.frc.tup.p4.models.enums.AuctionMode;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import lombok.Builder;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Payload of the auction notices published to {@code market.events}
 * (US-8395 / Task-11471), shared by the four types like
 * {@link GoalNotificationPayloadDto}.
 *
 * <p>Privacy by phase: it never carries a bid amount, a bidder other than
 * the recipients and the winner, a revision or a hold. Fields that do not
 * apply to a type are omitted.</p>
 *
 * @param auctionId        auction identifier
 * @param courseId         course cohort identifier
 * @param itemName         name of the auctioned item
 * @param mode             VISIBLE or BLIND (opening only)
 * @param startsAt         opening instant in UTC (opening only)
 * @param endsAt           closing instant in UTC (opening and outbid)
 * @param outcome          final outcome (closing only)
 * @param winnerUserId     winner, so the template tells won from lost
 *                         (closing with a sale only)
 * @param cancelCause      why the auction was cancelled (cancellation only)
 * @param recipientUserIds recipients, distinct and sorted
 */
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonPropertyOrder({
        "auction_id",
        "course_id",
        "item_name",
        "mode",
        "starts_at",
        "ends_at",
        "outcome",
        "winner_user_id",
        "cancel_cause",
        "recipient_user_ids"
})
public record AuctionNoticePayloadDto(
        @JsonProperty("auction_id")
        UUID auctionId,

        @JsonProperty("course_id")
        String courseId,

        @JsonProperty("item_name")
        String itemName,

        @JsonProperty("mode")
        AuctionMode mode,

        @JsonProperty("starts_at")
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant startsAt,

        @JsonProperty("ends_at")
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant endsAt,

        @JsonProperty("outcome")
        AuctionClosedOutcome outcome,

        @JsonProperty("winner_user_id")
        String winnerUserId,

        @JsonProperty("cancel_cause")
        AuctionCancelCause cancelCause,

        @JsonProperty("recipient_user_ids")
        List<String> recipientUserIds
) {
    /**
     * Compact constructor guaranteeing that {@code recipientUserIds} is never null.
     */
    @SuppressWarnings("PMD.UnusedAssignment")
    public AuctionNoticePayloadDto {
        recipientUserIds = recipientUserIds != null ? List.copyOf(recipientUserIds) : List.of();
    }
}
