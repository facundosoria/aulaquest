package ar.edu.utn.frc.tup.p4.reporting.dtos.alerts;

import ar.edu.utn.frc.tup.p4.reporting.entities.ManualAlertRecipients;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * A manual alert as the Backoffice lists it (#11865).
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Manual alert and the notices it queued.")
public class ManualAlertResponseDto {

    /** Identifier of the alert. */
    @Schema(description = "Alert identifier")
    private UUID id;

    /** Course whose students received it. */
    @JsonProperty("course_id")
    @Schema(description = "Course identifier")
    private String courseId;

    /** Title shown in the list. */
    @Schema(description = "Title shown in the Backoffice alert list")
    private String title;

    /** Body every student received. */
    @Schema(description = "Notice body each student received")
    private String message;

    /** Whether the whole course or chosen students received it. */
    @Schema(description = "ALL_COURSE or SELECTED")
    private ManualAlertRecipients recipients;

    /** Number of student notices queued. */
    @JsonProperty("notices_count")
    @Schema(description = "Number of student notices queued for Notifications")
    private int noticesCount;

    /** User who created it. */
    @JsonProperty("created_by")
    @Schema(description = "User who created the alert")
    private String createdBy;

    /** Instant it was created and its notices queued. */
    @JsonProperty("created_at")
    @Schema(description = "Instant the alert was created and its notices queued (ISO-8601 UTC)")
    private OffsetDateTime createdAt;

    /** Whether the request reused an existing idempotency key. */
    @Schema(description = "True when the Idempotency-Key already existed and nothing new was sent")
    private boolean replayed;
}
