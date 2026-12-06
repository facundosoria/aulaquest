package ar.edu.utn.frc.tup.p4.administration.services.audit;

/** Queries whether a source event already has a persisted audit entry. */
public interface AuditSourceLookup {

    /**
     * Checks whether a durable audit entry exists for the given source identity.
     *
     * @param source producing subsystem identifier
     * @param sourceEventId unique event identifier within that source
     * @return true when a row with the same source and event id exists
     */
    boolean existsBySourceAndSourceEventId(String source, String sourceEventId);
}
