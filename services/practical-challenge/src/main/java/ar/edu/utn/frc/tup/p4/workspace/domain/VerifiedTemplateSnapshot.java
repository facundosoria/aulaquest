package ar.edu.utn.frc.tup.p4.workspace.domain;

/**
 * Provider-verified content identity, for an immutable attempt binding.
 * This internal value is not an HTTP DTO or a claim about the current branch head.
 * @param templateCommitSha the trusted template commit that was compared
 * @param workspaceCommitSha the observed attempt branch commit
 * @param treeSha the complete Git tree shared by both commits
 */
public record VerifiedTemplateSnapshot(String templateCommitSha, String workspaceCommitSha, String treeSha) {
}
