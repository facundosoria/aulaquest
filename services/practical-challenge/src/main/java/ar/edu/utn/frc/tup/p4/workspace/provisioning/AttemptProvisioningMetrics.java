package ar.edu.utn.frc.tup.p4.workspace.provisioning;

import ar.edu.utn.frc.tup.p4.workspace.observability.ProvisioningTimings;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Outcome meters of the asynchronous attempt provisioning (spec 5.4): how many
 * runs reach READY, how many end FAILED (tagged with the stable error code) and
 * how long a successful run takes from its claim to READY. It mirrors
 * {@link ProvisioningTimings}: one structured INFO line per outcome and a
 * Micrometer meter only when the application has a registry, so unit-built
 * collaborators keep working without one.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class AttemptProvisioningMetrics {

    /** Counter of a provisioning that reached READY. */
    public static final String READY_COUNTER = "provisioning.attempt.ready";

    /** Counter of a provisioning that ended FAILED. */
    public static final String FAILED_COUNTER = "provisioning.attempt.failed";

    /** Timer from the claim of the successful run to READY. */
    public static final String TIME_TO_READY = "provisioning.attempt.time.to.ready";

    /** Logger of every outcome line, shared with the provisioning timings. */
    private static final Logger LOG = LoggerFactory.getLogger(ProvisioningTimings.LOGGER_NAME);

    /** Registry, if the application has one. */
    private final ObjectProvider<MeterRegistry> registry;

    /**
     * Creates the meters on top of the optional meter registry.
     * @param meterRegistry the registry, if the application has one
     */
    @Autowired
    public AttemptProvisioningMetrics(ObjectProvider<MeterRegistry> meterRegistry) {
        this.registry = meterRegistry;
    }

    /**
     * Creates meters that only log, for collaborators built without Spring.
     * @return meters without a meter registry
     */
    public static AttemptProvisioningMetrics logOnly() {
        return new AttemptProvisioningMetrics(null);
    }

    /**
     * Records a provisioning that reached READY.
     * @param elapsedMillis the time from the claim of the successful run to READY
     */
    public void ready(long elapsedMillis) {
        LOG.info("attempt_ready duration_ms={}", elapsedMillis);
        if (registry != null) {
            registry.ifAvailable(meters -> {
                Counter.builder(READY_COUNTER).register(meters).increment();
                Timer.builder(TIME_TO_READY).register(meters).record(Duration.ofMillis(elapsedMillis));
            });
        }
    }

    /**
     * Records a provisioning that gave up.
     * @param errorCode the stable code stored on the row
     */
    public void failed(String errorCode) {
        LOG.info("attempt_failed code={}", errorCode);
        if (registry != null) {
            registry.ifAvailable(meters -> Counter.builder(FAILED_COUNTER)
                    .tag("reason", errorCode).register(meters).increment());
        }
    }
}
