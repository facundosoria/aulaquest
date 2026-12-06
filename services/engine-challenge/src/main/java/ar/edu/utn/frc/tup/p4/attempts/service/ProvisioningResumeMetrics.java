package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import java.time.Clock;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;

/**
 * Counts synchronous openings past the provisioning age
 * that recorded remote work: the stale sweep leaves them
 * pending until the student resumes them. Read on scrape.
 */
@RequiredArgsConstructor
public class ProvisioningResumeMetrics implements MeterBinder {
    /** Openings waiting for the student to resume them. */
    public static final String PENDING_RESUME_METRIC = "engine.attempt.provisioning.pending_resume";

    /** Attempt storage. */
    private final AttemptRepository attempts;
    /** Provisioning age shared with the stale sweep. */
    private final AttemptExpirationProperties expiration;
    /** Application clock. */
    private final Clock clock;

    /** Registers the pending-resume gauge.
     * @param registry application meter registry
     */
    @Override
    public void bindTo(MeterRegistry registry) {
        Gauge.builder(PENDING_RESUME_METRIC, this, metrics -> metrics.pending())
                .description("Synchronous openings past the provisioning age kept for the student to resume")
                .register(registry);
    }

    private double pending() {
        java.time.Duration age = expiration.getSyncProvisioningTimeout();
        // Same switch as the stale sweep: without a provisioning age nothing is stale.
        if (age == null || age.isZero() || age.isNegative()) {
            return 0;
        }
        return attempts.countSyncProvisioningPendingResume(LocalDateTime.now(clock).minus(age));
    }
}
