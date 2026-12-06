package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.shared.integration.administration.ParameterCache;
import ar.edu.utn.frc.tup.p4.shared.integration.administration.ParameterCatalog;
import java.time.Duration;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Configuration properties for attempt correction expiration deadlines.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class AttemptExpirationProperties {

    /** Default manual grading deadline in hours (7 days). */
    public static final long DEFAULT_MANUAL_DEADLINE_HOURS = ParameterCatalog.MANUAL_DEADLINE_HOURS_DEFAULT;
    /** Default abandoned attempt deadline in hours (2 days). */
    public static final long DEFAULT_ABANDONED_DEADLINE_HOURS = ParameterCatalog.ABANDONED_DEADLINE_HOURS_DEFAULT;
    /** Default age after which a synchronous opening that never activated is cancelled. */
    public static final long DEFAULT_SYNC_PROVISIONING_TIMEOUT_HOURS = 1L;

    /** Practical challenge correction deadline fallback. */
    private final Duration practicalDeadline;
    /** Theoretical challenge correction deadline fallback. */
    private final Duration theoreticalDeadline;
    /** Manual grading deadline fallback. */
    private final Duration manualDeadline;
    /** Inactive abandoned attempt deadline fallback. */
    private final Duration abandonedDeadline;
    /** Age after which a synchronous opening that never activated is cancelled. */
    private final Duration syncProvisioningTimeout;
    /** Manual grading expiration feature flag. */
    private final boolean manualExpirationEnabled;
    /** Optional dynamic parameter cache from Backoffice events (issue #360). */
    private ParameterCache parameterCache;

    /**
     * Injects the optional dynamic parameter cache updated by Backoffice events.
     *
     * @param cache dynamic parameter cache
     */
    @Autowired(required = false)
    public void setParameterCache(ParameterCache cache) {
        this.parameterCache = cache;
    }

    /**
     * Backward-compatible constructor for all deadlines with manual expiration disabled by default.
     *
     * @param practicalDeadlineHours configured practical deadline in hours
     * @param theoreticalDeadlineHours configured theoretical deadline in hours
     * @param manualDeadlineHours configured manual grading deadline in hours
     * @param abandonedDeadlineHours configured abandoned attempt deadline in hours
     */
    public AttemptExpirationProperties(
            long practicalDeadlineHours,
            long theoreticalDeadlineHours,
            long manualDeadlineHours,
            long abandonedDeadlineHours) {
        this(practicalDeadlineHours, theoreticalDeadlineHours,
                manualDeadlineHours, abandonedDeadlineHours, false);
    }

    /**
     * Backward-compatible constructor for manual expiration control.
     *
     * @param practicalDeadlineHours configured practical deadline in hours
     * @param theoreticalDeadlineHours configured theoretical deadline in hours
     * @param manualDeadlineHours configured manual grading deadline in hours
     * @param abandonedDeadlineHours configured abandoned attempt deadline in hours
     * @param manualExpirationEnabledFlag whether manual grading expiration is enabled
     */
    public AttemptExpirationProperties(
            long practicalDeadlineHours,
            long theoreticalDeadlineHours,
            long manualDeadlineHours,
            long abandonedDeadlineHours,
            boolean manualExpirationEnabledFlag) {
        this(practicalDeadlineHours, theoreticalDeadlineHours, manualDeadlineHours, abandonedDeadlineHours,
                manualExpirationEnabledFlag, DEFAULT_SYNC_PROVISIONING_TIMEOUT_HOURS);
    }

    /** Initializes deadlines and operational switches.
     * @param practicalDeadlineHours practical deadline fallback in hours
     * @param theoreticalDeadlineHours theoretical deadline fallback in hours
     * @param manualDeadlineHours manual deadline fallback in hours
     * @param abandonedDeadlineHours abandonment deadline fallback in hours
     * @param manualExpirationEnabledFlag whether manual expiration is enabled
     * @param syncProvisioningTimeoutHours age before an unactivated synchronous opening is cancelled
     */
    @Autowired
    public AttemptExpirationProperties(
            @Value("${app.correction.deadline-hours.practical:${app.correction.deadline-hours:24}}")
            long practicalDeadlineHours,
            @Value("${app.correction.deadline-hours.theoretical:72}")
            long theoreticalDeadlineHours,
            @Value("${app.correction.deadline-hours.manual:168}")
            long manualDeadlineHours,
            @Value("${app.correction.deadline-hours.abandoned:48}")
            long abandonedDeadlineHours,
            @Value("${app.correction.manual-expiration-enabled:false}")
            boolean manualExpirationEnabledFlag,
            @Value("${app.attempts.sync-provisioning.timeout-hours:1}")
            long syncProvisioningTimeoutHours) {
        this.practicalDeadline = Duration.ofHours(practicalDeadlineHours);
        this.theoreticalDeadline = Duration.ofHours(theoreticalDeadlineHours);
        this.manualDeadline = Duration.ofHours(manualDeadlineHours);
        this.abandonedDeadline = Duration.ofHours(abandonedDeadlineHours);
        this.syncProvisioningTimeout = Duration.ofHours(Math.max(1, syncProvisioningTimeoutHours));
        this.manualExpirationEnabled = manualExpirationEnabledFlag;
    }

    /**
     * Backward-compatible constructor for practical and theoretical deadlines.
     *
     * @param practicalDeadlineHours configured practical deadline in hours
     * @param theoreticalDeadlineHours configured theoretical deadline in hours
     */
    public AttemptExpirationProperties(
            long practicalDeadlineHours,
            long theoreticalDeadlineHours) {
        this(practicalDeadlineHours, theoreticalDeadlineHours,
                DEFAULT_MANUAL_DEADLINE_HOURS, DEFAULT_ABANDONED_DEADLINE_HOURS);
    }

    /**
     * Returns the practical correction deadline, reading the dynamic parameter cache when present.
     *
     * @return practical duration
     */
    public Duration getPracticalDeadline() {
        return getPracticalDeadline(null);
    }

    /** Returns practical deadline using the organization's dynamic configuration.
     * @param organizationId organization owning the attempt, or {@code null} for platform fallback
     * @return practical duration
     */
    public Duration getPracticalDeadline(UUID organizationId) {
        return resolveHours(organizationId, ParameterCatalog.PRACTICAL_DEADLINE_HOURS_KEY, practicalDeadline);
    }

    /**
     * Returns the theoretical correction deadline, reading the dynamic parameter cache when present.
     *
     * @return theoretical duration
     */
    public Duration getTheoreticalDeadline() {
        return getTheoreticalDeadline(null);
    }

    /** Returns theoretical deadline using the organization's dynamic configuration.
     * @param organizationId organization owning the attempt, or {@code null} for platform fallback
     * @return theoretical duration
     */
    public Duration getTheoreticalDeadline(UUID organizationId) {
        return resolveHours(organizationId, ParameterCatalog.THEORETICAL_DEADLINE_HOURS_KEY, theoreticalDeadline);
    }

    /**
     * Returns the manual grading deadline, reading the dynamic parameter cache when present.
     *
     * @return manual grading duration
     */
    public Duration getManualDeadline() {
        return getManualDeadline(null);
    }

    /** Returns manual grading deadline using the organization's dynamic configuration.
     * @param organizationId organization owning the attempt, or {@code null} for platform fallback
     * @return manual grading duration
     */
    public Duration getManualDeadline(UUID organizationId) {
        return resolveHours(organizationId, ParameterCatalog.MANUAL_DEADLINE_HOURS_KEY, manualDeadline);
    }

    /**
     * Returns the inactive abandoned attempt deadline, reading the dynamic parameter cache when present.
     *
     * @return abandoned duration
     */
    public Duration getAbandonedDeadline() {
        return getAbandonedDeadline(null);
    }

    /** Returns abandonment deadline using the organization's dynamic configuration.
     * @param organizationId organization owning the attempt, or {@code null} for platform fallback
     * @return abandonment duration
     */
    public Duration getAbandonedDeadline(UUID organizationId) {
        return resolveHours(organizationId, ParameterCatalog.ABANDONED_DEADLINE_HOURS_KEY, abandonedDeadline);
    }

    private Duration resolveHours(UUID organizationId, String key, Duration fallback) {
        if (parameterCache == null) {
            return fallback;
        }
        int fallbackHours = Math.toIntExact(fallback.toHours());
        int hours = parameterCache.getBoundedInteger(
                organizationId,
                key,
                fallbackHours,
                ParameterCatalog.MIN_DEADLINE_HOURS,
                ParameterCatalog.MAX_DEADLINE_HOURS);
        return Duration.ofHours(hours);
    }

    /**
     * Returns the age after which a synchronous opening that never activated is cancelled.
     *
     * @return provisioning age bound
     */
    public Duration getSyncProvisioningTimeout() {
        return syncProvisioningTimeout;
    }

    /**
     * Returns whether manual grading expiration is enabled.
     *
     * @return true if manual expiration is enabled
     */
    public boolean isManualExpirationEnabled() {
        return manualExpirationEnabled;
    }
}
