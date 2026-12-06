package ar.edu.utn.frc.tup.p4.administration.services.audit;

import lombok.Value;
import org.springframework.stereotype.Component;

/** Holds a pre-resolved identity for the current synchronous MVC request. */
@Component
@SuppressWarnings("PMD.AtLeastOneConstructor") // default constructor is enough
public class AuditActorContext {

    /** Thread-confined state, removed when the request completes. */
    private final ThreadLocal<Resolved> current = new ThreadLocal<>();

    /** Stores the directory result without performing any remote work.
     * @param actorId Gateway person identifier
     * @param actorName nullable historical display name
     */
    public final void set(String actorId, String actorName) {
        current.set(new Resolved(actorId, actorName));
    }

    /** Returns the resolved person identifier.
     * @return identifier or null outside a resolved request
     */
    public final String getActorId() {
        Resolved resolved = current.get();
        return resolved == null ? null : resolved.getActorId();
    }

    /** Returns the historical display name.
     * @return display name or null when unavailable
     */
    public final String getActorName() {
        Resolved resolved = current.get();
        return resolved == null ? null : resolved.getActorName();
    }

    /** Removes state before the servlet thread can be reused. */
    public final void clear() {
        current.remove();
    }

    /** Immutable request-local directory result. */
    @Value
    private static class Resolved {
        /** Gateway person identifier. */
        private final String actorId;
        /** Nullable directory display name. */
        private final String actorName;
    }
}
