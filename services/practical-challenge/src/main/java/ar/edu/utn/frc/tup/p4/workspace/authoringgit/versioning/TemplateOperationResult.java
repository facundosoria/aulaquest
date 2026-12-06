package ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning;

import java.time.Instant;

/**
 * What a finished template save answered, kept with its version so a repeated {@code operation_id} returns the
 * same result without writing again.
 *
 * @param payloadHash digest of the request that produced the version, null when it was not recorded
 * @param commitSha main commit the save answered with
 * @param committedAt commit instant the save answered with
 */
@SuppressWarnings("PMD.CommentSize")
public record TemplateOperationResult(String payloadHash, String commitSha, Instant committedAt) {
}
