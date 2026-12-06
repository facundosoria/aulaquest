package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.ChestPurchaseCountView;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.services.ChestPurchaseCounter;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Counts the chest orders of a student that consume quota (US-12004 T03 /
 * Task #12018). The student view (US-12003) and the purchase limit read
 * this same count with the same period start (DEC-045).
 */
@Component
@RequiredArgsConstructor
public class OrderChestPurchaseCounter implements ChestPurchaseCounter {

    /**
     * Statuses that consume quota: {@code CONFIRMED} plus the five in flight
     * of the life cap ({@code PurchaseValidationServiceImpl}), so two
     * purchases in a row cannot pass the limit. A cancelled, rejected or
     * expired order gives the quota back: the student was not charged and
     * the draw is discarded (DEC-032).
     */
    static final Set<OrderStatus> QUOTA_STATUSES = Collections.unmodifiableSet(EnumSet.of(OrderStatus.CONFIRMED,
            OrderStatus.CREATED, OrderStatus.HOLD_REQUESTED, OrderStatus.HOLD_GRANTED,
            OrderStatus.ITEM_PROVISION_REQUESTED, OrderStatus.ITEM_PROVISIONED));

    /**
     * Repository of purchase orders.
     */
    private final OrderRepository orderRepository;

    /**
     * {@inheritDoc}
     *
     * <p>Picks the query with a start or the one without it, because
     * PostgreSQL cannot type a start compared only with {@code IS NULL}
     * (issue 303).</p>
     */
    @Override
    public Map<Long, Long> countPurchases(UUID organizationId, Collection<Long> chestIds, String studentId,
                                           LocalDateTime periodStart) {
        if (chestIds.isEmpty()) {
            return Map.of();
        }
        List<ChestPurchaseCountView> rows = periodStart == null
                ? orderRepository.countChestPurchasesEver(organizationId, chestIds, studentId, QUOTA_STATUSES)
                : orderRepository.countChestPurchasesSince(organizationId, chestIds, studentId, QUOTA_STATUSES, periodStart);
        return rows.stream().collect(Collectors.toUnmodifiableMap(ChestPurchaseCountView::getChestId,
                ChestPurchaseCountView::getPurchases));
    }
}
