package ar.edu.utn.frc.tup.p4.assessment.session.application;

import io.micrometer.core.instrument.MeterRegistry;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionLiveness;
import java.util.function.Consumer;

/**
 * Counters of the assessment sessions, so a dashboard sees pairing, session
 * changes and failed sweeps and not only the logs. Without a registry it does
 * nothing. No tag carries an id, a token or a code.
 */
@Component
public class SessionMetrics {

    /** Counter of the session events, tagged by type. */
    public static final String EVENTS = "assessment.session.events";

    /** Counter of the pairing codes issued. */
    public static final String CODES_ISSUED = "assessment.pairing.codes.issued";

    /** Counter of the sweeper runs that failed on a session, tagged by job. */
    public static final String SWEEP_FAILURES = "assessment.session.sweep.failures";

    /** Registry, if the application has one. */
    private final ObjectProvider<MeterRegistry> registry;

    /**
     * Creates the counters.
     * @param meterRegistry the registry, if the application has one
     */
    public SessionMetrics(ObjectProvider<MeterRegistry> meterRegistry) {
        this.registry = meterRegistry;
        safely(meters -> {
            for (SessionLiveness state : SessionLiveness.values()) {
                meters.counter("assessment.session.liveness.changes", "state", state.name());
            }
            meters.counter("assessment.session.event.failures", "reason", "INTERNAL_ERROR");
        });
    }

    /** Counts a durable liveness transition, independent of SERVER sink availability.
     * @param state new connection state from the closed domain catalog
     */
    public void livenessChanged(SessionLiveness state) {
        safely(meters -> meters.counter("assessment.session.liveness.changes",
                "state", state.name()).increment());
    }

    /** Counts a best-effort SERVER event sink failure, without exposing exception text. */
    public void eventFailed() {
        safely(meters -> meters.counter("assessment.session.event.failures",
                "reason", "INTERNAL_ERROR").increment());
    }

    /**
     * Counts a session event that was recorded.
     * @param type the event type
     */
    public void event(String type) {
        safely(meters -> meters.counter(EVENTS, "type", type).increment());
    }

    /** Counts a pairing code that was issued. */
    public void codeIssued() {
        safely(meters -> meters.counter(CODES_ISSUED).increment());
    }

    /**
     * Counts a session the sweeper could not handle.
     * @param job liveness or closure
     */
    public void sweepFailed(String job) {
        safely(meters -> meters.counter(SWEEP_FAILURES, "job", job).increment());
    }

    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    private void safely(Consumer<MeterRegistry> action) {
        try {
            registry.ifAvailable(action);
        } catch (RuntimeException ignored) {
            // A metric failure cannot interrupt a post-commit event append.
        }
    }
}
