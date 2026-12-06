package ar.edu.utn.frc.tup.p4.shared.error;

/** Signals reuse of a creation key with different content. */
public class IdempotencyKeyConflictException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    /** Creates the conflict. */
    public IdempotencyKeyConflictException() {
        super("Idempotency-Key was already used with different content");
    }
}
