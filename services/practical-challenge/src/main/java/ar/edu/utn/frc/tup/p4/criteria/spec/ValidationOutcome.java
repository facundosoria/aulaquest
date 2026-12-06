package ar.edu.utn.frc.tup.p4.criteria.spec;

import java.util.List;

/**
 * Result of validating a rubric document without saving it.
 *
 * @param rubric the normalized rubric, or null when there are errors
 * @param errors problems that make the document invalid
 * @param warnings problems that leave it valid
 */
public record ValidationOutcome(NormalizedRubric rubric, List<FieldIssue> errors, List<FieldIssue> warnings) {

    /**
     * Whether the document is valid.
     * @return true when there are no errors
     */
    public boolean valid() {
        return errors.isEmpty();
    }
}
