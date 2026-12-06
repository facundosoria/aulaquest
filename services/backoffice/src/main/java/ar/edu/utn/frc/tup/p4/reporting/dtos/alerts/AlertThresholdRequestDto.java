package ar.edu.utn.frc.tup.p4.reporting.dtos.alerts;

import ar.edu.utn.frc.tup.p4.reporting.entities.AlertIndicator;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;

/**
 * Request payload to create or update an alert threshold (HU14).
 */
@Getter
@Setter
@Builder
@AllArgsConstructor
public class AlertThresholdRequestDto {

    /** Maximum character length for course identifiers. */
    private static final int COURSE_ID_MAX_LENGTH = 64;

    /** Indicator monitored by this threshold. */
    @NotNull(message = "Indicator is mandatory")
    private AlertIndicator indicator;

    /** Course identifier, or null if threshold is global. */
    @Size(max = COURSE_ID_MAX_LENGTH,
            message = "Course ID must not exceed 64 characters")
    @JsonProperty("course_id")
    private String courseId;

    /** Minimum acceptable boundary value. */
    @DecimalMin(value = "0.00",
            message = "Minimum value must be greater than or equal to 0.00")
    @JsonProperty("min_value")
    private BigDecimal minValue;

    /** Maximum acceptable boundary value. */
    @DecimalMin(value = "0.00",
            message = "Maximum value must be greater than or equal to 0.00")
    @JsonProperty("max_value")
    private BigDecimal maxValue;

    /** Whether the threshold is enabled. Defaults to true if null. */
    @Builder.Default
    @SuppressWarnings("PMD.UnusedAssignment") // the builder default; Jackson's creator nulls it
    private Boolean enabled = true;

    /**
     * Sustained duration in minutes (>= 15, multiple of 15), or null to alert
     * on the first breach (S3-27, H-10). On update, an explicit null clears
     * it and an absent field keeps the current one.
     */
    @JsonProperty("duration_minutes")
    private Integer durationMinutes;

    /**
     * Whether the body carried duration_minutes, even as an explicit null. Only
     * {@link #setDurationMinutes(Integer)} sets it: the body cannot (@JsonIgnore) and
     * there is no public setter.
     */
    @JsonIgnore
    @Setter(AccessLevel.NONE)
    private boolean durationMinutesPresent;

    /**
     * Jackson creator that binds through the setters, so an update sees which
     * fields came. Unlike the Lombok constructors it skips @Builder.Default,
     * so an absent enabled stays null, as the constructor binding left it.
     */
    @JsonCreator
    @SuppressWarnings("PMD.NullAssignment") // null means "absent from the body"
    public AlertThresholdRequestDto() {
        this.durationMinutesPresent = false;
        this.enabled = null;
    }

    /**
     * Sets the duration and records that the request carried it, so an update
     * can tell an explicit null from an absent field.
     *
     * @param minutes duration in minutes, or null
     */
    @JsonProperty("duration_minutes")
    public void setDurationMinutes(final Integer minutes) {
        this.durationMinutes = minutes;
        this.durationMinutesPresent = true;
    }

    /**
     * Tells whether the request set the duration: a value, or an explicit null.
     *
     * @return true when the duration must be applied as it came
     */
    public boolean isDurationMinutesPresent() {
        return durationMinutesPresent || durationMinutes != null;
    }
}
