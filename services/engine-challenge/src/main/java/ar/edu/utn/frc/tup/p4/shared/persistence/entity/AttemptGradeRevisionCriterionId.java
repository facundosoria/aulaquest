package ar.edu.utn.frc.tup.p4.shared.persistence.entity;

import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.NoArgsConstructor;

/** Composite primary key for {@link AttemptGradeRevisionCriterionEntity}. */
@NoArgsConstructor
@AllArgsConstructor
public class AttemptGradeRevisionCriterionId implements Serializable {
    private static final long serialVersionUID = 1L;

    /** Owning grade revision identifier. */
    private UUID revisionId;
    /** Criterion or dimension identifier within the revision. */
    private String criterionId;

    /**
     * Compares both parts of the composite identity.
     *
     * @param other object to compare with
     * @return whether both identities share the same revision and criterion
     */
    @Override
    public boolean equals(Object other) {
        if (!(other instanceof AttemptGradeRevisionCriterionId that)) {
            return false;
        }
        return Objects.equals(revisionId, that.revisionId)
                && Objects.equals(criterionId, that.criterionId);
    }

    /**
     * Hashes both parts of the composite identity.
     *
     * @return hash of revision and criterion identifiers
     */
    @Override
    public int hashCode() {
        return Objects.hash(revisionId, criterionId);
    }
}
