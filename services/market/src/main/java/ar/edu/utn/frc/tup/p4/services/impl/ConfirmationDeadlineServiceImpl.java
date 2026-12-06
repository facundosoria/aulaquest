package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.services.OrderConfirmationService;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.services.ConfirmationDeadlineService;
import ar.edu.utn.frc.tup.p4.services.PurchaseRollbackService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Implementation of {@link ConfirmationDeadlineService} (US-7697 T03).
 * Fetches exactly one keyset-paged page per call from
 * {@link OrderRepository#findOverdueAwaitingConfirmation}, with the cutoffs
 * of {@link ConfirmationDeadlinePolicy}, outside any transaction. Each order
 * goes to {@link PurchaseRollbackService#rollback} (its own short
 * transaction, guarded by status and {@code @Version}) inside its own
 * try/catch, so one failure, such as an optimistic-locking conflict with a
 * concurrent saga event, never aborts the rest of the page.
 *
 * <p>An explicit constructor, not {@code @RequiredArgsConstructor}, because
 * {@link #batchSize} is a {@code @Value}-injected primitive.</p>
 */
@Service
public class ConfirmationDeadlineServiceImpl implements ConfirmationDeadlineService {

    /**
     * Smallest valid batch accepted by {@link Limit#of(int)}.
     */
    private static final int MIN_BATCH_SIZE = 1;

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(ConfirmationDeadlineServiceImpl.class);

    /**
     * Repository used to page through overdue orders.
     */
    private final OrderRepository orderRepository;

    /**
     * Policy providing the per-status query cutoffs from the clock.
     */
    private final ConfirmationDeadlinePolicy deadlinePolicy;

    /**
     * Port undoing each overdue purchase.
     */
    private final PurchaseRollbackService purchaseRollbackService;

    /** Reconciles a provisioned purchase before compensation. */
    private final OrderConfirmationService orderConfirmationService;

    /**
     * Maximum number of orders fetched per scheduler tick.
     */
    private final int batchSize;

    /**
     * Keyset paging cursor: advances to the last processed id on a full page,
     * resets to {@code 0} on a short page so the sweep round-robins the
     * table instead of starving orders past the first page.
     */
    private final AtomicLong cursor = new AtomicLong(0L);

    /**
     * Builds the service with its collaborators and the configured batch size.
     *
     * @param repository repository used to page through overdue orders
     * @param policy policy providing the query cutoffs
     * @param rollbackService port undoing each overdue purchase
     * @param confirmationService reconciliation entry for provisioned orders
     * @param configuredBatchSize maximum number of orders fetched per tick
     * @throws IllegalStateException when the batch size is below {@code 1},
     *     which {@link Limit#of(int)} would reject on every tick
     */
    public ConfirmationDeadlineServiceImpl(OrderRepository repository, ConfirmationDeadlinePolicy policy,
            PurchaseRollbackService rollbackService, OrderConfirmationService confirmationService,
            @Value("${purchase.confirmation-deadline.batch-size:50}") int configuredBatchSize) {
        if (configuredBatchSize < MIN_BATCH_SIZE) {
            throw new IllegalStateException("purchase.confirmation-deadline.batch-size must be at least 1, got "
                    + configuredBatchSize);
        }
        this.orderRepository = repository;
        this.deadlinePolicy = policy;
        this.purchaseRollbackService = rollbackService;
        this.orderConfirmationService = confirmationService;
        this.batchSize = configuredBatchSize;
    }

    /**
     * {@inheritDoc}
     *
     * <p>All four cutoffs come from a single clock instant.</p>
     */
    @Override
    public void rollBackOverdueOrders() {
        ConfirmationDeadlinePolicy.Cutoffs cutoffs = deadlinePolicy.cutoffs();

        List<OrderEntity> page = orderRepository.findOverdueAwaitingConfirmation(
                cutoffs.requestedHoldExpiresBefore(), cutoffs.requestedUpdatedBefore(),
                cutoffs.provisionedHoldExpiresBefore(), cutoffs.provisionedUpdatedBefore(),
                cursor.get(), Limit.of(batchSize));

        for (OrderEntity order : page) {
            try {
                if (order.getStatus() == OrderStatus.ITEM_PROVISIONED) {
                    orderConfirmationService.reconcileHoldStatus(order.getId());
                } else {
                    if (!deadlinePolicy.isPastConfirmationDeadline(order)) {
                        continue;
                    }
                    purchaseRollbackService.rollback(order.getId(),
                            OrderCancellationReason.CONFIRMATION_DEADLINE_EXCEEDED);
                }
            } catch (RuntimeException ex) {
                LOGGER.warn("Skipping confirmation deadline rollback for orderId={} after a failure: {}",
                        order.getId(), ex.getMessage());
            }
        }

        if (page.size() == batchSize) {
            cursor.set(page.get(page.size() - 1).getId());
        } else {
            cursor.set(0L);
        }
    }
}
