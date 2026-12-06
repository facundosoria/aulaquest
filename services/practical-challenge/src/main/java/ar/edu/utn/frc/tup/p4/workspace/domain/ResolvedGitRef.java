package ar.edu.utn.frc.tup.p4.workspace.domain;

/**
 * A Git reference resolved to the immutable commit it points at and to the Git
 * tree of that commit. It is an internal value, not an HTTP DTO.
 * @param commitSha the sha of the commit the reference resolved to
 * @param treeSha the sha of the root tree of that commit, as the provider reports it
 */
@SuppressWarnings("PMD.CommentSize")
public record ResolvedGitRef(String commitSha, String treeSha) {
}
