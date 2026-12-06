package ar.edu.utn.frc.tup.p4.refactoring.application;

/**
 * Published when a lost sandbox answer should be looked up again.
 *
 * @param baselineId the run
 * @param executionId the sandbox execution id
 */
public record RefactoringBaselineRecoveryRequested(String baselineId, String executionId) {
}
