package ar.edu.utn.frc.tup.p4.reporting.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

/**
 * Read model entity for student activity metrics and risk level.
 */
@Entity
@Table(name = "student_activity_summary", schema = "reporting")
@IdClass(CohortStudentId.class)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class StudentActivitySummary {

    /** Maximum character length of identifiers. */
    private static final int ID_LENGTH = 64;

    /** Maximum character length of risk level enum representation. */
    private static final int RISK_LEVEL_LENGTH = 16;

    /** Maximum character length of risk factors summary. */
    private static final int RISK_FACTORS_LENGTH = 255;

    /** Course/cohort identifier. */
    @Id
    @Column(name = "course_id", nullable = false, length = ID_LENGTH)
    private String courseId;

    /** Student identifier. */
    @Id
    @Column(name = "student_id", nullable = false, length = ID_LENGTH)
    private String studentId;

    /** Organization that owns the course activity summary. */
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Instant of the last recorded activity or challenge submission. */
    @Column(name = "last_activity_at")
    private OffsetDateTime lastActivityAt;

    /** Total challenge attempts submitted by the student. */
    @Column(name = "attempts", nullable = false)
    private Integer attempts = 0;

    /** Attempts of the student that passed. */
    @Column(name = "passed", nullable = false)
    private Integer passed = 0;

    /** Attempts of the student that failed. */
    @Column(name = "failed", nullable = false)
    private Integer failed = 0;

    /** Challenges the student passed (V30): what the approval rate counts. */
    @Column(name = "challenges_passed", nullable = false)
    private Integer challengesPassed = 0;

    /** Challenges failed with no attempts left (V30): what the failure rate counts. */
    @Column(name = "challenges_failed", nullable = false)
    private Integer challengesFailed = 0;

    /** Total times student lives were exhausted (from T08 bank events). */
    @Column(name = "lives_exhausted", nullable = false)
    private Integer livesExhausted = 0;

    /** Current academic risk classification level. */
    @Enumerated(EnumType.STRING)
    @Column(name = "risk_level", nullable = false, length = RISK_LEVEL_LENGTH)
    private RiskLevel riskLevel = RiskLevel.GREEN;

    /** Descriptors of triggers contributing to risk level. */
    @Column(name = "risk_factors", length = RISK_FACTORS_LENGTH)
    private String riskFactors;

    /** Instant when the risk classification was last computed. */
    @Column(name = "risk_computed_at", nullable = false)
    private OffsetDateTime riskComputedAt;

    /** Previous risk classification level before the last computation. */
    @Enumerated(EnumType.STRING)
    @Column(name = "previous_risk_level", length = RISK_LEVEL_LENGTH)
    private RiskLevel previousRiskLevel;

    /**
     * Initializes default values and timestamps before persisting.
     */
    @PrePersist
    void prePersist() {
        if (riskComputedAt == null) {
            riskComputedAt = OffsetDateTime.now(ZoneOffset.UTC);
        }
        if (riskLevel == null) {
            riskLevel = RiskLevel.GREEN;
        }
        if (attempts == null) {
            attempts = 0;
        }
        if (passed == null) {
            passed = 0;
        }
        if (failed == null) {
            failed = 0;
        }
        if (challengesPassed == null) {
            challengesPassed = 0;
        }
        if (challengesFailed == null) {
            challengesFailed = 0;
        }
        if (livesExhausted == null) {
            livesExhausted = 0;
        }
    }

}
