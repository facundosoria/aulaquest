package ar.edu.utn.frc.tup.p4.reporting.dtos.alerts;

import ar.edu.utn.frc.tup.p4.reporting.entities.AlertIndicator;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertStatus;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Response payload representing an internal alert (HU14).
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AlertResponseDto {

    /** Unique identifier of the alert. */
    private UUID id;

    /** Identifier of the threshold that triggered this alert. */
    @JsonProperty("threshold_id")
    private UUID thresholdId;

    /** Indicator monitored by this alert. */
    private AlertIndicator indicator;

    /** Course identifier, or null if alert applies globally. */
    @JsonProperty("course_id")
    private String courseId;

    /** Current metric value that caused the breach. */
    @JsonProperty("current_value")
    private BigDecimal currentValue;

    /** Status of the alert (ACTIVE or RESOLVED). */
    private AlertStatus status;

    /** Timestamp when the alert was triggered. */
    @JsonProperty("triggered_at")
    private OffsetDateTime triggeredAt;

    /** Timestamp when the alert was resolved, if applicable. */
    @JsonProperty("resolved_at")
    private OffsetDateTime resolvedAt;

    /** Contextual details or description of the breach. */
    private String details;

    /** Duration in minutes of the alert condition (S3-27). */
    @JsonProperty("duration_minutes")
    private Integer durationMinutes;

    /** Timestamp when students affected by this alert were notified (S3-27). */
    @JsonProperty("notified_at")
    private OffsetDateTime notifiedAt;

    /** User who dispatched the student notification (S3-27). */
    @JsonProperty("notified_by")
    private String notifiedBy;

    /** Count of notices dispatched during the notification call (S3-28). */
    @JsonProperty("dispatched_notices_count")
    private Integer dispatchedNoticesCount;
}
