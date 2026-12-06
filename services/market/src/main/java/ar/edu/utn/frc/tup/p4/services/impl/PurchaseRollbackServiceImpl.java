package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.BankHoldClient;
import ar.edu.utn.frc.tup.p4.clients.ItemRevokeClient;
import ar.edu.utn.frc.tup.p4.dtos.events.ItemRevokeRequestedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldReleaseRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldReleaseReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderReviewReason;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.services.AiCreditOrderService;
import ar.edu.utn.frc.tup.p4.services.PurchaseRollbackService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

/**
 * Atomic purchase compensation: cancel, release stock, write the failure
 * notice and request item revocation and hold release. Terminal guards and
 * optimistic locking prevent repeated effects. Authoritative hold events
 * reuse compensation without requesting another hold release.
 */
@Service
@RequiredArgsConstructor
public class PurchaseRollbackServiceImpl implements PurchaseRollbackService {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(PurchaseRollbackServiceImpl.class);

    /**
     * Statuses a direct purchase can be rolled back from.
     */
    private static final Set<OrderStatus> WAITING_STATUSES =
            EnumSet.of(OrderStatus.ITEM_PROVISION_REQUESTED, OrderStatus.ITEM_PROVISIONED);

    /**
     * Repository used to reload and persist the order.
     */
    private final OrderRepository orderRepository;

    /**
     * Client writing the {@code HOLD_RELEASE_REQUESTED} outbox command.
     */
    private final BankHoldClient bankHoldClient;

    /**
     * Programmatic transaction boundary; default propagation, so the
     * rollback joins the caller's transaction when one is active.
     */
    private final TransactionTemplate transactionTemplate;

    /**
     * Releases the reserved stock unit and writes the failure notice.
     */
    private final OrderClosureEffects orderClosureEffects;

    /**
     * Client writing the item-revocation outbox command.
     */
    private final ItemRevokeClient itemRevokeClient;

    /**
     * Resolves the item type for orders predating purchase snapshots.
     */
    private final CourseCatalogOfferRepository offerRepository;

    /**
     * Marks unresolved revocation identities without compensation effects.
     */
    private final PurchaseReviewService reviewService;

    /**
     * Service managing AI credit purchases and cancellations (ai-credits-market T4).
     */
    private final AiCreditOrderService aiCreditOrderService;

    /**
     * {@inheritDoc}
     */
    @Override
    public void rollback(Long orderId, OrderCancellationReason reason) {
        compensate(orderId, reason, true);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void rollbackAfterHoldRelease(Long orderId, OrderCancellationReason reason) {
        compensate(orderId, reason, false);
    }

    /**
     * Runs all guarded local effects in the caller's transaction.
     *
     * @param orderId persisted order identifier
     * @param reason cancellation cause
     * @param releaseHold whether the hold still needs a release request
     */
    private void compensate(Long orderId, OrderCancellationReason reason, boolean releaseHold) {
        Objects.requireNonNull(reason, "reason");
        transactionTemplate.executeWithoutResult(status -> {
            OrderEntity order = orderRepository.findByIdAndDeletedFalse(orderId).orElse(null);
            if (order == null) {
                LOGGER.warn("Ignoring purchase rollback for orderId={}: order not found", orderId);
                return;
            }
            OrderStatus previous = order.getStatus();
            if (!WAITING_STATUSES.contains(previous)) {
                LOGGER.info("Ignoring purchase rollback for orderId={}: order already left the "
                        + "waiting statuses (status={})", orderId, previous);
                return;
            }
            boolean withoutAccountingItem = deliveredWithoutAccountingItem(order);
            if (!withoutAccountingItem && order.getOrderRef() == null) {
                reviewService.markForReview(order, OrderReviewReason.REVOKE_IDENTITY_UNRESOLVED);
                return;
            }
            String holdId = order.getHoldId();
            order.cancel(reason);
            orderClosureEffects.closeUnsuccessfully(order);
            dispatchRevocationOrCancellation(order, withoutAccountingItem);
            if (releaseHold && holdId != null) {
                bankHoldClient.releaseHold(new SagaRouting(orderId, order.getStudentId(), order.getOrganizationId()),
                        new BankHoldReleaseRequestDto(null, holdId, BankHoldReleaseReason.PURCHASE_NOT_COMPLETED));
            }
            LOGGER.warn("Purchase rolled back: orderId={}, previousStatus={}, reason={}, holdId={}",
                    orderId, previous, reason, holdId);
        });
    }

    /**
     * Issues revocation or AI credit cancellation for the order.
     *
     * @param order the cancelled order
     * @param isLife whether exempt from equipment revocation
     */
    private void dispatchRevocationOrCancellation(OrderEntity order, boolean isLife) {
        if (!isLife) {
            itemRevokeClient.requestRevoke(
                    new SagaRouting(order.getId(), order.getStudentId(), order.getOrganizationId()),
                    new ItemRevokeRequestedPayloadDto(null, order.getOrderRef().toString(),
                            order.getStudentId(), order.getCourseId(), "PURCHASE_NOT_COMPLETED"));
        } else if (order.getItemType() == ItemType.AI_CREDITS && aiCreditOrderService != null) {
            aiCreditOrderService.scheduleCancellation(order.getOrderRef(), order.getHoldId());
        }
    }

    /**
     * Checks the persisted snapshot, falling back to the original offer. A
     * chest order that drew coins counts here as delivered without an
     * item: its coins are only
     * credited after the charge (DEC-034), so there is no item to revoke, and
     * it has no offer to read.
     *
     * @param order guarded purchase
     * @return whether this order purchases lives or a robot skin, or drew coins
     */
    private boolean deliveredWithoutAccountingItem(OrderEntity order) {
        return order.getItemType() == ItemType.LIFE
                || order.getItemType() == ItemType.ROBOT_SKIN
                || order.getItemType() == ItemType.AI_CREDITS
                || order.isChestPostChargePrize()
                || (order.getItemType() == null
                && offerRepository.findById(order.getOfferId())
                .map(offer -> offer.getItemType() == ItemType.LIFE
                        || offer.getItemType() == ItemType.ROBOT_SKIN
                        || offer.getItemType() == ItemType.AI_CREDITS).orElse(false));
    }
}
