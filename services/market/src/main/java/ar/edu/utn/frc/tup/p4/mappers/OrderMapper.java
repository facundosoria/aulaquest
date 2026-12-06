package ar.edu.utn.frc.tup.p4.mappers;

import ar.edu.utn.frc.tup.p4.dtos.order.OrderAiCreditsDto;
import ar.edu.utn.frc.tup.p4.dtos.order.OrderChestRewardDto;
import ar.edu.utn.frc.tup.p4.dtos.order.OrderDetailDto;
import ar.edu.utn.frc.tup.p4.dtos.order.OrderSummaryDto;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderRejectionReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.services.OrderRejectionMessageService;
import ar.edu.utn.frc.tup.p4.services.impl.OrderRejectionMessageServiceImpl;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;

/**
 * Mapper building the student-facing purchase payloads and deriving the
 * failure reason from the order's state and, for {@code CANCELLED}, its
 * cancellation cause (US-138 T05, D7). The reason is not persisted on this
 * class: it is a pure function of {@link OrderStatus} plus
 * {@link OrderCancellationReason}, kept here rather than on the enums so
 * presentation text stays out of the domain state machine.
 */
@Component
public class OrderMapper {

    /**
     * Student-facing explanation for a {@code CONFIRMED} order marked
     * {@code SETTLED_UNCREDITED} (US-6268 T04): coins were debited but
     * Accounting did not credit the lives.
     */
    public static final String SETTLED_UNCREDITED_REASON =
            "Se descontaron las monedas pero las vidas no se pudieron acreditar. "
                    + "Un administrador revisará la devolución de las monedas.";

    /**
     * Legacy student-facing explanation for a {@code CANCELLED} order whose
     * cause is {@link OrderCancellationReason#ITEM_PROVISION_FAILED} or
     * {@code null} (a row persisted before the cause column existed).
     * Byte-identical to the text this mapper always rendered before D7.
     */
    private static final String ITEM_PROVISION_FAILED_REASON =
            "No se pudo acreditar el ítem en tu inventario; se te devolvieron las monedas.";

    /**
     * Student-facing explanation for a {@code CANCELLED} order whose cause is
     * {@link OrderCancellationReason#HOLD_NOT_SETTLED}: the item was
     * delivered, but Banco's hold was released or expired before the debit
     * could be confirmed (D6/D7).
     */
    private static final String HOLD_NOT_SETTLED_REASON =
            "El ítem ya está en tu inventario. No se pudo completar el cobro, "
                    + "por lo que no se descontaron monedas de tu saldo.";

    /**
     * Student-facing explanation for a {@code CANCELLED} order whose cause is
     * {@link OrderCancellationReason#CONFIRMATION_DEADLINE_EXCEEDED}: the
     * purchase was not confirmed in time and the hold was released
     * (US-7697 T03, Q5).
     */
    private static final String CONFIRMATION_DEADLINE_EXCEEDED_REASON =
            "La compra no se completó a tiempo y se canceló. Las monedas reservadas se liberaron.";

    /**
     * Student-facing explanation for a {@code CANCELLED} order whose cause is
     * {@link OrderCancellationReason#CANCELLED_BY_STUDENT} (US-9733).
     */
    private static final String CANCELLED_BY_STUDENT_REASON =
            "Cancelaste la compra. Las monedas reservadas vuelven a tu saldo.";

    /**
     * Student-facing explanation for a {@code CANCELLED} order whose cause is
     * {@link OrderCancellationReason#MEMBERSHIP_NO_LONGER_VALID}: the
     * membership or enrollment stopped being valid during the purchase
     * (US-8403, DEC-021).
     */
    private static final String MEMBERSHIP_NO_LONGER_VALID_REASON =
            "Tu inscripción al curso dejó de estar vigente durante la compra, "
                    + "por lo que no se completó. No se te cobró nada.";

    /**
     * Student-facing explanation for every other state that ends a purchase
     * without delivering the item. States absent from this map, and
     * {@code CANCELLED} (resolved separately by cause), carry no reason.
     */
    private static final Map<OrderStatus, String> FAILURE_REASONS;

    static {
        Map<OrderStatus, String> reasons = new EnumMap<>(OrderStatus.class);
        reasons.put(OrderStatus.REJECTED_INSUFFICIENT_FUNDS,
                "No tenías monedas suficientes para completar la compra.");
        reasons.put(OrderStatus.REJECTED,
                "No pudimos completar la compra.");
        reasons.put(OrderStatus.EXPIRED,
                "La reserva de monedas venció antes de completarse la compra.");
        FAILURE_REASONS = Collections.unmodifiableMap(reasons);
    }

    /**
     * Service resolving typed rejection reasons to student-facing messages.
     */
    private final OrderRejectionMessageService orderRejectionMessageService;

    /**
     * Default constructor wiring the standard rejection message service.
     */
    public OrderMapper() {
        this(new OrderRejectionMessageServiceImpl());
    }

    /**
     * Constructs the mapper with an injected rejection message service.
     *
     * @param rejectionMessageService service resolving rejection reasons
     */
    public OrderMapper(OrderRejectionMessageService rejectionMessageService) {
        this.orderRejectionMessageService = rejectionMessageService;
    }

    /**
     * Maps an order to one entry of the student's purchase history.
     *
     * @param entity the purchase order
     * @param customName display name of the referenced offer, null when unresolved
     * @return populated summary DTO
     */
    public OrderSummaryDto toSummaryDto(OrderEntity entity, String customName) {
        return toSummaryDto(entity, customName, null);
    }

    /**
     * Maps an order to one entry of the student's purchase history with AI credits.
     *
     * @param entity the purchase order
     * @param customName display name of the referenced offer, null when unresolved
     * @param aiCredits AI credits delivery details, or null
     * @return populated summary DTO
     */
    public OrderSummaryDto toSummaryDto(OrderEntity entity, String customName, OrderAiCreditsDto aiCredits) {
        if (entity == null) {
            return null;
        }

        return OrderSummaryDto.builder()
                .orderId(entity.getId())
                .orderRef(entity.getOrderRef())
                .offerId(entity.getOfferId())
                .orderKind(entity.getOrderKind())
                .chestId(entity.getChestId())
                .customName(customName)
                .itemType(entity.getItemType())
                .iconShape(entity.getIconShape())
                .iconVariant(entity.getIconVariant())
                .coinPrice(entity.getAppliedPrice())
                .status(entity.getStatus())
                .createdAt(entity.getCreatedAt())
                .failureReason(resolveFailureReason(entity))
                .failureCode(OrderOutcomeCodes.resolve(entity, OrderRejectionReason.PROVISION_FAILED))
                .settlementMark(entity.getSettlementMark())
                .reviewReason(entity.getReviewReason())
                .revokeFailed(entity.isRevokeFailed() ? Boolean.TRUE : null)
                .aiCredits(aiCredits)
                .build();
    }

    /**
     * Maps an order to its full student-facing detail.
     *
     * @param entity the purchase order
     * @param customName display name of the referenced offer, null when unresolved
     * @return populated detail DTO, with no drawn prize
     */
    public OrderDetailDto toDetailDto(OrderEntity entity, String customName) {
        return toDetailDto(entity, customName, null);
    }

    /**
     * Maps an order to its full student-facing detail, with the drawn prize
     * of a chest order when the student may see it (US-12004 T04).
     *
     * @param entity the purchase order
     * @param customName display name of the offer or the chest, null when unresolved
     * @param drawnPrize the visible prize, or {@code null}
     * @return populated detail DTO
     */
    public OrderDetailDto toDetailDto(OrderEntity entity, String customName, OrderChestRewardDto drawnPrize) {
        return toDetailDto(entity, customName, drawnPrize, null);
    }

    /**
     * Maps an order to its full detail, with prize and AI credits details.
     *
     * @param entity the purchase order
     * @param customName display name of the offer or the chest, null when unresolved
     * @param drawnPrize the visible prize, or {@code null}
     * @param aiCredits AI credits delivery details, or null
     * @return populated detail DTO
     */
    public OrderDetailDto toDetailDto(OrderEntity entity, String customName, OrderChestRewardDto drawnPrize,
                                      OrderAiCreditsDto aiCredits) {
        if (entity == null) {
            return null;
        }

        return OrderDetailDto.builder()
                .orderId(entity.getId())
                .orderRef(entity.getOrderRef())
                .courseId(entity.getCourseId())
                .offerId(entity.getOfferId())
                .orderKind(entity.getOrderKind())
                .chestId(entity.getChestId())
                .drawnPrize(drawnPrize)
                .customName(customName)
                .itemType(entity.getItemType())
                .iconShape(entity.getIconShape())
                .iconVariant(entity.getIconVariant())
                .coinPrice(entity.getAppliedPrice())
                .status(entity.getStatus())
                .createdAt(entity.getCreatedAt())
                .updatedAt(entity.getUpdatedAt())
                .cancellationReason(entity.getCancellationReason())
                .failureReason(resolveFailureReason(entity))
                .failureCode(OrderOutcomeCodes.resolve(entity, OrderRejectionReason.PROVISION_FAILED))
                .settlementMark(entity.getSettlementMark())
                .reviewReason(entity.getReviewReason())
                .revokeFailed(entity.isRevokeFailed() ? Boolean.TRUE : null)
                .aiCredits(aiCredits)
                .build();
    }

    /**
     * Resolves the student-facing reason a purchase did not succeed. For
     * {@code CANCELLED}, the reason is resolved from
     * {@link OrderEntity#getCancellationReason()} (D7): {@code null} or
     * {@link OrderCancellationReason#ITEM_PROVISION_FAILED} render the
     * legacy text, {@link OrderCancellationReason#HOLD_NOT_SETTLED} and
     * {@link OrderCancellationReason#CONFIRMATION_DEADLINE_EXCEEDED} render
     * their own text. A {@code CONFIRMED} order marked
     * {@code SETTLED_UNCREDITED} (US-6268 T04) renders
     * {@link #SETTLED_UNCREDITED_REASON}.
     *
     * @param entity the purchase order
     * @return the explanation, or null when the state is not a failure
     */
    private String resolveFailureReason(OrderEntity entity) {
        if (entity.isSettledUncredited()) {
            return SETTLED_UNCREDITED_REASON;
        }
        if (entity.getStatus() == OrderStatus.CANCELLED) {
            return resolveCancellationReason(entity.getCancellationReason());
        }
        if (entity.getStatus() == OrderStatus.REJECTED) {
            OrderRejectionReason reason = entity.getRejectionReason() != null
                    ? entity.getRejectionReason()
                    : OrderRejectionReason.PROVISION_FAILED;
            return orderRejectionMessageService.resolve(reason).message();
        }
        return FAILURE_REASONS.get(entity.getStatus());
    }

    /**
     * Resolves the student-facing text of a {@code CANCELLED} order from its
     * recorded cause; {@code null} (a legacy row) renders the legacy text.
     *
     * @param cause the recorded cancellation cause, possibly null
     * @return the explanation
     */
    private static String resolveCancellationReason(OrderCancellationReason cause) {
        if (cause == null) {
            return ITEM_PROVISION_FAILED_REASON;
        }
        return switch (cause) {
            case HOLD_NOT_SETTLED -> HOLD_NOT_SETTLED_REASON;
            case CONFIRMATION_DEADLINE_EXCEEDED -> CONFIRMATION_DEADLINE_EXCEEDED_REASON;
            case ITEM_PROVISION_FAILED, ITEM_CREDIT_FAILED -> ITEM_PROVISION_FAILED_REASON;
            case CANCELLED_BY_STUDENT -> CANCELLED_BY_STUDENT_REASON;
            case MEMBERSHIP_NO_LONGER_VALID -> MEMBERSHIP_NO_LONGER_VALID_REASON;
        };
    }
}
