package ar.edu.utn.frc.tup.p4.authoring.infrastructure;

import lombok.Data;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * M2M configuration of the LLM authoring client, bound from
 * {@code app.authoring.llm}.
 */
@Data
@Component
@ConfigurationProperties(prefix = "app.authoring.llm")
public class AuthoringLlmProperties {

    /** Default pause between remote status polls, in seconds. */
    private static final int POLL_INTERVAL_SECONDS = 3;

    /** Default pause between safety sweeps, in seconds. */
    private static final int EVENT_SWEEP_INTERVAL_SECONDS = 60;
    /** Default lease of one operation, in seconds. */
    private static final int DISPATCH_LEASE_SECONDS = 30;

    /** Default largest number of dispatch attempts. */
    private static final int MAX_DISPATCH_ATTEMPTS = 5;

    /** LLM service audience. */
    private String audience = "llm-service";

    /** Existing authoring/generation scope. */
    private String scope = "llm.generator.manage";

    /** Collection path of the durable requests. */
    private String requestsPath =
            "/api/llm/v1/courses/{course_cohort_id}/practical-change-set-requests";

    /** Whether the scheduled dispatcher runs. */
    private boolean dispatchEnabled = true;

    /** Pause between dispatch sweeps. */
    private Duration dispatchInterval = Duration.ofSeconds(2);

    /** Pause between remote status polls. */
    private Duration pollInterval = Duration.ofSeconds(POLL_INTERVAL_SECONDS);

    /** Whether the terminal status arrives as an llm.events event. */
    private boolean eventsEnabled;
    /** Pause between safety sweeps when events are enabled. */
    private Duration eventSweepInterval = Duration.ofSeconds(EVENT_SWEEP_INTERVAL_SECONDS);
    /** Lease the dispatcher takes on one operation. */
    private Duration dispatchLease = Duration.ofSeconds(DISPATCH_LEASE_SECONDS);

    /** Largest number of dispatch attempts. */
    private int maxDispatchAttempts = MAX_DISPATCH_ATTEMPTS;

    /**
     * Pause before the next status read of an operation already accepted by the LLM.
     * With events enabled the read is only a safety net for a lost notification.
     * @return the safety sweep interval, or the polling interval when events are off
     */
    public Duration effectivePollInterval() {
        return eventsEnabled ? eventSweepInterval : pollInterval;
    }
}
