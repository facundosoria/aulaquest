package ar.edu.utn.frc.tup.p4.dtos.orderholds;

import java.util.UUID;

/**
 * Domain request to confirm an existing coin hold synchronously in Accounting.
 *
 * @param organizationId organization tenant identifier
 * @param holdId identifier of the hold to confirm
 * @param requestId idempotency key
 * @param settlement optional settlement strategy
 */
public record OrderHoldConfirmRequest(
        UUID organizationId,
        UUID holdId,
        UUID requestId,
        String settlement
) {

    /**
     * Convenience constructor without settlement strategy.
     *
     * @param targetOrganizationId organization tenant identifier
     * @param targetHoldId identifier of the hold to confirm
     * @param clientRequestId idempotency key
     */
    public OrderHoldConfirmRequest(UUID targetOrganizationId, UUID targetHoldId, UUID clientRequestId) {
        this(targetOrganizationId, targetHoldId, clientRequestId, null);
    }

    /**
     * Convenience constructor parsing holdId from a string.
     *
     * @param targetOrganizationId organization tenant identifier
     * @param targetHoldId string representation of the hold UUID
     * @param clientRequestId idempotency key
     * @param settlementStrategy optional settlement strategy
     */
    public OrderHoldConfirmRequest(UUID targetOrganizationId, String targetHoldId,
                                   UUID clientRequestId, String settlementStrategy) {
        this(targetOrganizationId, UUID.fromString(targetHoldId), clientRequestId, settlementStrategy);
    }
}
