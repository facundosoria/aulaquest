package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Accounting rejection incident attached to one attempt history item.
 *
 * @param eventId Accounting event identity, deduplicates redeliveries
 * @param closureEventId Motor closure event rejected by Accounting
 * @param reason Accounting business rejection reason
 * @param invalidFields rejected fields, present only for INVALID_PAYLOAD
 * @param receivedAt time Motor received the rejection
 */
@Schema(description = "Accounting liquidation rejection recorded for one attempt closure. "
        + "A rejection proves Accounting rejected the closure; "
        + "absence of a rejection is not a confirmed settlement.")
@SuppressWarnings("PMD.CommentSize")
public record AttemptLiquidationRejectionResponse(
        @Schema(description = "Accounting event identifier")
        @JsonProperty("event_id")
        UUID eventId,

        @Schema(description = "Motor closure event rejected by Accounting")
        @JsonProperty("closure_event_id")
        UUID closureEventId,

        @Schema(description = "Accounting business rejection reason")
        String reason,

        @Schema(description = "Rejected fields, present only for INVALID_PAYLOAD")
        @JsonProperty("invalid_fields")
        List<String> invalidFields,

        @Schema(description = "Time Motor received the rejection")
        @JsonProperty("received_at")
        Instant receivedAt
) {
}
