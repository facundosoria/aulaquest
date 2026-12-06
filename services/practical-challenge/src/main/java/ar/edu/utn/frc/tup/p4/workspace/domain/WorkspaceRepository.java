package ar.edu.utn.frc.tup.p4.workspace.domain;

/**
 * Reference to a repository created by, or already owned by, a workspace.
 *
 * @param id the provider identifier of the repository
 * @param httpUrl the http url of the repository, never exposed to students
 * @param defaultBranch the name of the default branch of the repository
 * @param headCommitSha the sha of its head, or null when it is not known
 */
public record WorkspaceRepository(String id, String httpUrl, String defaultBranch, String headCommitSha) {
}
