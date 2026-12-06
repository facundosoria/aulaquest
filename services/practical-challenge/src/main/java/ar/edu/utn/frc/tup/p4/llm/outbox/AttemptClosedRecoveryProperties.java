package ar.edu.utn.frc.tup.p4.llm.outbox;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import java.time.Duration;

/** @param enabled explicit recovery rollout
 * @param initialDelay startup catch-up delay
 * @param interval delay between bounded scans
 * @param batchSize candidates per batch
 * @param maxBatchesPerRun maximum batches processed in one run */
@ConfigurationProperties(prefix = "app.llm.outbox-recovery")
public record AttemptClosedRecoveryProperties(@DefaultValue("false") boolean enabled,
        @DefaultValue("PT10S") Duration initialDelay, @DefaultValue("PT1M") Duration interval,
        @DefaultValue("25") int batchSize, @DefaultValue("4") int maxBatchesPerRun) {
    /** Validates scan bounds and scheduling settings at startup. */
    public AttemptClosedRecoveryProperties {
        positive(initialDelay, "initial-delay");
        positive(interval, "interval");
        if (batchSize < 1 || maxBatchesPerRun < 1) {
            throw new IllegalArgumentException("LLM outbox recovery batch settings must be positive");
        }
    }

    private static void positive(Duration value, String setting) {
        if (value == null || value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException("LLM outbox recovery " + setting + " must be a positive duration");
        }
    }
}
