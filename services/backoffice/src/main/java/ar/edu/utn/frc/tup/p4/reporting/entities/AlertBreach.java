package ar.edu.utn.frc.tup.p4.reporting.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.OffsetDateTime;
import java.util.UUID;

/** Persistent observation window for a sustained threshold breach. */
@Entity
@Table(name = "alert_breach", schema = "reporting")
@Getter
@Setter
@NoArgsConstructor
public class AlertBreach {
    /** Maximum course identifier length. */
    private static final int COURSE_ID_LENGTH = 64;
    /** Stable row identity, including platform-wide windows. */
    @Id
    private UUID id;
    /** Organization of the observed threshold; never defaulted. */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;
    /** Threshold being observed. */
    @Column(name = "threshold_id", nullable = false)
    private UUID thresholdId;
    /** Observed course, or null for the platform. */
    @Column(name = "course_id", length = COURSE_ID_LENGTH)
    private String courseId;
    /** First observation outside the acceptable range. */
    @Column(name = "breach_since", nullable = false)
    private OffsetDateTime breachSince;
    /** Configuration version under which the window started. */
    @Column(name = "threshold_updated_at", nullable = false)
    private OffsetDateTime thresholdUpdatedAt;
}
