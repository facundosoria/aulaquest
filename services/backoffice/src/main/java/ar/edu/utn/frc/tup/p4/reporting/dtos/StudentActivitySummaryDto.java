package ar.edu.utn.frc.tup.p4.reporting.dtos;

import ar.edu.utn.frc.tup.p4.reporting.entities.RiskLevel;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.OffsetDateTime;

/**
 * DTO for student activity metrics and academic risk level.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class StudentActivitySummaryDto {

    /** Unique course identifier. */
    @JsonProperty("course_id")
    private String courseId;

    /** Unique student identifier. */
    @JsonProperty("student_id")
    private String studentId;

    /** Instant of the last recorded activity or challenge submission. */
    @JsonProperty("last_activity_at")
    private OffsetDateTime lastActivityAt;

    /** Total challenge attempts submitted by the student. */
    private Integer attempts;

    /** Attempts of the student that passed. */
    private Integer passed;

    /** Attempts of the student that failed. */
    private Integer failed;

    /** Challenges the student passed: what the approval rate counts. */
    @JsonProperty("challenges_passed")
    private Integer challengesPassed;

    /** Challenges failed with no attempts left: what the failure rate counts. */
    @JsonProperty("challenges_failed")
    private Integer challengesFailed;

    /** Total times student lives were exhausted (from T08 bank events). */
    @JsonProperty("lives_exhausted")
    private Integer livesExhausted;

    /** Current academic risk classification level (GREEN, YELLOW, RED). */
    @JsonProperty("risk_level")
    private RiskLevel riskLevel;

    /** Descriptors of triggers contributing to risk level. */
    @JsonProperty("risk_factors")
    private String riskFactors;

    /** Instant when the risk classification was last computed. */
    @JsonProperty("risk_computed_at")
    private OffsetDateTime riskComputedAt;

    /** Previous risk classification level before the last computation. */
    @JsonProperty("previous_risk_level")
    private RiskLevel previousRiskLevel;

    /**
     * Lives the student has now in T08 (V51); null without data. May exceed
     * max_lives of PAR-12. Only the teacher panel fills it.
     */
    @JsonProperty("current_lives")
    private Integer currentLives;
}
