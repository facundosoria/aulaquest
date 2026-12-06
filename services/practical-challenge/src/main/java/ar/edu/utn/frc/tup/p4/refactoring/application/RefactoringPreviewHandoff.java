package ar.edu.utn.frc.tup.p4.refactoring.application;

import ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineOutcome;

/**
 * Whether a preview ended locally or is waiting for the sandbox.
 * @param executionId sandbox execution identifier, or null for a completed run
 * @param outcome completed evidence, or null while running
 */
public record RefactoringPreviewHandoff(String executionId, BaselineOutcome outcome) {

    /**
     * Creates a handoff awaiting its sandbox result.
     * @param executionId sandbox execution identifier
     * @return the in-flight result
     */
    public static RefactoringPreviewHandoff inFlight(String executionId) {
        return new RefactoringPreviewHandoff(executionId, null);
    }

    /**
     * Creates a handoff with a completed outcome.
     * @param outcome completed execution evidence
     * @return the ended result
     */
    public static RefactoringPreviewHandoff ended(BaselineOutcome outcome) {
        return new RefactoringPreviewHandoff(null, outcome);
    }
}
