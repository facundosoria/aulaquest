package com.utn.socialnotifications.chat.retention.policy;

import java.time.Period;
import java.util.UUID;

/**
 * Provides the academic channel retention policy of one organization (HU 5/2 - T02).
 *
 * <p>Reads PAR-16 and PAR-17 from Backoffice with the organization override winning over the platform
 * default, and keeps a local cache keyed by {@code (organization, parameter key)} that domain events
 * invalidate. There is no fixed fallback: without a usable value the operation fails.</p>
 */
@SuppressWarnings("PMD.CommentSize")
public interface RetentionPolicyProvider {

    /** Parameter key for academic channel retention duration. */
    String PARAM_RETENTION_PERIOD = "PAR-16";

    /** Parameter key for pre-expiration warning window. */
    String PARAM_WARNING_WINDOW = "PAR-17";

    /**
     * Gets the retention period for academic channels of an organization (PAR-16).
     *
     * @param organizationId organization that owns the channels.
     * @return retention period.
     * @throws RetentionPolicyUnavailableException when the parameter has no usable value.
     */
    Period retentionPeriod(UUID organizationId);

    /**
     * Gets the warning window before retention expiration of an organization (PAR-17).
     *
     * @param organizationId organization that owns the channels.
     * @return warning window period.
     * @throws RetentionPolicyUnavailableException when the parameter has no usable value.
     */
    Period warningWindow(UUID organizationId);

    /**
     * Drops one cached value of one organization, so the next read asks Backoffice again.
     *
     * @param organizationId organization whose override changed.
     * @param parameterKey changed parameter key.
     */
    void invalidate(UUID organizationId, String parameterKey);

    /**
     * Drops one parameter for every organization; used when the platform default changed.
     *
     * @param parameterKey changed parameter key.
     */
    void invalidateForAllOrganizations(String parameterKey);
}
