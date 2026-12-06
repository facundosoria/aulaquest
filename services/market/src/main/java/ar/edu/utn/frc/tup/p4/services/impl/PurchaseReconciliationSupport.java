package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.BankHoldQueryClient;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldStatusResponseDto;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderReviewReason;
import ar.edu.utn.frc.tup.p4.services.PurchaseRollbackService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.UUID;

/** Bundles verification and compensation without a confirmation-service cycle. */
@Component
@RequiredArgsConstructor
public class PurchaseReconciliationSupport {
    /** Logger for unresolved verification and durable escalation. */
    private static final Logger LOGGER = LoggerFactory.getLogger(PurchaseReconciliationSupport.class);
    /** Existing transport-specific Accounting query port. */
    private final BankHoldQueryClient queryClient;
    /** Transactional compensation port. */
    private final PurchaseRollbackService rollbackService;
    /** Bounded retry policy. */
    private final PurchaseReviewPolicy reviewPolicy;
    /** Shared durable escalation without compensation dependencies. */
    private final PurchaseReviewService reviewService;

    /**
     * Queries outside the caller's outcome transaction.
     *
     * @param holdId hold identifier
     * @param organizationId organization owning the persisted order
     * @return response or null for unavailable verification
     */
    public BankHoldStatusResponseDto query(String holdId, UUID organizationId) {
        if (holdId == null || holdId.isBlank()) {
            return null;
        }
        try {
            return queryClient.getHoldStatus(holdId, organizationId);
        } catch (RuntimeException ex) {
            LOGGER.warn("Could not verify holdId={}: {}", holdId, ex.getMessage());
            return null;
        }
    }

    /**
     * Compensates a verified unpaid purchase in the current transaction.
     *
     * @param orderId persisted order identifier
     */
    public void rollback(Long orderId) {
        rollbackService.rollback(orderId, OrderCancellationReason.CONFIRMATION_DEADLINE_EXCEEDED);
    }

    /**
     * Escalates unresolved verification once its bounded retry window ends.
     *
     * @param order freshly guarded persistent order
     */
    public void unresolved(OrderEntity order) {
        if (!reviewPolicy.isPastCutoff(order)) {
            LOGGER.warn("Unresolved hold status for orderId={}; retry remains available", order.getId());
            return;
        }
        reviewService.markForReview(order, OrderReviewReason.HOLD_VERIFICATION_UNRESOLVED);
    }
}
