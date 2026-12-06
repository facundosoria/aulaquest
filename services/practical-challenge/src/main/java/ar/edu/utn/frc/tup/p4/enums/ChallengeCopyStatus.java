package ar.edu.utn.frc.tup.p4.enums;

/**
 * Lifecycle of one practical challenge copy. A copy is idempotent while it is
 * COMPLETED; a copy that could not finish leaves a durable marker so a retry
 * never creates a second repository.
 */
public enum ChallengeCopyStatus {
    /** The copy is being produced; a concurrent replay is refused as a conflict. */
    IN_PROGRESS,
    /** The destination repository and its content are complete. */
    COMPLETED,
    /** The repository was created but the copy could not finish; it must be cleaned up. */
    CLEANUP_PENDING,
    /** Nothing was published; the same request may be retried. */
    FAILED
}
