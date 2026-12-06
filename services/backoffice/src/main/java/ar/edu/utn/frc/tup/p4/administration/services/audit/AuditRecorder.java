package ar.edu.utn.frc.tup.p4.administration.services.audit;

/** Writes an append-only audit entry without making any remote call. */
public interface AuditRecorder {

    /** Saves sanitized snapshots in the caller's active read-write transaction.
     * @param record action with organization, event/entity types, key and kind
     * @throws IllegalStateException without an active read-write transaction
     * @throws IllegalArgumentException for invalid fields or snapshots
     */
    void record(AuditRecord record);
}
