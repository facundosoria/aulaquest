package ar.edu.utn.frc.tup.p4.dtos.auction;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * Documented body of a draft scheduling (US-8394 T02, Task-8409). The endpoint
 * reads the raw JSON to reject unknown fields, so this class only describes
 * the contract.
 */
@Getter
@NoArgsConstructor
@Setter
@Schema(name = "AuctionScheduleRequestDto", description = "Schedules a complete draft for a future opening")
public class AuctionScheduleRequestDto {

    /** Future opening time; the whole auction must end before the cohort cutoff. */
    @JsonProperty("scheduled_start_at")
    @Schema(description = "Opening time, ISO-8601 local date-time, strictly in the future",
            example = "2026-10-25T09:00:00", requiredMode = Schema.RequiredMode.REQUIRED)
    private LocalDateTime scheduledStartAt;

    /** Version of the auction last read by the client. */
    @JsonProperty("version")
    @Schema(description = "Version last read; a mismatch answers 409", example = "0",
            requiredMode = Schema.RequiredMode.REQUIRED)
    private Long version;
}
