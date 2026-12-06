package ar.edu.utn.frc.tup.p4.entities;

import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanLimits;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.UUID;

/** Separate candidate/active pointers; edits lock their challenge. */
@Entity
@Table(name = "grading_plan_selections")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class GradingPlanSelectionEntity {
    /** Owning challenge. */
    @Id @Column(name = "challenge_id", length = GradingPlanLimits.RESOURCE_ID_LENGTH) private String challengeId;
    /** Unconfirmed authoring selection. */
    @Column(name = "candidate_version_id", nullable = false) private UUID candidateVersionId;
    /** Set only once every AI prompt of the version is approved. */
    @Column(name = "active_version_id") private UUID activeVersionId;
    /** Detects unintended writes outside the serialized use case. */
    @Version @Column(name = "lock_version", nullable = false) private long lockVersion;

    /**
     * Allocates a candidate without activating anything.
     * @param owner challenge
     * @param candidate exact version
     */
    public GradingPlanSelectionEntity(String owner, UUID candidate) {
        challengeId = owner;
        candidateVersionId = candidate;
    }

    /**
     * Selects newly authored content without touching the active pointer.
     * @param candidate exact saved version
     */
    public void selectCandidate(UUID candidate) {
        candidateVersionId = candidate;
    }

    /**
     * Makes a fully approved version the one new attempts use.
     * Attempts already opened keep their pinned version.
     * @param version exact saved version whose AI prompts are all approved
     */
    public void activate(UUID version) {
        activeVersionId = version;
    }
}
