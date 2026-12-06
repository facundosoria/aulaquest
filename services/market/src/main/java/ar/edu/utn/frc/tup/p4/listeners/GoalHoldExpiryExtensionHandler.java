package ar.edu.utn.frc.tup.p4.listeners;

import ar.edu.utn.frc.tup.p4.dtos.bank.HoldsExpiryExtendedDto;

/**
 * Port handling the outcome of a collective goal's hold-expiry extension
 * command (US-9477 T01 / Task-9551). Implementations apply the result to
 * the collective goal aggregate.
 */
public interface GoalHoldExpiryExtensionHandler {

    /**
     * Applies a successful holds expiry extension for a collective goal.
     *
     * @param goalId the collective goal identifier
     * @param result the extension result containing extended hold IDs
     */
    void applyExtended(Long goalId, HoldsExpiryExtendedDto result);

    /**
     * Applies a rejected holds expiry extension for a collective goal.
     *
     * @param goalId the collective goal identifier
     * @param reason rejection reason code (e.g. {@code INVALID_TTL})
     */
    void applyRejected(Long goalId, String reason);
}
