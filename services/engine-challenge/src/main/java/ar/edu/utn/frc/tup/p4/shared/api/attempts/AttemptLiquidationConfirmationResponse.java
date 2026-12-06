package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

/**
 * Accounting confirmation attached to one attempt history item.
 *
 * @param eventId Accounting event identity, deduplicates redeliveries
 * @param closureEventId Motor closure event applied by Accounting
 * @param receivedAt time Motor received the confirmation
 */
@Schema(description = "Accounting liquidation confirmation recorded for one attempt closure. "
        + "A confirmation proves Accounting applied the closure; "
        + "absence of a confirmation means no positive confirmation was recorded.")
@SuppressWarnings("PMD.CommentSize")
public record AttemptLiquidationConfirmationResponse(
        @Schema(description = "Accounting event identifier")
        @JsonProperty("event_id")
        UUID eventId,

        @Schema(description = "Motor closure event applied by Accounting")
        @JsonProperty("closure_event_id")
        UUID closureEventId,

        @Schema(description = "Time Motor received the confirmation")
        @JsonProperty("received_at")
        Instant receivedAt
) {
}
