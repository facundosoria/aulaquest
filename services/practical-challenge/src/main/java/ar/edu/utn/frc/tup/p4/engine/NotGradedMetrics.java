package ar.edu.utn.frc.tup.p4.engine;

import ar.edu.utn.frc.tup.p4.enums.CorrectionReason;

import io.micrometer.core.instrument.MeterRegistry;

import org.springframework.beans.factory.ObjectProvider;

/**
 * Counts the corrections that end without a grade, by reason, so a spike of
 * environment failures (a broken test suite, a run that reports nothing) is
 * seen on a dashboard and not only in the logs. Without a registry it does
 * nothing.
 */
public final class NotGradedMetrics {

    /**
     * Name of the counter.
     */
    public static final String COUNTER = "engine.correction.not_graded";

    /**
     * Name of the tag that carries the {@link CorrectionReason}.
     */
    public static final String REASON_TAG = "reason";

    private NotGradedMetrics() {
    }

    /**
     * Counts one correction that ended without a grade.
     * @param registry the registry, if the application has one
     * @param reason why it was not graded
     */
    public static void record(ObjectProvider<MeterRegistry> registry, CorrectionReason reason) {
        registry.ifAvailable(meters -> meters.counter(COUNTER, REASON_TAG,
                reason == null ? "UNKNOWN" : reason.name()).increment());
    }
}
