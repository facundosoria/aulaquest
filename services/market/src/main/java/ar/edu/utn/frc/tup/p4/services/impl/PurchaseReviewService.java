package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.OrderReviewReason;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Marks administrative review without changing the purchase state. */
@Component
@RequiredArgsConstructor
public class PurchaseReviewService {
    /** Logger for committed administrative escalations. */
    private static final Logger LOGGER = LoggerFactory.getLogger(PurchaseReviewService.class);
    /** Counts only committed review marks. */
    private final PurchaseReviewMetrics reviewMetrics;

    /**
     * Marks a managed order once in the caller's transaction. Metrics and
     * ERROR logging run only after that transaction commits.
     *
     * @param order freshly guarded managed order
     * @param reason administrative follow-up cause
     */
    public void markForReview(OrderEntity order, OrderReviewReason reason) {
        if (order.markForReview(reason)) {
            reviewMetrics.recordReview(reason);
            LifePurchaseMetrics.runAfterCommit(() -> LOGGER.error(
                    "Purchase requires ADMIN review: orderId={}, holdId={}, reason={}",
                    order.getId(), order.getHoldId(), reason));
        }
    }

    /**
     * Handles life credit shortfall (US-7697 T08): marks the order for
     * administrative review with {@link OrderReviewReason#LIFE_CREDIT_SHORTFALL}
     * if not already marked. If already marked, preserves the existing mark.
     * Always logs ERROR and records the distinct counter
     * {@code market.purchase.life_credit_shortfall} after the caller's
     * transaction commits.
     *
     * @param order freshly guarded managed order
     * @param livesAwarded actual lives credited
     * @param purchasedLives lives purchased by the order
     */
    public void markLifeCreditShortfall(OrderEntity order, int livesAwarded, int purchasedLives) {
        boolean marked = order.markForReview(OrderReviewReason.LIFE_CREDIT_SHORTFALL);
        if (marked) {
            reviewMetrics.recordReview(OrderReviewReason.LIFE_CREDIT_SHORTFALL);
        }
        reviewMetrics.recordLifeCreditShortfall(livesAwarded, purchasedLives);
        LifePurchaseMetrics.runAfterCommit(() -> LOGGER.error(
                "LIFE credit shortfall detected: orderId={}, holdId={}, livesAwarded={}, purchasedLives={}, alreadyMarked={}",
                order.getId(), order.getHoldId(), livesAwarded, purchasedLives, !marked));
    }

    /**
     * Handles ITEM_REVOKE_FAILED (US-7697 T05): marks the order for
     * administrative review with {@link OrderReviewReason#ITEM_REVOKE_FAILED}
     * if not already marked. If already marked, preserves the existing mark.
     * Always logs ERROR and records the distinct counter
     * {@code market.purchase.revoke_failed} after the caller's transaction
     * commits.
     *
     * <p>{@code review_reason} holds a single value, so an order already
     * marked with another reason keeps it. The failure is persisted anyway in
     * the independent {@code revoke_failed} flag, which is always set.</p>
     *
     * @param order managed order loaded inside the caller's transaction
     * @param failureReason failure code from ITEM_REVOKE_FAILED payload
     */
    public void markRevokeFailed(OrderEntity order, String failureReason) {
        order.markRevokeFailed();
        boolean marked = order.markForReview(OrderReviewReason.ITEM_REVOKE_FAILED);
        if (marked) {
            reviewMetrics.recordReview(OrderReviewReason.ITEM_REVOKE_FAILED);
        }
        reviewMetrics.recordRevokeFailed(failureReason);
        LifePurchaseMetrics.runAfterCommit(() -> LOGGER.error(
                "Item revoke failed, purchase requires ADMIN review: orderId={}, holdId={}, failureReason={}, alreadyMarked={}",
                order.getId(), order.getHoldId(), failureReason, !marked));
    }
}
