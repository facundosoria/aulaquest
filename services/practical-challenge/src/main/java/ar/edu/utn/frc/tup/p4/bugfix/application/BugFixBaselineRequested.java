package ar.edu.utn.frc.tup.p4.bugfix.application;

/**
 * Published when a run against the original code was requested, so it starts
 * once the request is committed.
 *
 * @param baselineId the run
 */
public record BugFixBaselineRequested(String baselineId) {
}
