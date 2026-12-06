package ar.edu.utn.frc.tup.p4.sandbox;

/**
 * Thrown by a {@link SandboxExecutionClient} when the sandbox answers {@code 409
 * SANDBOX_IDEMPOTENCY_CONFLICT}: it already holds a run for the {@code Idempotency-Key} but with
 * different content (the key is the hash of the profile, student, course, attempt, repository, code
 * commit, and tests repository, commit and path). The same payload gets the same answer on every
 * retry and a suffix on the key is not accepted as a workaround, so it is a rejection of its own kind:
 * the sweeper closes the correction with a specific reason instead of the generic retry exhaustion.
 */
@SuppressWarnings("PMD.CommentSize")
public class SandboxIdempotencyConflictException extends SandboxRejectedException {

    /**
     * Serial version identifier for the exception serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with the reason the sandbox reported.
     * @param message description of the conflict
     */
    public SandboxIdempotencyConflictException(String message) {
        super(message);
    }
}
