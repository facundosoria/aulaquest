package ar.edu.utn.frc.tup.p4.criteria.model;

import java.util.Arrays;
import java.util.Optional;

/**
 * What the criteria block does when a criterion is {@link CriterionStatus#PENDING}.
 * It is the explicit decision of the rubric author: nothing is redistributed by default.
 */
@SuppressWarnings("PMD.CommentSize")
public enum PendingPolicy {

    /** The block stays pending, so the quality is not final until the criterion is resolved. */
    HOLD,

    /** The block is scored with the criteria that finished; the pending ones are listed and left out. */
    EXCLUDE;

    /**
     * Finds a policy by its wire name.
     * @param name the name, exactly as in the document
     * @return the policy, or empty if the name is unknown
     */
    public static Optional<PendingPolicy> find(String name) {
        return Arrays.stream(values()).filter(value -> value.name().equals(name)).findFirst();
    }
}
