package ar.edu.utn.frc.tup.p4.reporting.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

/**
 * Configurable alert threshold defined by an administrator (HU14, Task #326).
 * Defines minimum and maximum boundaries for academic and
 * satisfaction indicators.
 */
@Entity
@Table(name = "alert_threshold", schema = "reporting")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class AlertThreshold {

    /** Maximum character length for indicator names. */
    private static final int INDICATOR_LENGTH = 64;

    /** Maximum character length for course identifiers. */
    private static final int COURSE_ID_LENGTH = 64;

    /** Numeric precision for indicator boundary values. */
    private static final int NUMERIC_PRECISION = 10;

    /** Numeric scale for indicator boundary values. */
    private static final int NUMERIC_SCALE = 2;

    /** Unique identifier of the threshold. */
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** Indicator monitored by this threshold. */
    @Enumerated(EnumType.STRING)
    @Column(name = "indicator", nullable = false, length = INDICATOR_LENGTH)
    private AlertIndicator indicator;

    /** Organization whose alert policy this threshold configures. */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Course/cohort this threshold applies to, or null if it applies globally. */
    @Column(name = "course_id", length = COURSE_ID_LENGTH)
    private String courseId;

    /** Minimum acceptable boundary for the indicator value. */
    @Column(name = "min_value", precision = NUMERIC_PRECISION, scale = NUMERIC_SCALE)
    private BigDecimal minValue;

    /** Maximum acceptable boundary for the indicator value. */
    @Column(name = "max_value", precision = NUMERIC_PRECISION, scale = NUMERIC_SCALE)
    private BigDecimal maxValue;

    /** Whether this threshold is actively evaluated. */
    @Column(name = "enabled", nullable = false)
    private boolean enabled;

    /** Required breach duration in minutes; null triggers immediately (H-10). */
    @Column(name = "duration_minutes")
    private Integer durationMinutes;

    /** Creation timestamp in UTC. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    /** Last update timestamp in UTC. */
    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    /** Soft deletion timestamp in UTC. */
    @Column(name = "deleted_at")
    private OffsetDateTime deletedAt;

    /**
     * Initializes timestamps and generates ID if not present before persisting.
     */
    @PrePersist
    void onPrePersist() {
        if (id == null) {
            id = UUID.randomUUID();
        }
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        if (createdAt == null) {
            createdAt = now;
        }
        updatedAt = now;
    }

    /**
     * Updates modification timestamp before updating.
     */
    @PreUpdate
    void onPreUpdate() {
        updatedAt = OffsetDateTime.now(ZoneOffset.UTC);
    }

}
