package ar.edu.utn.frc.tup.p4.reporting.services.risk;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.OffsetDateTime;

/**
 * Value object of student activity metrics for risk evaluation.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class StudentRiskMetrics {

    /** Total challenge attempts submitted by the student. */
    private Integer attempts;

    /** Attempts of the student that passed. */
    private Integer passed;

    /** Attempts of the student that failed. */
    private Integer failed;

    /** Challenges the student passed: the base of the approval rate. */
    private Integer challengesPassed;

    /** Challenges failed with no attempts left: the base of the failure rate. */
    private Integer challengesFailed;

    /** Total times student lives were exhausted. */
    private Integer livesExhausted;

    /** Timestamp of the last recorded student activity or submission. */
    private OffsetDateTime lastActivityAt;

    /** Timestamp when the student enrolled in the course. */
    private OffsetDateTime enrolledAt;
}
