package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Settings of the deadline freeze job (SES-015, SES-016), under {@code app.assessment.deadline-freeze}.
 * The job runs unless {@code app.assessment.deadline-freeze.enabled} is explicitly false; it does
 * not depend on {@code app.assessment.enabled} (SES-012).
 *
 * @param initialDelay time between the start of the instance and the first run, which catches up
 *        every attempt whose deadline passed while no instance was running
 * @param interval time between the end of a run and the start of the next one
 * @param batchSize attempts read and frozen per batch
 * @param maxBatchesPerRun batches one run processes at most; the rest waits for the next run
 * @param maxDispatchAge how long a dispatch intent may stay unacknowledged before the retry stops
 *        handing it over. A delivery that never went out is retried on every run, and each retry
 *        reads the tree from the provider; past this age the retry is pointless work, so the intent
 *        is left set and simply not selected any more. The attempt stays visible in the table with
 *        {@code dispatch_pending} set, which is the trail an operator needs to reconfigure the
 *        workspace and hand it over by hand
 */
@ConfigurationProperties(prefix = "app.assessment.deadline-freeze")
@SuppressWarnings("PMD.CommentSize")
public record DeadlineFreezeProperties(
        @DefaultValue("PT10S") Duration initialDelay,
        @DefaultValue("PT30S") Duration interval,
        @DefaultValue("50") int batchSize,
        @DefaultValue("20") int maxBatchesPerRun,
        @DefaultValue("PT1H") Duration maxDispatchAge) {

    /** Smallest allowed value of the batch settings. */
    private static final int MIN_BATCH_SETTING = 1;

    /** Validates every setting at startup. */
    @ConstructorBinding
    public DeadlineFreezeProperties {
        requirePositive(initialDelay, "app.assessment.deadline-freeze.initial-delay");
        requirePositive(interval, "app.assessment.deadline-freeze.interval");
        requirePositive(maxDispatchAge, "app.assessment.deadline-freeze.max-dispatch-age");
        if (batchSize < MIN_BATCH_SETTING) {
            throw new IllegalArgumentException("app.assessment.deadline-freeze.batch-size must be at least 1");
        }
        if (maxBatchesPerRun < MIN_BATCH_SETTING) {
            throw new IllegalArgumentException(
                    "app.assessment.deadline-freeze.max-batches-per-run must be at least 1");
        }
    }

    private static void requirePositive(Duration value, String name) {
        if (value == null || value.isNegative() || value.isZero()) {
            throw new IllegalArgumentException(name + " must be a positive duration");
        }
    }
}
