package ar.edu.utn.frc.tup.p4.reporting.dtos.notices;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Result of a manual notice: notice id, instant and replay status.
 */
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Manual notice result.")
public class ManualNoticeResultDto {

    /** Identifier of the notice. */
    @JsonProperty("notice_id")
    @Schema(description = "Notice identifier")
    private UUID noticeId;

    /** Instant the notice was accepted. */
    @JsonProperty("created_at")
    @Schema(description = "Instant the notice was accepted (ISO-8601 UTC)")
    private OffsetDateTime createdAt;

    /** Whether the request reused an existing idempotency key. */
    @JsonProperty("replayed")
    @Schema(description = "True when the idempotency key already existed")
    private boolean replayed;
}
