package ar.edu.utn.frc.tup.p4.attempts.integration;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Configuration properties for practical workspace provisioning retries.
 */
@Component
public class PracticalProvisioningProperties {

    /** Default technical workspace deadline, one week in hours (G09-HU39). */
    public static final long DEFAULT_WORKSPACE_DEADLINE_HOURS = 168;

    /** Maximum status verification polling attempts. */
    private final int maxAttempts;

    /** Delay between status verification polling attempts in milliseconds. */
    private final long retryDelayMs;

    /** Technical Tema 05 workspace deadline when the attempt has none (G09-HU39). */
    private final long workspaceDeadlineHours;

    /**
     * Initializes provisioning retry properties.
     *
     * @param configuredMaxAttempts configured maximum polling attempts
     * @param configuredRetryDelayMs configured delay between attempts in milliseconds
     * @param configuredWorkspaceDeadlineHours technical workspace deadline in hours
     */
    @Autowired
    public PracticalProvisioningProperties(
            @Value("${app.practical-challenge.provisioning.max-attempts:3}")
            int configuredMaxAttempts,
            @Value("${app.practical-challenge.provisioning.retry-delay-ms:500}")
            long configuredRetryDelayMs,
            @Value("${app.practical-challenge.provisioning.workspace-deadline-hours:168}")
            long configuredWorkspaceDeadlineHours) {
        this.maxAttempts = Math.max(1, configuredMaxAttempts);
        this.retryDelayMs = Math.max(0, configuredRetryDelayMs);
        this.workspaceDeadlineHours = Math.max(1, configuredWorkspaceDeadlineHours);
    }

    /**
     * Returns the maximum polling attempts.
     *
     * @return maximum polling attempts
     */
    public int getMaxAttempts() {
        return maxAttempts;
    }

    /**
     * Returns the delay between polling attempts in milliseconds.
     *
     * @return delay in milliseconds
     */
    public long getRetryDelayMs() {
        return retryDelayMs;
    }

    /**
     * Returns the technical workspace deadline in hours.
     *
     * @return workspace deadline hours
     */
    public long getWorkspaceDeadlineHours() {
        return workspaceDeadlineHours;
    }
}
