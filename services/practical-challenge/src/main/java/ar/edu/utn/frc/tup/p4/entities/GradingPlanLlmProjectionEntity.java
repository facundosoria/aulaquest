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
import org.hibernate.annotations.Immutable;

import java.util.UUID;

/** Immutable bridge to the existing prompt approval owner. */
@Entity
@Table(name = "grading_plan_llm_projections", uniqueConstraints = {
        @UniqueConstraint(name = "uq_plan_llm_projection", columnNames = {"plan_version_id", "item_id"})})
@Immutable
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class GradingPlanLlmProjectionEntity {
    /** Bridge identity, not an inference operation. */
    @Id
    @Column(name = "projection_id", nullable = false, updatable = false)
    private UUID id;
    /** Original canonical version. */
    @Column(name = "plan_version_id", nullable = false, updatable = false)
    private UUID planVersionId;
    /** Shared owner of the plan and derived rubric. */
    @Column(name = "challenge_id", nullable = false, updatable = false, length = GradingPlanLimits.RESOURCE_ID_LENGTH)
    private String challengeId;
    /** Original logical criterion. */
    @Column(name = "item_id", nullable = false, updatable = false, length = GradingPlanLimits.ITEM_ID_LENGTH)
    private String itemId;
    /** Closed source checked by a composite database constraint. */
    @Column(name = "source", nullable = false, updatable = false, length = GradingPlanLimits.ITEM_STATE_LENGTH)
    private String source;
    /** Exact saved prompt content acknowledged through V87. */
    @Column(name = "llm_grading_version_id", nullable = false, updatable = false)
    private UUID llmGradingVersionId;

    /**
     * Creates a new immutable binding.
     * @param plan original plan
     * @param item logical criterion
     * @param rubric exact derived rubric identity
     */
    public GradingPlanLlmProjectionEntity(GradingPlanVersionEntity plan, String item, UUID rubric) {
        id = UUID.randomUUID();
        planVersionId = plan.getId();
        challengeId = plan.getChallengeId();
        itemId = item;
        source = "NON_DETERMINISTIC";
        llmGradingVersionId = rubric;
    }
}
