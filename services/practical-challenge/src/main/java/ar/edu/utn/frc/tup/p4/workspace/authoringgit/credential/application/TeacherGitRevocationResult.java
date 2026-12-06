package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application;

/**
 * Actual effect of a revocation operation.
 *
 * @param revokedCount credentials newly revoked, active or expired
 * @param cancelledBootstrapCount pending bootstraps newly cancelled
 */
public record TeacherGitRevocationResult(int revokedCount, int cancelledBootstrapCount) {
}
