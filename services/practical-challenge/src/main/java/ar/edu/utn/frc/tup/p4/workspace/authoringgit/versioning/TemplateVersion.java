package ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning;

import java.time.Instant;

/**
 * An immutable template version: the complete {@code refs/heads/*} map after one
 * accepted or partially applied operation. Pending and failed operations carry
 * no refs and no sequence; they are journal rows, not versions.
 *
 * @param id version identifier
 * @param challengeId challenge the version belongs to
 * @param sequence per-challenge accepted sequence, zero when the operation is not a version
 * @param source origin of the write
 * @param operationId idempotency key of the operation
 * @param state lifecycle state
 * @param refs complete branch map, empty for pending or failed operations
 * @param createdAt instant the operation was journaled
 * @param finalizedAt instant the operation reached a terminal state, null while pending
 * @param failureCode stable code of a failed or partial operation, null otherwise
 */
@SuppressWarnings("PMD.CommentSize")
public record TemplateVersion(java.util.UUID id, String challengeId, long sequence,
        TemplateVersionSource source, String operationId, TemplateVersionState state,
        TemplateRefMap refs, Instant createdAt, Instant finalizedAt, String failureCode) {

    /**
     * Copies the ref map.
     * @param refs the complete branch map
     */
    @SuppressWarnings("PMD.UnusedAssignment") // Compact record parameters initialize their implicit fields.
    public TemplateVersion {
        refs = refs == null ? TemplateRefMap.empty() : refs;
    }
}
