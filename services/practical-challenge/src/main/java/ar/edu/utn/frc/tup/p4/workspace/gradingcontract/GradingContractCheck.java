package ar.edu.utn.frc.tup.p4.workspace.gradingcontract;

import java.util.List;

/**
 * One independent check of the grading contract. A new contract rule is one more implementation added to
 * {@link GradingContractValidator#standard()}; the editor save, the provisioning step, the publication readiness
 * and the Git push rule pick it up with no new plumbing.
 */
@SuppressWarnings("PMD.CommentSize")
public interface GradingContractCheck {

    /**
     * Checks the content.
     * @param input the immutable input
     * @return the problems, empty when the content satisfies the check
     */
    List<GradingContractProblem> check(GradingContractInput input);
}
