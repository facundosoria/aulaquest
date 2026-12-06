package ar.edu.utn.frc.tup.p4.reporting.dtos.alerts;

import ar.edu.utn.frc.tup.p4.reporting.entities.AlertIndicator;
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
 * Response payload representing an alert threshold (HU14).
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AlertThresholdResponseDto {

    /** Unique identifier of the threshold. */
    private UUID id;

    /** Indicator monitored by this threshold. */
    private AlertIndicator indicator;

    /** Course identifier, or null if threshold is global. */
    @JsonProperty("course_id")
    private String courseId;

    /** Minimum acceptable boundary value. */
    @JsonProperty("min_value")
    private BigDecimal minValue;

    /** Maximum acceptable boundary value. */
    @JsonProperty("max_value")
    private BigDecimal maxValue;

    /** Whether the threshold is enabled. */
    private boolean enabled;

    /** Evaluation frequency or duration in minutes (S3-27). */
    @JsonProperty("duration_minutes")
    private Integer durationMinutes;

    /** Timestamp of creation. */
    @JsonProperty("created_at")
    private OffsetDateTime createdAt;

    /** Timestamp of last update. */
    @JsonProperty("updated_at")
    private OffsetDateTime updatedAt;
}
