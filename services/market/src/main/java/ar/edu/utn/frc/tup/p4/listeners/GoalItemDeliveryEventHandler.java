package ar.edu.utn.frc.tup.p4.listeners;

/**
 * Seam the Accounting item handlers apply the answers for collective goal
 * contributions through (US-9472 T04, US-9474 T04; DEC-029 D17), the goal
 * counterpart of {@code OrderItemProvisionService}. Called inside the
 * handler's transaction, right after the event is marked processed, so the
 * contribution's change and the dedupe row commit together.
 */
public interface GoalItemDeliveryEventHandler {

    /**
     * Applies an {@code ITEM_CREDITED} of a contribution's reward item.
     *
     * @param contributionId the resolved goal contribution identifier
     * @param itemInstanceId the credited item instance, as Accounting reports it
     */
    void applyItemCredited(Long contributionId, String itemInstanceId);

    /**
     * Applies an {@code ITEM_CREDIT_FAILED} of a contribution's reward item.
     *
     * @param contributionId the resolved goal contribution identifier
     * @param reason the failure reason code, as Accounting reports it
     */
    void applyItemCreditFailed(Long contributionId, String reason);
}
