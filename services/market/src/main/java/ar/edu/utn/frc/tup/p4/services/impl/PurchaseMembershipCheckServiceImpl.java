package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.services.MembershipRevalidationService;
import ar.edu.utn.frc.tup.p4.services.OrderConfirmationService;
import ar.edu.utn.frc.tup.p4.services.PurchaseMembershipCheckService;
import ar.edu.utn.frc.tup.p4.services.PurchaseRollbackService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Implementation of {@link PurchaseMembershipCheckService} (Task #14242,
 * GitHub #358 point 3.3). Moves cohort membership revalidation off the
 * {@code accounting.events} listener thread.
 *
 * <p>Orders reaching this service never are {@code AI_CREDITS} (that path
 * stays synchronous), so {@code confirmOrder} does no HTTP inside the
 * transaction.</p>
 */
@Service
public class PurchaseMembershipCheckServiceImpl implements PurchaseMembershipCheckService {

    /**
     * Smallest valid batch accepted by {@link Limit#of(int)}.
     */
    private static final int MIN_BATCH_SIZE = 1;

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(PurchaseMembershipCheckServiceImpl.class);

    /**
     * Orders repository.
     */
    private final OrderRepository orderRepository;

    /**
     * Policy telling whether the confirmation deadline has passed.
     */
    private final ConfirmationDeadlinePolicy deadlinePolicy;

    /**
     * Remote service checking student cohort membership in Cursos.
     */
    private final MembershipRevalidationService membershipRevalidationService;

    /**
     * Service confirming on-time, valid orders.
     */
    private final OrderConfirmationService orderConfirmationService;

    /**
     * Service rolling back overdue or invalid orders.
     */
    private final PurchaseRollbackService purchaseRollbackService;

    /**
     * Transaction template ensuring claim and rollback/confirm join one TX.
     */
    private final TransactionTemplate transactionTemplate;

    /**
     * Maximum number of order IDs fetched per batch sweep.
     */
    private final int batchSize;

    /**
     * Synchronous order hold transport support.
     */
    private OrderHoldSyncSupport syncSupport;

    /**
     * Keyset cursor for round-robin paging through pending order IDs.
     */
    private final AtomicLong cursor = new AtomicLong(0L);

    /**
     * Outcome of the deadline and membership checks.
     */
    private enum Decision {
        /**
         * Past the confirmation deadline; order must be rolled back.
         */
        ROLLBACK_DEADLINE,

        /**
         * Student cohort membership is no longer valid; rollback.
         */
        ROLLBACK_MEMBERSHIP_INVALID,

        /**
         * Order is on-time and membership is valid; order must be confirmed.
         */
        CONFIRM
    }

    /**
     * Builds the service with its dependencies and batch size configuration.
     *
     * @param repository orders repository
     * @param policy confirmation deadline policy
     * @param revalidationService remote membership revalidation service
     * @param confirmationService order confirmation service
     * @param rollbackService purchase rollback service
     * @param template transaction template
     * @param configuredBatchSize batch size for keyset paging
     * @throws IllegalStateException when batch size is less than 1
     */
    public PurchaseMembershipCheckServiceImpl(
            OrderRepository repository,
            ConfirmationDeadlinePolicy policy,
            MembershipRevalidationService revalidationService,
            OrderConfirmationService confirmationService,
            PurchaseRollbackService rollbackService,
            TransactionTemplate template,
            @Value("${purchase.membership-check.batch-size:50}") int configuredBatchSize) {
        if (configuredBatchSize < MIN_BATCH_SIZE) {
            throw new IllegalStateException("purchase.membership-check.batch-size must be at least 1, got "
                    + configuredBatchSize);
        }
        this.orderRepository = repository;
        this.deadlinePolicy = policy;
        this.membershipRevalidationService = revalidationService;
        this.orderConfirmationService = confirmationService;
        this.purchaseRollbackService = rollbackService;
        this.transactionTemplate = template;
        this.batchSize = configuredBatchSize;
    }

    /**
     * Optional setter for Spring or tests to configure synchronous transport support.
     *
     * @param orderHoldSyncSupport synchronous transport support
     */
    @Autowired(required = false)
    public void setSyncSupport(OrderHoldSyncSupport orderHoldSyncSupport) {
        this.syncSupport = orderHoldSyncSupport;
    }

    /**
     * Tells whether synchronous order hold transport (HTTP or mock) is active.
     *
     * @return {@code true} when synchronous transport is active
     */
    private boolean isSync() {
        return syncSupport != null && syncSupport.isSync();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void checkAndConfirm(Long orderId) {
        OrderEntity order = orderRepository.findByIdAndDeletedFalse(orderId).orElse(null);
        if (order == null) {
            LOGGER.debug("Order not found or deleted for orderId={}", orderId);
            return;
        }
        if (order.getStatus() != OrderStatus.ITEM_PROVISIONED) {
            LOGGER.debug("Order not in ITEM_PROVISIONED status for orderId={}, currentStatus={}",
                    orderId, order.getStatus());
            return;
        }
        if (!order.isMembershipCheckPending()) {
            LOGGER.debug("Order membership check not pending for orderId={}", orderId);
            return;
        }
        if (order.getReviewReason() != null) {
            LOGGER.debug("Order under review for orderId={}, reviewReason={}",
                    orderId, order.getReviewReason());
            return;
        }

        if (deadlinePolicy.isPastConfirmationDeadline(order)) {
            decide(order, Decision.ROLLBACK_DEADLINE);
            return;
        }

        boolean invalid;
        try {
            invalid = membershipRevalidationService.isNoLongerValid(orderId);
        } catch (CourseServiceUnavailableException ex) {
            LOGGER.warn("Cursos unavailable while revalidating membership for orderId={}: {}",
                    orderId, ex.getMessage());
            return;
        }

        decide(order, invalid ? Decision.ROLLBACK_MEMBERSHIP_INVALID : Decision.CONFIRM);
    }

    /**
     * Executes the decision within a transaction: atomically claims the order
     * by clearing {@code membershipCheckPending}. If the claim succeeds,
     * executes the rollback or confirmation. Orders reaching this service
     * never are {@code AI_CREDITS} (that path stays synchronous), so
     * {@code confirmOrder} does no HTTP inside the transaction.
     *
     * @param order order checked by the worker
     * @param decision check decision to apply
     */
    private void decide(OrderEntity order, Decision decision) {
        Long orderId = order.getId();
        boolean shouldConfirm = Boolean.TRUE.equals(transactionTemplate.execute(status -> {
            // Membership validation may involve slow HTTP calls. Recheck the
            // deadline immediately before claiming and confirming so a check
            // that started on time cannot confirm after its hold deadline.
            Decision currentDecision = deadlinePolicy.isPastConfirmationDeadline(order)
                    ? Decision.ROLLBACK_DEADLINE : decision;
            if (orderRepository.claimMembershipCheck(orderId) == 0) {
                LOGGER.info("Membership check already handled for orderId={}", orderId);
                return false;
            }
            switch (currentDecision) {
                case ROLLBACK_DEADLINE -> {
                    purchaseRollbackService.rollback(
                            orderId, OrderCancellationReason.CONFIRMATION_DEADLINE_EXCEEDED);
                    return false;
                }
                case ROLLBACK_MEMBERSHIP_INVALID -> {
                    LOGGER.warn("Membership is no longer valid; rolling back instead of confirming orderId={}",
                            orderId);
                    purchaseRollbackService.rollback(
                            orderId, OrderCancellationReason.MEMBERSHIP_NO_LONGER_VALID);
                    return false;
                }
                case CONFIRM -> {
                    if (isSync()) {
                        return true;
                    }
                    orderConfirmationService.confirmOrder(orderId);
                    return false;
                }
                default -> throw new IllegalStateException("Unexpected decision: " + currentDecision);
            }
        }));
        if (shouldConfirm) {
            orderConfirmationService.confirmOrder(orderId);
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void processPending() {
        List<Long> page = orderRepository.findPendingMembershipCheckIds(cursor.get(), Limit.of(batchSize));
        for (Long id : page) {
            try {
                checkAndConfirm(id);
            } catch (RuntimeException ex) {
                LOGGER.warn("Pending membership check failed for orderId={}: {}", id, ex.getMessage(), ex);
            }
        }
        if (page.size() == batchSize) {
            cursor.set(page.get(page.size() - 1));
        } else {
            cursor.set(0L);
        }
    }
}
