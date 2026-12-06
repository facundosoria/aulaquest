package ar.edu.utn.frc.tup.p4.bugfix.application;

/**
 * Requests a retry of reading a completed sandbox result for a pending baseline.
 * @param baselineId the baseline
 * @param executionId the sandbox execution
 */
public record BugFixBaselineRecoveryRequested(String baselineId, String executionId) {
}
