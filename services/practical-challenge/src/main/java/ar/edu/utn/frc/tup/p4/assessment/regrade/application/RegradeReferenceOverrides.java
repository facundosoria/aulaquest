package ar.edu.utn.frc.tup.p4.assessment.regrade.application;

import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixEvaluationReferences;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringEvaluationReferences;

import java.util.Optional;
import java.util.UUID;

/**
 * Port that keeps, per re-correction, the bug-fixing references the run was graded with when they are not the
 * ones pinned to the attempt. A retest runs against the tests the challenge has now, and the baseline that grades
 * those tests is another one than the baseline pinned when the attempt started. The sandbox answer arrives later,
 * so the references have to be stored with the run and read again when the answer is graded.
 */
@SuppressWarnings("PMD.CommentSize")
public interface RegradeReferenceOverrides {

    /**
     * Stores the references a run is graded with.
     * @param regradeId the re-correction
     * @param references the template, tests and baseline of the run
     */
    void recordBugFix(UUID regradeId, BugFixEvaluationReferences references);

    /**
     * Stores the refactoring references a run is graded with.
     * @param regradeId the re-correction
     * @param references the template, tests and baseline of the run
     */
    void recordRefactoring(UUID regradeId, RefactoringEvaluationReferences references);

    /**
     * Reads the refactoring references stored for a run.
     * @param regradeId the re-correction
     * @return the references, or empty when the run uses the ones pinned to the attempt
     */
    Optional<RefactoringEvaluationReferences> refactoringOf(UUID regradeId);

    /**
     * Stores the rubric a run is graded with when it is not the one pinned to the attempt.
     * @param regradeId the re-correction
     * @param evaluationProfileId the rubric of the run
     */
    void recordProfile(UUID regradeId, UUID evaluationProfileId);

    /**
     * Reads the rubric stored for a run.
     * @param regradeId the re-correction
     * @return the rubric, or empty when the run uses the one pinned to the attempt
     */
    Optional<UUID> profileOf(UUID regradeId);

    /**
     * Reads the references stored for a run.
     * @param regradeId the re-correction
     * @return the references, or empty when the run uses the ones pinned to the attempt
     */
    Optional<BugFixEvaluationReferences> bugFixOf(UUID regradeId);
}
