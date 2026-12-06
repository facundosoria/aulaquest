package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.models.enums.OrderKind;
import ar.edu.utn.frc.tup.p4.entities.ChestOrderDrawEntity;
import ar.edu.utn.frc.tup.p4.clients.BankHoldClient;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldReleaseRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldReleaseReason;
import ar.edu.utn.frc.tup.p4.models.enums.CreditRetryKind;
import ar.edu.utn.frc.tup.p4.models.enums.ItemCreditFailureReason;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.services.CreditRetryService;
import ar.edu.utn.frc.tup.p4.services.OrderItemProvisionService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Optional;

/**
 * Implementation of {@link OrderItemProvisionService} (HD4-HD7). Mirrors
 * {@code OrderHoldServiceImpl}'s programmatic transaction shape: TX-A
 * transitions the order to {@code ITEM_PROVISION_REQUESTED} and publishes
 * {@code ITEM_CONFIRMED} through {@link ItemProvisionDispatcher}; TX-B
 * applies Accounting's {@code ITEM_CREDITED}, or {@link #failProvision}
 * runs the compensation sub-saga when the offer is missing.
 */
@Service
@RequiredArgsConstructor
public class OrderItemProvisionServiceImpl implements OrderItemProvisionService {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(OrderItemProvisionServiceImpl.class);

    /**
     * Release reason when the purchased offer no longer exists (HD6/HD7).
     */
    private static final String OFFER_NOT_FOUND_REASON = "OFFER_NOT_FOUND";

    /**
     * Failure reason when a chest order has no stored draw (US-12004 T04).
     */
    private static final String CHEST_DRAW_NOT_FOUND_REASON = "CHEST_DRAW_NOT_FOUND";

    /**
     * Failure reason when the stored copy of a chest prize lacks what
     * {@code ITEM_CONFIRMED} needs (US-12004 T04).
     */
    private static final String CHEST_PRIZE_NOT_DELIVERABLE_REASON = "CHEST_PRIZE_NOT_DELIVERABLE";

    /**
     * Fixed release reason sent to Accounting (US-138 T07, US-5193 T08):
     * this saga always releases with {@code PURCHASE_NOT_COMPLETED},
     * regardless of the Mercado-owned {@code reasonCode} passed to
     * {@link #failProvision}, which is kept only for logging.
     */
    private static final BankHoldReleaseReason RELEASE_REASON_PURCHASE_NOT_COMPLETED =
            BankHoldReleaseReason.PURCHASE_NOT_COMPLETED;

    /**
     * Repository used to reload and persist the order across TX-A/TX-B.
     */
    private final OrderRepository orderRepository;

    /**
     * Repository used to read the purchased offer's mechanics.
     */
    private final CourseCatalogOfferRepository offerRepository;

    /**
     * Dispatcher publishing {@code ITEM_CONFIRMED} to {@code market.events}.
     */
    private final ItemProvisionDispatcher itemProvisionDispatcher;

    /**
     * Client used to release the Banco hold during compensation (US-138 T07,
     * D1, KD13): a fire-and-forget outbox write, always carrying
     * {@code releaseReason = PURCHASE_NOT_COMPLETED}.
     */
    private final BankHoldClient bankHoldClient;

    /**
     * Programmatic transaction boundary (HD4): a distinct short transaction
     * per {@code execute}/{@code executeWithoutResult} call, so external calls
     * never hold a pooled DB connection.
     */
    private final TransactionTemplate transactionTemplate;

    /**
     * Effects of the compensation: releases the order's reserved stock unit
     * and writes the {@code PURCHASE_FAILED} notice (US-1051 T02).
     */
    private final OrderClosureEffects orderClosureEffects;

    /**
     * Confirms an on-time credit or rolls back a late one in the same
     * transaction as the {@code ITEM_PROVISIONED} transition (US-7697 T03).
     */
    private final ConfirmationDeadlineGuard confirmationDeadlineGuard;

    /**
     * Stored draw of a chest order (US-12004 T04): its prize, never an offer.
     */
    private final ChestOrderPrizes chestOrderPrizes;

    /**
     * Resends {@code ITEM_CONFIRMED} after a {@code TECHNICAL_FAILURE}
     * (tpi-market#427).
     */
    private final CreditRetryService creditRetryService;

    /**
     * TX-A outcome (US-138 T07, D1). {@code GUARD_MISS} and {@code DISPATCHED}
     * both mean "nothing further for {@link #requestProvision} to do";
     * {@code OFFER_MISSING} is the only outcome that still needs
     * {@link #failProvision} to run, after TX-A has committed.
     */
    private enum ProvisionOutcome {
        /**
         * The order was missing, or not currently at {@code HOLD_GRANTED}:
         * nothing to do.
         */
        GUARD_MISS,
        /**
         * The guard passed, but the purchased offer no longer exists:
         * compensation must run.
         */
        OFFER_MISSING,

        /**
         * A chest order has no stored draw: fail and release the hold.
         */
        DRAW_MISSING,

        /**
         * The stored copy of a chest prize has no template id or no name:
         * fail and release the hold.
         */
        PRIZE_NOT_DELIVERABLE,
        /**
         * The guard passed, the offer was found, and the
         * {@code ITEM_CONFIRMED} event was written to the outbox.
         */
        DISPATCHED,
        /**
         * US-7697 T01: a {@code LIFE} order has no item for Accounting to
         * credit; it reached {@code ITEM_PROVISIONED} without publishing
         * {@code ITEM_CONFIRMED}, and its hold is confirmed inside TX-A,
         * so a failed confirm leaves it at {@code HOLD_GRANTED}. Lives
         * are credited by {@code LIFE_PURCHASE_CONFIRMED} once the order
         * is {@code CONFIRMED} (transitional until US-7697 T08).
         */
        CONFIRM_DIRECTLY,
        /**
         * An {@code AI_CREDITS} order has no equipment item for Accounting to
         * credit; it reaches {@code ITEM_PROVISIONED} in TX-A and confirms outside
         * TX-A so that the pool deliverability HTTP check never holds a DB transaction.
         */
        CONFIRM_DIRECTLY_AI_CREDITS
    }

    /**
     * {@inheritDoc}
     *
     * <p>US-7697 T01: {@code ITEM_CONFIRMED} is a fire-and-forget outbox
     * event, written inside the same transaction as the
     * {@code ITEM_PROVISION_REQUESTED} transition (TX-A). Accounting's
     * {@code ITEM_CREDITED} answer arrives later, asynchronously, through
     * {@code AccountingItemCreditedEventHandler} calling
     * {@link #applyItemCredited}.
     */
    @Override
    public void requestProvision(Long orderId) {
        ProvisionOutcome outcome = transactionTemplate.execute(status -> {
            ProvisionOutcome started = executeProvisionStart(orderId);
            if (started == ProvisionOutcome.CONFIRM_DIRECTLY && !confirmationDeadlineGuard.isSync()) {
                // Joins TX-A for Kafka: a failure rolls back ITEM_PROVISIONED too.
                // LIFE has no item-credit deadline on its transitional path.
                confirmationDeadlineGuard.confirmOrRollBack(orderId, false);
            }
            return started;
        });
        if (outcome == ProvisionOutcome.CONFIRM_DIRECTLY_AI_CREDITS
                || (outcome == ProvisionOutcome.CONFIRM_DIRECTLY && confirmationDeadlineGuard.isSync())) {
            confirmationDeadlineGuard.confirmOrRollBack(orderId, false);
        } else if (outcome == ProvisionOutcome.OFFER_MISSING) {
            failProvision(orderId, OFFER_NOT_FOUND_REASON);
        } else if (outcome == ProvisionOutcome.DRAW_MISSING) {
            LOGGER.error("Chest order has no stored draw; cancelling and releasing the hold: orderId={}", orderId);
            failProvision(orderId, CHEST_DRAW_NOT_FOUND_REASON);
        } else if (outcome == ProvisionOutcome.PRIZE_NOT_DELIVERABLE) {
            LOGGER.error("Chest prize copy cannot be delivered (no template id or name); cancelling and "
                    + "releasing the hold: orderId={}", orderId);
            failProvision(orderId, CHEST_PRIZE_NOT_DELIVERABLE_REASON);
        }
    }

    /**
     * TX-A (HD4/HD6, D1): loads the order, transitions it to
     * {@code ITEM_PROVISION_REQUESTED}, and when the offer exists,
     * dispatches the provisioning step before this same transaction commits.
     *
     * @param orderId persisted order identifier, already at {@code HOLD_GRANTED}
     * @return the outcome of this transaction
     */
    private ProvisionOutcome executeProvisionStart(Long orderId) {
        OrderEntity order = loadGuarded(orderId, OrderStatus.HOLD_GRANTED);
        if (order == null) {
            return ProvisionOutcome.GUARD_MISS;
        }
        order.transitionTo(OrderStatus.ITEM_PROVISION_REQUESTED);
        if (order.getOrderKind() == OrderKind.CHEST) {
            return startChestPrize(order);
        }

        Optional<CourseCatalogOfferEntity> offer = offerRepository.findById(order.getOfferId());
        if (offer.isEmpty()) {
            return ProvisionOutcome.OFFER_MISSING;
        }
        ItemType offerType = offer.get().getItemType();
        if (offerType == ItemType.LIFE || offerType == ItemType.ROBOT_SKIN) {
            // A life and a skin have no item for Accounting to credit:
            // confirmed directly, no item event.
            order.transitionTo(OrderStatus.ITEM_PROVISIONED);
            return ProvisionOutcome.CONFIRM_DIRECTLY;
        }
        if (offerType == ItemType.AI_CREDITS) {
            order.transitionTo(OrderStatus.ITEM_PROVISIONED);
            return ProvisionOutcome.CONFIRM_DIRECTLY_AI_CREDITS;
        }
        itemProvisionDispatcher.dispatch(order, offer.get());
        return ProvisionOutcome.DISPATCHED;
    }

    /**
     * Starts the item step of a chest order from its stored draw: a life
     * (DEC-007), coins (DEC-034) or XP (DEC-033), credited only after the
     * charge, go
     * straight to {@code ITEM_PROVISIONED}, equipment publishes
     * {@code ITEM_CONFIRMED} with the copy (DEC-025).
     *
     * @param order the chest order, already at {@code ITEM_PROVISION_REQUESTED}
     * @return the outcome of the step
     */
    private ProvisionOutcome startChestPrize(OrderEntity order) {
        Optional<ChestOrderDrawEntity> draw = chestOrderPrizes.drawOf(order);
        if (draw.isEmpty()) {
            return ProvisionOutcome.DRAW_MISSING;
        }
        if (draw.get().isCoins() || draw.get().isXp()
                || draw.get().getItemSnapshot().getItemType() == ItemType.LIFE) {
            order.transitionTo(OrderStatus.ITEM_PROVISIONED);
            return ProvisionOutcome.CONFIRM_DIRECTLY;
        }
        if (draw.get().getItemSnapshot().getItemType() == ItemType.AI_CREDITS) {
            order.transitionTo(OrderStatus.ITEM_PROVISIONED);
            return ProvisionOutcome.CONFIRM_DIRECTLY_AI_CREDITS;
        }
        if (!deliverable(draw.get().getItemSnapshot())) {
            return ProvisionOutcome.PRIZE_NOT_DELIVERABLE;
        }
        itemProvisionDispatcher.dispatchChestPrize(order, draw.get());
        return ProvisionOutcome.DISPATCHED;
    }

    /**
     * Tells whether a prize copy has the identity {@code ITEM_CONFIRMED}
     * needs. The prize API always stores a complete copy; only data written
     * by hand can miss it, and it must not leave the hold taken.
     *
     * @param copy the stored copy of the prize
     * @return {@code true} when it has a template id and a name
     */
    private static boolean deliverable(AuctionItemSnapshot copy) {
        return copy.getTemplateId() != null && !copy.getTemplateId().isBlank()
                && copy.getItemName() != null && !copy.getItemName().isBlank();
    }

    /**
     * {@inheritDoc}
     *
     * <p>Moves the order to {@code ITEM_PROVISIONED} and either rolls it
     * back if
     * past the confirmation deadline or marks
     * {@code membershipCheckPending} and
     * schedules off-thread membership revalidation and confirmation
     * after commit
     * (Task #14242, GitHub #358 point 3.3).</p>
     */
    @Override
    public void applyItemCredited(Long orderId) {
        transactionTemplate.executeWithoutResult(status -> {
            OrderEntity order = loadGuarded(orderId, OrderStatus.ITEM_PROVISION_REQUESTED);
            if (order == null) {
                return;
            }
            // Pin legacy hold expiry before transitionTo rewrites updatedAt.
            // Pinning before isPastDeadline is equivalent for the check
            // and harmless if rolled back.
            confirmationDeadlineGuard.pinLegacyHoldExpiry(order);
            boolean pastDeadline = confirmationDeadlineGuard.isPastDeadline(order);
            order.transitionTo(OrderStatus.ITEM_PROVISIONED);
            confirmationDeadlineGuard.rollBackOrCheckLater(order, pastDeadline);
        });
    }

    /**
     * {@inheritDoc}
     *
     * <p>US-138 T07 (design KD13): collapses to a single transaction. The
     * release is now a fire-and-forget outbox command (D1), always carrying
     * {@code releaseReason = PURCHASE_NOT_COMPLETED} — it can no longer throw
     * synchronously, so the previous two-transaction shape (release outside
     * the transaction, then a separate finalize transaction, with a
     * best-effort reconciliation query on failure) is no longer needed. A
     * release rejection now arrives asynchronously as {@code HOLD_REJECTED},
     * logged {@code ERROR} by {@code AccountingHoldEventHandler} (bank-hold
     * "A HOLD_REJECTED answer to a release is never treated as released").
     */
    @Override
    public void failProvision(Long orderId, String reasonCode) {
        cancelAndReleaseHold(orderId, OrderCancellationReason.ITEM_PROVISION_FAILED, reasonCode);
    }

    /**
     * {@inheritDoc}
     *
     * <p>US-7697 T05: cancels with {@code ITEM_CREDIT_FAILED}, releases
     * reserved stock, writes the failure notice, and requests hold release
     * with {@code PURCHASE_NOT_COMPLETED}. Item revocation is explicitly
     * avoided (zero revoke rows).</p>
     *
     * <p>A {@code TECHNICAL_FAILURE} is transient (tpi-market#427): Accounting
     * credited nothing, so the order stays at {@code ITEM_PROVISION_REQUESTED}
     * with its hold and stock, and {@code ITEM_CONFIRMED} is resent. The order
     * is cancelled only when the resends are exhausted; if its confirmation
     * deadline passes first, the deadline job rolls it back as before.</p>
     */
    @Override
    public void applyItemCreditFailed(Long orderId, String reasonCode) {
        if (ItemCreditFailureReason.fromWireCode(reasonCode).isRetryable() && resendScheduled(orderId)) {
            return;
        }
        cancelAndReleaseHold(orderId, OrderCancellationReason.ITEM_CREDIT_FAILED, reasonCode);
    }

    /**
     * Schedules the next {@code ITEM_CONFIRMED} resend of an order still
     * waiting for its item.
     *
     * @param orderId persisted order identifier
     * @return {@code true} when a resend is pending, or the order no longer
     *     waits for its item (the cancellation would be a no-op);
     *     {@code false} when the resends are exhausted
     */
    private boolean resendScheduled(Long orderId) {
        return Boolean.TRUE.equals(transactionTemplate.execute(status -> {
            OrderEntity order = loadGuarded(orderId, OrderStatus.ITEM_PROVISION_REQUESTED);
            return order == null || creditRetryService.scheduleResend(order, CreditRetryKind.ITEM);
        }));
    }

    /**
     * Guarded compensation without item revocation: cancels the order with
     * {@code cause}, closes it unsuccessfully (stock, reservation, notice) and
     * requests the hold release through the outbox, all in one transaction.
     *
     * @param orderId persisted order identifier
     * @param cause cancellation reason recorded on the order
     * @param reasonCode code explaining the compensation, for logging
     */
    private void cancelAndReleaseHold(Long orderId, OrderCancellationReason cause, String reasonCode) {
        transactionTemplate.executeWithoutResult(status -> {
            OrderEntity order = loadGuarded(orderId, OrderStatus.ITEM_PROVISION_REQUESTED);
            if (order == null) {
                return;
            }
            String holdId = order.getHoldId();
            order.cancel(cause);
            orderClosureEffects.closeUnsuccessfully(order);
            if (holdId != null) {
                LOGGER.info("Releasing hold via outbox after {}: orderId={}, holdId={}, reasonCode={}",
                        cause, orderId, holdId, reasonCode);
                bankHoldClient.releaseHold(new SagaRouting(orderId, order.getStudentId(), order.getOrganizationId()),
                        new BankHoldReleaseRequestDto(null, holdId, RELEASE_REASON_PURCHASE_NOT_COMPLETED));
            }
        });
    }

    /**
     * Reloads the order and applies the HD4 guard: a missing order, or one
     * not currently at {@code expected}, is logged and ignored rather than
     * thrown, keeping every seam idempotent against late or duplicate calls.
     *
     * @param orderId persisted order identifier
     * @param expected the state the order must currently be at
     * @return the reloaded order when the guard passes, or {@code null}
     *     when the caller must no-op
     */
    private OrderEntity loadGuarded(Long orderId, OrderStatus expected) {
        OrderEntity order = orderRepository.findByIdAndDeletedFalse(orderId).orElse(null);
        if (order == null) {
            LOGGER.warn("Ignoring provisioning operation for orderId={}: order not found", orderId);
            return null;
        }
        if (order.getStatus() != expected) {
            LOGGER.warn("Ignoring provisioning operation for orderId={}: order is at {} instead of {}",
                    orderId, order.getStatus(), expected);
            return null;
        }
        return order;
    }
}
