package ar.edu.utn.frc.tup.p4.mappers;

import ar.edu.utn.frc.tup.p4.services.impl.ChestOrderPrizeView;
import ar.edu.utn.frc.tup.p4.dtos.order.OrderStatusEventDto;
import ar.edu.utn.frc.tup.p4.dtos.orders.OrderRejectionDto;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderRejectionReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderSettlementMark;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.services.OrderRejectionMessageService;
import org.springframework.stereotype.Component;

/**
 * Hand-written {@code @Component} mapper (HD8, US-138 T03 Slice 2) owning
 * the SSE frame's rejection/expiry enrichment. Reuses
 * {@link PurchaseOrderMapper#toWireStatus(OrderStatus)} for the status label
 * so both DTOs stay consistent, and owns the D6 {@code EXPIRED_MESSAGE}
 * constant here rather than in {@link OrderRejectionMessageService}, since
 * {@code EXPIRED} is not an {@link OrderRejectionReason} and US-142's spec
 * requires that service to expose exactly its 3 existing constants.
 */
@Component
public class OrderStatusEventMapper {

    /**
     * Generic, student-facing message for an expired coin hold (D6).
     */
    private static final String EXPIRED_MESSAGE =
            "La reserva de monedas expiró. No se te cobró nada, intentá de nuevo.";

    /**
     * Legacy student-facing message for a {@code CANCELLED} order whose
     * cause is {@link OrderCancellationReason#ITEM_PROVISION_FAILED} or
     * {@code null} (US-138 T04/T05, D7). Same copy as
     * {@link ar.edu.utn.frc.tup.p4.mappers.OrderMapper}'s legacy reason,
     * since {@code CANCELLED} is not an {@link OrderRejectionReason}.
     */
    private static final String ITEM_PROVISION_FAILED_MESSAGE =
            "No se pudo acreditar el ítem en tu inventario; se te devolvieron las monedas.";

    /**
     * Student-facing message for a {@code CANCELLED} order whose cause is
     * {@link OrderCancellationReason#HOLD_NOT_SETTLED} (US-138 T05, D6/D7).
     */
    private static final String HOLD_NOT_SETTLED_MESSAGE =
            "El ítem ya está en tu inventario. No se pudo completar el cobro, "
                    + "por lo que no se descontaron monedas de tu saldo.";

    /**
     * Student-facing message for a {@code CANCELLED} order whose cause is
     * {@link OrderCancellationReason#CONFIRMATION_DEADLINE_EXCEEDED}
     * (US-7697 T03, Q5). Same copy as {@link OrderMapper}'s reason.
     */
    private static final String CONFIRMATION_DEADLINE_EXCEEDED_MESSAGE =
            "La compra no se completó a tiempo y se canceló. Las monedas reservadas se liberaron.";

    /**
     * Student-facing message for a {@code CANCELLED} order whose cause is
     * {@link OrderCancellationReason#CANCELLED_BY_STUDENT} (US-9733).
     */
    private static final String CANCELLED_BY_STUDENT_MESSAGE =
            "Cancelaste la compra. Las monedas reservadas vuelven a tu saldo.";

    /**
     * Student-facing message for a {@code CANCELLED} order whose cause is
     * {@link OrderCancellationReason#MEMBERSHIP_NO_LONGER_VALID} (US-8403,
     * DEC-021). Same copy as {@link OrderMapper}'s reason.
     */
    private static final String MEMBERSHIP_NO_LONGER_VALID_MESSAGE =
            "Tu inscripción al curso dejó de estar vigente durante la compra, "
                    + "por lo que no se completó. No se te cobró nada.";

    /**
     * Mapper owning the wire-status label conversion, reused here (HD8).
     */
    private final PurchaseOrderMapper purchaseOrderMapper;

    /**
     * Resolves a typed rejection reason into its student-facing message.
     */
    private final OrderRejectionMessageService orderRejectionMessageService;

    /**
     * Drawn prize of a chest order, when the reader may see it (US-12004 T04).
     */
    private final ChestOrderPrizeView chestPrizeView;

    /**
     * Constructs the mapper without the life cap, so a life-cap frame
     * carries no {@code maxLives}.
     *
     * @param statusMapper mapper owning the wire-status label
     * @param rejectionMessageService resolver of rejection messages
     * @param prizeView drawn prize of a chest order
     */
    public OrderStatusEventMapper(PurchaseOrderMapper statusMapper,
                                  OrderRejectionMessageService rejectionMessageService,
                                  ChestOrderPrizeView prizeView) {
        this.purchaseOrderMapper = statusMapper;
        this.orderRejectionMessageService = rejectionMessageService;
        this.chestPrizeView = prizeView;
    }

    /**
     * Maps a persisted order to its SSE frame DTO (HD8, US-9733). {@code
     * REJECTED_INSUFFICIENT_FUNDS} and {@code REJECTED} carry {@code reason}
     * and the resolved message; {@code EXPIRED} carries only the generic D6
     * message; a {@code CONFIRMED} order marked {@code SETTLED_UNCREDITED}
     * (US-6268 T04) is labeled {@code SETTLED_UNCREDITED} with its message;
     * a {@code CANCELLED} order with cause {@code CANCELLED_BY_STUDENT}
     * carries {@code reason = "CANCELLED_BY_STUDENT"} and its message;
     * every other cancellation cause carries only its message and no reason.
     *
     * The student's frame: a chest order shows its prize only once
     * {@code CONFIRMED} (US-12004 T04).
     *
     * @param order persisted order entity
     * @return the mapped event DTO, or {@code null} when {@code order} is
     *     {@code null}
     */
    public OrderStatusEventDto toEvent(OrderEntity order) {
        return toEvent(order, false);
    }

    /**
     * Maps a persisted order to its SSE frame DTO, as {@link #toEvent(OrderEntity)},
     * for a reader that may or may not see the prize of a chest order before
     * the opening ends.
     *
     * @param order persisted order entity
     * @param privileged whether the reader has a privileged role
     * @return the mapped event DTO, or {@code null} when {@code order} is
     *     {@code null}
     */
    public OrderStatusEventDto toEvent(OrderEntity order, boolean privileged) {
        if (order == null) {
            return null;
        }

        String wireStatus = order.isSettledUncredited()
                ? OrderSettlementMark.SETTLED_UNCREDITED.name()
                : purchaseOrderMapper.toWireStatus(order.getStatus());
        FailureDetails failure = resolveFailureDetails(order);
        OutcomeCodeDetails outcome = resolveOutcomeCodeDetails(order);

        return OrderStatusEventDto.builder()
                .orderId(String.valueOf(order.getId()))
                .status(wireStatus)
                .courseId(order.getCourseId())
                .offerId(order.getOfferId())
                .orderKind(order.getOrderKind())
                .chestId(order.getChestId())
                .drawnPrize(chestPrizeView.visiblePrize(order, privileged))
                .createdAt(order.getCreatedAt())
                .reason(failure.reason())
                .message(failure.message())
                .code(outcome.code())
                .params(outcome.params())
                .build();
    }

    /**
     * Resolves failure and cancellation reasons and student-facing messages.
     *
     * @param order persisted order entity
     * @return resolved failure details
     */
    private FailureDetails resolveFailureDetails(OrderEntity order) {
        if (order.isSettledUncredited()) {
            return new FailureDetails(null, OrderMapper.SETTLED_UNCREDITED_REASON);
        }
        if (order.getStatus() == OrderStatus.REJECTED_INSUFFICIENT_FUNDS
                || order.getStatus() == OrderStatus.REJECTED) {
            OrderRejectionReason reason = order.getRejectionReason() != null
                    ? order.getRejectionReason()
                    : OrderRejectionReason.INSUFFICIENT_FUNDS;
            OrderRejectionDto rejection = orderRejectionMessageService.resolve(reason);
            return new FailureDetails(rejection.reason().name(), rejection.message());
        }
        if (order.getStatus() == OrderStatus.EXPIRED) {
            return new FailureDetails(null, EXPIRED_MESSAGE);
        }
        if (order.getStatus() == OrderStatus.CANCELLED) {
            String reason = order.getCancellationReason() == OrderCancellationReason.CANCELLED_BY_STUDENT
                    ? OrderCancellationReason.CANCELLED_BY_STUDENT.name() : null;
            return new FailureDetails(reason, cancellationMessage(order.getCancellationReason()));
        }
        return new FailureDetails(null, null);
    }

    /**
     * Resolves the stable outcome code and its params when present.
     *
     * @param order persisted order entity
     * @return resolved outcome code and params
     */
    private OutcomeCodeDetails resolveOutcomeCodeDetails(OrderEntity order) {
        MarketErrorCode code = OrderOutcomeCodes.resolve(order, OrderRejectionReason.INSUFFICIENT_FUNDS);
        if (code != null) {
            // Stored outcomes have no cap snapshot: omit the unknown maximum.
            return new OutcomeCodeDetails(code, OrderOutcomeCodes.params(order, code));
        }
        return new OutcomeCodeDetails(null, null);
    }

    /**
     * Holds resolved reason and message for an event frame.
     *
     * @param reason rejection or cancellation reason name, or null
     * @param message student-facing message, or null
     */
    private record FailureDetails(String reason, String message) {
    }

    /**
     * Holds resolved outcome code and params for an event frame.
     *
     * @param code outcome code, or null
     * @param params outcome params, or null
     */
    private record OutcomeCodeDetails(MarketErrorCode code, java.util.Map<String, Object> params) {
    }

    /**
     * Resolves the student-facing message of a {@code CANCELLED} order from
     * its recorded cause; {@code null} (a legacy row) renders the legacy
     * message.
     *
     * @param cause the recorded cancellation cause, possibly null
     * @return the message
     */
    private static String cancellationMessage(OrderCancellationReason cause) {
        if (cause == null) {
            return ITEM_PROVISION_FAILED_MESSAGE;
        }
        return switch (cause) {
            case HOLD_NOT_SETTLED -> HOLD_NOT_SETTLED_MESSAGE;
            case CONFIRMATION_DEADLINE_EXCEEDED -> CONFIRMATION_DEADLINE_EXCEEDED_MESSAGE;
            case ITEM_PROVISION_FAILED, ITEM_CREDIT_FAILED -> ITEM_PROVISION_FAILED_MESSAGE;
            case CANCELLED_BY_STUDENT -> CANCELLED_BY_STUDENT_MESSAGE;
            case MEMBERSHIP_NO_LONGER_VALID -> MEMBERSHIP_NO_LONGER_VALID_MESSAGE;
        };
    }
}
