package com.utn.socialnotifications.chat.retention.policy;

import java.util.UUID;

/**
 * Signals that the retention parameter of an organization has no usable value.
 *
 * <p>Retention decides when channels become eligible for deletion or anonymization, so a missing,
 * unreachable or malformed parameter never turns into a fixed default: the operation fails and the
 * caller retries it later.</p>
 */
public final class RetentionPolicyUnavailableException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     *
     * @param organizationId organization whose parameter could not be resolved.
     * @param parameterKey parameter key (for example PAR-16).
     * @param reason why the value is not usable.
     */
    public RetentionPolicyUnavailableException(final UUID organizationId, final String parameterKey,
                                               final String reason) {
        super("Retention parameter " + parameterKey + " is not usable for organization "
                + organizationId + ": " + reason);
    }
}
