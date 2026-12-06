package ar.edu.utn.frc.tup.p4.workspace.domain;

/**
 * One branch ref and its commit, as the provider reports it.
 * @param refName full ref name, such as {@code refs/heads/main}
 * @param commitSha full commit sha
 */
public record GitBranchRef(String refName, String commitSha) {
}
