package ar.edu.utn.frc.tup.p4.reporting.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.SQLRestriction;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

/**
 * Internal reporting alert triggered or resolved by the periodic evaluator
 * (HU14, Task #327).
 * Strictly internal: does not publish events to Kafka (D-08).
 */
@Entity
@Table(name = "alert", schema = "reporting")
@SQLRestriction("deleted_at IS NULL")
@DynamicUpdate
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class Alert {

    /** Maximum character length for indicator names. */
    private static final int INDICATOR_LENGTH = 64;

    /** Maximum character length for course identifiers. */
    private static final int COURSE_ID_LENGTH = 64;

    /** Maximum character length for status names. */
    private static final int STATUS_LENGTH = 32;

    /** Maximum character length for alert details. */
    private static final int DETAILS_LENGTH = 500;

    /** Numeric precision for current indicator metric value. */
    private static final int NUMERIC_PRECISION = 10;

    /** Numeric scale for current indicator metric value. */
    private static final int NUMERIC_SCALE = 2;

    /** Unique identifier of the alert. */
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** Threshold that triggered this alert. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "threshold_id", nullable = false)
    private AlertThreshold threshold;

    /** Indicator monitored by this alert. */
    @Enumerated(EnumType.STRING)
    @Column(name = "indicator", nullable = false, length = INDICATOR_LENGTH)
    private AlertIndicator indicator;

    /** Organization whose reporting data triggered this alert. */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Course/cohort where the breach occurred, or null if global. */
    @Column(name = "course_id", length = COURSE_ID_LENGTH)
    private String courseId;

    /** Value of the indicator at the moment of evaluation. */
    @Column(name = "current_value", nullable = false, precision = NUMERIC_PRECISION, scale = NUMERIC_SCALE)
    private BigDecimal currentValue;

    /** Current lifecycle status of the alert. */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = STATUS_LENGTH)
    private AlertStatus status;

    /** Timestamp when the alert condition was breached. */
    @Column(name = "triggered_at", nullable = false, updatable = false)
    private OffsetDateTime triggeredAt;

    /** Timestamp when the alert was resolved, or null if still active. */
    @Column(name = "resolved_at")
    private OffsetDateTime resolvedAt;

    /** Descriptive context or summary of the breach. */
    @Column(name = "details", length = DETAILS_LENGTH)
    private String details;

    /**
     * Duration in minutes of the alert condition.
     * Must be >= 15 and multiple of 15 (S3-27).
     */
    @Column(name = "duration_minutes")
    private Integer durationMinutes;

    /**
     * Timestamp when students affected by this alert were notified (S3-27).
     */
    @Column(name = "notified_at")
    private OffsetDateTime notifiedAt;

    /**
     * Identifier of user who dispatched student notification (S3-27).
     */
    @Column(name = "notified_by", length = COURSE_ID_LENGTH)
    private String notifiedBy;

    /** Logical removal timestamp; the original alert and lifecycle remain stored. */
    @Column(name = "deleted_at")
    private OffsetDateTime deletedAt;

    /**
     * Initializes default values before persisting.
     */
    @PrePersist
    void onPrePersist() {
        if (id == null) {
            id = UUID.randomUUID();
        }
        if (triggeredAt == null) {
            triggeredAt = OffsetDateTime.now(ZoneOffset.UTC);
        }
        if (status == null) {
            status = AlertStatus.ACTIVE;
        }
    }

}
