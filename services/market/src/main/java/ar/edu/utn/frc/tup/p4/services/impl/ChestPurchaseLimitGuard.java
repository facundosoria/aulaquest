package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.ChestEntity;
import ar.edu.utn.frc.tup.p4.exceptions.ChestLimitReachedException;
import ar.edu.utn.frc.tup.p4.models.enums.ChestLimitPeriod;
import ar.edu.utn.frc.tup.p4.services.ChestPurchaseCounter;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Per-student chest limit, checked before the order exists (US-12004 T03 /
 * Task #12018, DEC-032). {@link ChestOrderPlacer} (#12019) calls it inside
 * the order transaction, after locking the chest row and before drawing,
 * creating the order and asking for the hold.
 *
 * <p>It counts the orders already saved, in flight included, with the same
 * counter and period start as the student view (DEC-045). The chest row lock
 * makes concurrent purchases of the chest count one after the other, so two
 * of them cannot both pass the limit.</p>
 */
@Component
@RequiredArgsConstructor
public class ChestPurchaseLimitGuard {

    /**
     * Logger of rejected purchases.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(ChestPurchaseLimitGuard.class);

    /**
     * Purchases of the student, shared with the student view.
     */
    private final ChestPurchaseCounter purchaseCounter;

    /**
     * Start of the current period of the limit.
     */
    private final ChestLimitPeriodResolver periodResolver;

    /**
     * Rejects the purchase when the student already has the maximum
     * purchases of the chest in the current period. A chest without
     * {@code maxPerStudent} has no limit and is not counted (the database
     * keeps {@code maxPerStudent} and {@code limitPeriod} together).
     *
     * @param chest the chest to buy, already loaded within its course
     * @param studentId the buyer
     * @throws ChestLimitReachedException when the purchases in the period
     *         are at least the maximum
     */
    public void check(ChestEntity chest, String studentId) {
        Integer max = chest.getMaxPerStudent();
        if (max == null) {
            return;
        }
        ChestLimitPeriod period = chest.getLimitPeriod();
        long purchases = purchaseCounter.countPurchases(chest.getOrganizationId(), chest.getId(), studentId,
                periodResolver.periodStart(period));
        if (purchases >= max) {
            LOGGER.warn("Chest purchase rejected before the order: chestId={}, studentId={}, period={}, "
                    + "purchases={}, maxPerStudent={}", chest.getId(), studentId, period, purchases, max);
            throw new ChestLimitReachedException(chest.getId(), max, period);
        }
    }
}
