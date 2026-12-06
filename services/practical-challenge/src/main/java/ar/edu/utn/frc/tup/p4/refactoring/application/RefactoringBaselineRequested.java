package ar.edu.utn.frc.tup.p4.refactoring.application;

/**
 * Published when a baseline run was requested, so it starts once the request
 * is committed.
 *
 * @param baselineId the run
 */
public record RefactoringBaselineRequested(String baselineId) {
}
