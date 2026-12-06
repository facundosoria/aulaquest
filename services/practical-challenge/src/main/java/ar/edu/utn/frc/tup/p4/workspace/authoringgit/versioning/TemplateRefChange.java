package ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning;

/**
 * One ref the operation intends to change, journaled before any upstream write.
 * {@link TemplateRef#ZERO_SHA} means the branch is absent at the observed base.
 *
 * @param refName full branch ref name
 * @param expectedOldSha observed old commit, or {@link TemplateRef#ZERO_SHA} when absent
 * @param newSha requested new commit, null for a delete or an unknown web commit
 * @param kind kind of change
 */
@SuppressWarnings("PMD.CommentSize")
public record TemplateRefChange(String refName, String expectedOldSha, String newSha,
        TemplateRefChangeKind kind) {

    /**
     * Validates the shape of the change for its kind.
     * @param refName full branch ref name
     * @param expectedOldSha observed old commit or zero
     * @param newSha requested commit, null when unknown or deleted
     * @param kind kind of change
     */
    public TemplateRefChange {
        TemplateRef.requireBranchRef(refName);
        if (kind == null) {
            throw new IllegalArgumentException("The ref change kind is required");
        }
        if (!TemplateRef.isZero(expectedOldSha)) {
            TemplateRef.requireCommitSha(expectedOldSha);
        }
        if (kind == TemplateRefChangeKind.DELETE) {
            if (TemplateRef.isZero(expectedOldSha)) {
                throw new IllegalArgumentException("A delete requires an existing expected old sha");
            }
            if (newSha != null) {
                throw new IllegalArgumentException("A delete carries no new sha");
            }
        } else if (kind == TemplateRefChangeKind.CONTENT) {
            if (newSha != null) {
                throw new IllegalArgumentException("A web content change has no candidate sha yet");
            }
        } else if (newSha == null) {
            throw new IllegalArgumentException("A create or update requires a new sha");
        } else {
            TemplateRef.requireCommitSha(newSha);
        }
        if (kind == TemplateRefChangeKind.CREATE && !TemplateRef.isZero(expectedOldSha)) {
            throw new IllegalArgumentException("A create expects an absent branch");
        }
        if (kind == TemplateRefChangeKind.UPDATE && TemplateRef.isZero(expectedOldSha)) {
            throw new IllegalArgumentException("An update expects an existing branch");
        }
    }
}
