package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanLimits;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/** Original insert-only attempt selection; never repinned on retry. */
@Entity
@Table(name = "grading_plan_attempt_pins", uniqueConstraints =
        @UniqueConstraint(name = "uq_grading_plan_pin", columnNames = {"attempt_id", "plan_version_id"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class GradingPlanAttemptPinEntity {
    /** Original attempt. */
    @Id @Column(name = "attempt_id", length = GradingPlanLimits.RESOURCE_ID_LENGTH, updatable = false) private String attemptId;
    /** Owning challenge, enforced with both composite foreign keys. */
    @Column(name = "challenge_id", nullable = false, length = GradingPlanLimits.RESOURCE_ID_LENGTH, updatable = false)
    private String challengeId;
    /** Original immutable version. */
    @Column(name = "plan_version_id", nullable = false, updatable = false) private UUID planVersionId;
    /** Initial capture time. */
    @Column(name = "created_at", nullable = false, updatable = false) private Instant createdAt;

    /**
     * Creates a capture for the initial insertion transaction only.
     * @param attempt original attempt
     * @param challenge its owner
     * @param version exact confirmed plan
     */
    public GradingPlanAttemptPinEntity(String attempt, String challenge, UUID version) {
        attemptId = attempt;
        challengeId = challenge;
        planVersionId = version;
        createdAt = Instant.now();
    }
}
