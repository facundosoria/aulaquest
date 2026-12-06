package ar.edu.utn.frc.tup.p4.vpcr.services;

import java.util.List;

/** Immutable result of local VPCR authoring validation.
 * @param problems blocking validation problems
 * @param warnings non-blocking validation warnings
 */
public record ReviewChallengeValidationResult(
        List<ReviewChallengeValidationProblem> problems,
        List<ReviewChallengeValidationProblem> warnings) {

    /** Creates an empty validation result. */
    public ReviewChallengeValidationResult {
        problems = List.copyOf(problems);
        warnings = List.copyOf(warnings);
    }

    /** Returns whether the input has no blocking problems.
     * @return true when validation succeeded
     */
    public boolean isValid() {
        return problems.isEmpty();
    }
}
