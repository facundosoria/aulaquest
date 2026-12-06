package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.accounting.LifePurchaseRejectedPayloadDto;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.CreditRetryKind;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.LifeCreditRejectionReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.services.CreditRetryService;
import ar.edu.utn.frc.tup.p4.services.LifePurchaseRejectionService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Implementation of {@link LifePurchaseRejectionService} (US-6268 T04).
 */
@Service
@RequiredArgsConstructor
public class LifePurchaseRejectionServiceImpl implements LifePurchaseRejectionService {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(LifePurchaseRejectionServiceImpl.class);

    /**
     * Repository used to resolve the order by its external identifier.
     */
    private final OrderRepository orderRepository;

    /**
     * Counts every charged-but-not-credited purchase, for alerting.
     */
    private final LifePurchaseMetrics lifePurchaseMetrics;

    /**
     * Resends {@code LIFE_PURCHASE_CONFIRMED} after a {@code TECHNICAL_FAILURE}
     * (tpi-market#427).
     */
    private final CreditRetryService creditRetryService;

    /**
     * {@inheritDoc}
     *
     * <p>Every case that marks nothing (unknown order, not {@code CONFIRMED},
     * not a life purchase) is logged with the {@code AUDIT} prefix and counted
     * in {@code market_life_purchase_uncredited_unmatched_total}, because the
     * dedupe row is already written and the event will not be retried. A
     * {@code studentId}/{@code courseId} different from the order's still
     * marks it: that is exactly the {@code ACCOUNT_NOT_FOUND} data-error case
     * of the agreement. Audit logs are written after commit.</p>
     *
     * <p>A {@code TECHNICAL_FAILURE} is transient (tpi-market#427): Accounting
     * credited nothing, so the order is left unmarked and
     * {@code LIFE_PURCHASE_CONFIRMED} is resent. Only when the resends are
     * exhausted is the order marked, with that reason and the same alert.</p>
     */
    @Override
    public void markUncredited(LifePurchaseRejectedPayloadDto payload) {
        LifeCreditRejectionReason reason = LifeCreditRejectionReason.fromWireCode(payload.reason());
        Optional<OrderEntity> found = findOrder(payload.orderId());
        if (found.isEmpty()) {
            unmatched(LifePurchaseMetrics.CAUSE_ORDER_NOT_FOUND, payload, null);
            return;
        }

        OrderEntity order = found.get();
        if (order.isSettledUncredited()) {
            LOGGER.info("Order already marked SETTLED_UNCREDITED, no-op: orderId={}", order.getId());
            return;
        }
        if ((order.getItemType() != null && order.getItemType() != ItemType.LIFE) || order.isChestPostChargePrize()) {
            unmatched(LifePurchaseMetrics.CAUSE_NOT_LIFE, payload, order);
            return;
        }
        if (order.getStatus() != OrderStatus.CONFIRMED) {
            unmatched(LifePurchaseMetrics.CAUSE_NOT_CONFIRMED, payload, order);
            return;
        }
        if (!Objects.equals(order.getStudentId(), payload.studentId())
                || !Objects.equals(order.getCourseId(), payload.courseId())) {
            LOGGER.warn("LIFE_PURCHASE_REJECTED does not match the order's student/course: orderId={}, "
                            + "orderStudentId={}, orderCourseId={}, eventStudentId={}, eventCourseId={}",
                    order.getId(), order.getStudentId(), order.getCourseId(), payload.studentId(),
                    payload.courseId());
        }

        if (reason.isRetryable() && creditRetryService.scheduleResend(order, CreditRetryKind.LIFE)) {
            return;
        }

        order.markSettledUncredited(reason);
        lifePurchaseMetrics.recordUncredited(reason);
        Long orderId = order.getId();
        UUID orderRef = order.getOrderRef();
        LifePurchaseMetrics.runAfterCommit(() -> LOGGER.error("AUDIT life purchase charged but not credited, order "
                        + "marked SETTLED_UNCREDITED; an ADMIN must request the debit reversal from BackOffice "
                        + "(COIN_LEDGER_REVERSAL_REQUESTED, account must be active): orderId={}, orderRef={}, "
                        + "studentId={}, courseId={}, quantity={}, reason={}, message={}",
                orderId, orderRef, payload.studentId(), payload.courseId(), payload.quantity(), reason,
                payload.message()));
    }

    /**
     * Records a rejection that marks no order: {@code AUDIT} log after commit
     * and the unmatched counter.
     *
     * @param cause one of the {@code LifePurchaseMetrics.CAUSE_*} constants
     * @param payload the rejection payload
     * @param order the resolved order, or {@code null} when none was found
     */
    private void unmatched(String cause, LifePurchaseRejectedPayloadDto payload, OrderEntity order) {
        lifePurchaseMetrics.recordUncreditedUnmatched(cause);
        Long orderId = order == null ? null : order.getId();
        OrderStatus status = order == null ? null : order.getStatus();
        ItemType itemType = order == null ? null : order.getItemType();
        LifePurchaseMetrics.runAfterCommit(() -> LOGGER.error("AUDIT LIFE_PURCHASE_REJECTED marked no order ({}); "
                        + "coins may be debited, manual review required: eventOrderId={}, orderId={}, status={}, "
                        + "itemType={}, studentId={}, courseId={}, quantity={}, reason={}, message={}",
                cause, payload.orderId(), orderId, status, itemType, payload.studentId(), payload.courseId(),
                payload.quantity(), payload.reason(), payload.message()));
    }

    /**
     * Resolves the order by the {@code orderId} Mercado sent in
     * {@code LIFE_PURCHASE_CONFIRMED}, which Accounting echoes: the canonical
     * {@code orderRef} UUID (US-6268 T03), or the numeric internal id (what
     * {@code LIFE_PURCHASE_CONFIRMED} carried before T03, and the fallback of
     * an order without {@code orderRef}).
     *
     * @param orderId the event's {@code orderId}
     * @return the order, if any
     */
    private Optional<OrderEntity> findOrder(String orderId) {
        if (orderId == null || orderId.isBlank()) {
            return Optional.empty();
        }
        String trimmed = orderId.trim();
        try {
            return orderRepository.findByOrderRef(UUID.fromString(trimmed));
        } catch (IllegalArgumentException notUuid) {
            try {
                return orderRepository.findByIdAndDeletedFalse(Long.valueOf(trimmed));
            } catch (NumberFormatException notNumeric) {
                return Optional.empty();
            }
        }
    }
}
