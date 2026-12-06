package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.TelemetryQueryException;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.TelemetryProperties;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;

/**
 * Non-queuing, bounded admission; entries exist only during active actor reads.
 */
@Component
public class TelemetryAdmission {
    /** Per-instance budgets. */
    private final TelemetryProperties properties;
    /** In-flight actor counts; synchronized together with the total. */
    private final Map<String, Integer> actors = new HashMap<>();
    /** Total admitted requests. */
    private int total;

    /** Creates non-queuing admission.
     * @param limits query budgets
     */
    public TelemetryAdmission(TelemetryProperties limits) {
        this.properties = limits;
    }

    /** Admits a read or fails before adding remote or database work.
     * @param actor gateway-validated caller
     * @return idempotently closeable admission
     */
    public synchronized Permit acquire(String actor) {
        int count = actors.getOrDefault(actor, 0);
        if (total >= properties.globalConcurrency() || count >= properties.perActorConcurrency()) {
            throw new TelemetryQueryException(TelemetryQueryException.Code.BUSY);
        }
        actors.put(actor, count + 1);
        total++;
        return new Permit(actor);
    }

    /**
     * Releases admission on every controller exit, including access/audit errors.
     */
    public final class Permit implements AutoCloseable {
        /** Admitted actor. */
        private final String actor;
        /** Prevents double release. */
        private boolean closed;

        /** Creates a single admitted slot.
         * @param actorId admitted actor
         */
        private Permit(String actorId) {
            this.actor = actorId;
        }

        @Override
        public void close() {
            synchronized (TelemetryAdmission.this) {
                if (!closed) {
                    actors.computeIfPresent(actor, (key, value) -> value == 1 ? null : value - 1);
                    total--;
                    closed = true;
                }
            }
        }
    }
}
