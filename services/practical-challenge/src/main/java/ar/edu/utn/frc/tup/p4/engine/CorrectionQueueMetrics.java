package ar.edu.utn.frc.tup.p4.engine;

import io.micrometer.core.instrument.MeterRegistry;

import org.springframework.beans.factory.ObjectProvider;

/**
 * Counts what happens to the corrections in the sweeper's retry queue, so an outage of the sandbox
 * (a burst of give-ups) and the teacher's answer to it (a burst of requeues) are seen on a dashboard
 * and not only in the logs. Without a registry it does nothing.
 */
@SuppressWarnings("PMD.CommentSize")
public final class CorrectionQueueMetrics {

    /**
     * Name of the counter of corrections the sweeper gave up on after the sandbox never answered.
     */
    public static final String GIVEN_UP = "engine.correction.given_up";

    /**
     * Name of the counter of given-up corrections that a teacher put back in the queue.
     */
    public static final String REQUEUED = "engine.correction.requeued";

    /**
     * Name of the counter of corrections closed because the sandbox answered an idempotency conflict.
     */
    public static final String IDEMPOTENCY_CONFLICT = "engine.correction.idempotency_conflict";

    private CorrectionQueueMetrics() {
    }

    /**
     * Counts one correction the sweeper gave up on.
     * @param registry the registry, if the application has one
     */
    public static void countGivenUp(ObjectProvider<MeterRegistry> registry) {
        registry.ifAvailable(meters -> meters.counter(GIVEN_UP).increment());
    }

    /**
     * Counts one correction a teacher put back in the queue.
     * @param registry the registry, if the application has one
     */
    public static void countRequeued(ObjectProvider<MeterRegistry> registry) {
        registry.ifAvailable(meters -> meters.counter(REQUEUED).increment());
    }

    /**
     * Counts one correction closed because the sandbox answered an idempotency conflict.
     * @param registry the registry, if the application has one
     */
    public static void countIdempotencyConflict(ObjectProvider<MeterRegistry> registry) {
        registry.ifAvailable(meters -> meters.counter(IDEMPOTENCY_CONFLICT).increment());
    }
}
