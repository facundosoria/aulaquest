package ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning;

import java.time.Instant;
import java.util.UUID;

/**
 * The exclusive write guard of one challenge. The token fences every later
 * finalization: a run whose lease expired can never complete or fail a row a
 * recovery or a newer writer already handled.
 *
 * @param versionId the pending journal row
 * @param challengeId challenge being written
 * @param operationId idempotency key of the operation
 * @param token fencing token of this acquisition
 * @param expiresAt instant the owner must have renewed the lease
 */
@SuppressWarnings("PMD.CommentSize")
public record TemplateWriteLease(UUID versionId, String challengeId, String operationId,
        String token, Instant expiresAt) {
}
