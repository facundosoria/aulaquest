package ar.edu.utn.frc.tup.p4.reporting.dtos.events;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * Payload of the STUDENT_AT_HIGH_RISK integration event.
 * Conforms to contratos-kafka v8 §4.3.A.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public final class StudentAtHighRiskEventPayload {

    /** Unique course/cohort identifier. */
    @JsonProperty("course_id")
    private String courseId;

    /** Unique student identifier. */
    @JsonProperty("student_id")
    private String studentId;

    /** Calculated academic risk score between 0.0 and 1.0. */
    @JsonProperty("risk_score")
    private Double riskScore;

    /** Academic risk level representation (conforming to v8: "HIGH"). */
    @JsonProperty("risk_level")
    private String riskLevel;

    /** Number of elapsed days of student inactivity. */
    @JsonProperty("inactivity_days")
    private Long inactivityDays;

    /** Rate of failed challenge attempts as a fraction between 0.0 and 1.0. */
    @JsonProperty("failed_attempts_rate")
    private Double failedAttemptsRate;

    /** Descriptors of contributing risk factors. */
    @JsonProperty("risk_factors")
    private List<String> riskFactors;

    /** Recommended pedagogical action for teaching staff. */
    @JsonProperty("recommended_action")
    @JsonAlias("suggested_action")
    private String recommendedAction;

    /** Instant when the high risk transition was detected. */
    @JsonProperty("occurred_at")
    private OffsetDateTime occurredAt;
}
