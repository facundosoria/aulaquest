package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import ar.edu.utn.frc.tup.p4.services.MembershipRevalidationService;
import ar.edu.utn.frc.tup.p4.services.OrderConfirmationService;
import ar.edu.utn.frc.tup.p4.services.PurchaseRollbackService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Confirms an {@code ITEM_CREDITED} purchase, or rolls it back when the
 * credit arrived after the confirmation deadline (US-7697 T03). Bundles the
 * confirmation service, the deadline policy and the rollback port into one
 * constructor parameter of {@code OrderItemProvisionServiceImpl}, whose
 * constructor is at Checkstyle's 7-parameter cap; same precedent as
 * {@code OrderConfirmationPublishSettings}.
 *
 * <p>Under Task #14242 (GitHub #358 point 3.3), the {@code ITEM_CREDITED} path
 * delegates membership revalidation and confirmation off-thread via
 * {@link #rollBackOrCheckLater}, leaving the synchronous
 * {@link #confirmOrRollBack(Long, boolean)} path in place for synchronous
 * flows (e.g. LIFE, coins, AI_CREDITS).</p>
 */
@Component
public class ConfirmationDeadlineGuard {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(ConfirmationDeadlineGuard.class);

    /**
     * Saga step 3 (US-138 T05, D4): confirms an on-time purchase.
     */
    private final OrderConfirmationService orderConfirmationService;

    /**
     * Policy telling whether the confirmation deadline has passed.
     */
    private final ConfirmationDeadlinePolicy policy;

    /**
     * Port undoing a purchase credited too late to confirm.
     */
    private final PurchaseRollbackService purchaseRollbackService;

    /**
     * Rechecks the membership right before confirming an on-time purchase
     * (US-8403, DEC-021).
     */
    private final MembershipRevalidationService membershipRevalidationService;

    /**
     * Trigger requesting off-thread membership revalidation and confirmation
     * after the current transaction commits (Task #14242).
     */
    private final PurchaseMembershipCheckTrigger membershipCheckTrigger;

    /**
     * Synchronous order hold transport support.
     */
    private final OrderHoldSyncSupport syncSupport;

    /**
     * Primary constructor autowired by Spring with all collaborators.
     *
     * @param confirmationService confirmation service
     * @param deadlinePolicy deadline policy
     * @param rollbackService rollback service
     * @param revalidationService membership service
     * @param checkTrigger membership trigger
     * @param orderHoldSyncSupport synchronous transport support
     */
    @Autowired
    public ConfirmationDeadlineGuard(OrderConfirmationService confirmationService,
            ConfirmationDeadlinePolicy deadlinePolicy,
            PurchaseRollbackService rollbackService,
            MembershipRevalidationService revalidationService,
            PurchaseMembershipCheckTrigger checkTrigger,
            OrderHoldSyncSupport orderHoldSyncSupport) {
        this.orderConfirmationService = confirmationService;
        this.policy = deadlinePolicy;
        this.purchaseRollbackService = rollbackService;
        this.membershipRevalidationService = revalidationService;
        this.membershipCheckTrigger = checkTrigger;
        this.syncSupport = orderHoldSyncSupport;
    }

    /**
     * Preserves backwards-compatible constructor for existing tests.
     *
     * @param confirmationService confirmation service
     * @param deadlinePolicy deadline policy
     * @param rollbackService rollback service
     * @param revalidationService membership service
     * @param checkTrigger membership trigger
     */
    public ConfirmationDeadlineGuard(OrderConfirmationService confirmationService,
            ConfirmationDeadlinePolicy deadlinePolicy,
            PurchaseRollbackService rollbackService,
            MembershipRevalidationService revalidationService,
            PurchaseMembershipCheckTrigger checkTrigger) {
        this(confirmationService, deadlinePolicy, rollbackService,
                revalidationService, checkTrigger, null);
    }

    /**
     * Tells whether order hold confirmations run synchronously outside transactions.
     *
     * @return {@code true} when transport is http or mock
     */
    public boolean isSync() {
        return syncSupport != null && syncSupport.isSync();
    }

    /**
     * Tells whether an order still at {@code ITEM_PROVISION_REQUESTED} is
     * past its confirmation deadline.
     *
     * @param order order to check, before its {@code ITEM_PROVISIONED}
     *     transition
     * @return {@code true} when the credit arrived too late to confirm
     */
    public boolean isPastDeadline(OrderEntity order) {
        return policy.isPastRequestedDeadline(order);
    }

    /**
     * Pins {@code holdExpiresAt} for legacy orders whose deadline is still
     * derived from {@code updatedAt}.
     *
     * <p>Must be called before any status transition, because
     * {@code transitionTo} rewrites {@code updatedAt}.</p>
     *
     * @param order order to check and pin if legacy
     */
    public void pinLegacyHoldExpiry(OrderEntity order) {
        policy.pinLegacyHoldExpiry(order);
    }

    /**
     * Rolls the purchase back when the credit was late or the membership is
     * no longer valid, otherwise confirms it (US-7697 T03, US-8403).
     *
     * @param orderId persisted order identifier, at {@code ITEM_PROVISIONED}
     * @param pastDeadline result of {@link #isPastDeadline(OrderEntity)}
     */
    public void confirmOrRollBack(Long orderId, boolean pastDeadline) {
        if (pastDeadline) {
            LOGGER.warn("ITEM_CREDITED arrived after the confirmation deadline; rolling back instead of "
                    + "confirming orderId={}", orderId);
            purchaseRollbackService.rollback(orderId, OrderCancellationReason.CONFIRMATION_DEADLINE_EXCEEDED);
            return;
        }
        if (membershipRevalidationService.isNoLongerValid(orderId)) {
            LOGGER.warn("Membership is no longer valid; rolling back instead of confirming orderId={}", orderId);
            purchaseRollbackService.rollback(orderId, OrderCancellationReason.MEMBERSHIP_NO_LONGER_VALID);
            return;
        }
        orderConfirmationService.confirmOrder(orderId);
    }

    /**
     * Rolls the purchase back when the credit arrived after the confirmation
     * deadline (without HTTP calls), or marks the order as pending membership
     * check and schedules off-thread revalidation after commit
     * (Task #14242, GitHub #358 point 3.3).
     *
     * <p>Does NOT call {@link MembershipRevalidationService} nor
     * {@link OrderConfirmationService}. Legacy orders must be pinned prior to
     * transition via {@link #pinLegacyHoldExpiry(OrderEntity)}.</p>
     *
     * @param order order entity at {@code ITEM_PROVISIONED}
     * @param pastDeadline result of {@link #isPastDeadline(OrderEntity)}
     */
    public void rollBackOrCheckLater(OrderEntity order, boolean pastDeadline) {
        if (pastDeadline) {
            LOGGER.warn("ITEM_CREDITED arrived after the confirmation deadline; rolling back instead of "
                    + "confirming orderId={}", order.getId());
            purchaseRollbackService.rollback(order.getId(), OrderCancellationReason.CONFIRMATION_DEADLINE_EXCEEDED);
            return;
        }
        order.markMembershipCheckPending();
        membershipCheckTrigger.requestAfterCommit(order.getId());
    }
}
