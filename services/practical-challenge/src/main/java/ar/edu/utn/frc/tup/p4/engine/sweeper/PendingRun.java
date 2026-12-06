package ar.edu.utn.frc.tup.p4.engine.sweeper;

import java.time.Instant;
import java.util.UUID;

/**
 * What the sweeper needs to know about a correction still waiting for the
 * sandbox, read once so the calls to the sandbox happen outside a transaction.
 * The rubric is not part of it: only a re-dispatch needs it, and it is read then.
 * @param correctionId the partial correction
 * @param attemptId the attempt it belongs to
 * @param sandboxExecutionId the id of the run within the sandbox, or {@code null} if the dispatch never gave one
 * @param retryCount how many times the solution was already handed over again
 * @param queuedAt when the correction entered the retry queue: its creation, or the last time a teacher requeued it
 */
@SuppressWarnings("PMD.CommentSize")
public record PendingRun(UUID correctionId, String attemptId, String sandboxExecutionId, int retryCount,
        Instant queuedAt) {
}
