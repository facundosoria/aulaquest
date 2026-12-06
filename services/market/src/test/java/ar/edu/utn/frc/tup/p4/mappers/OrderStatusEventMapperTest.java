package ar.edu.utn.frc.tup.p4.mappers;

import ar.edu.utn.frc.tup.p4.models.enums.LifeCreditRejectionReason;
import ar.edu.utn.frc.tup.p4.dtos.order.OrderStatusEventDto;
import ar.edu.utn.frc.tup.p4.dtos.orders.OrderRejectionDto;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderRejectionReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.services.OrderRejectionMessageService;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.when;

/**
 * Direct unit tests for {@link OrderStatusEventMapper} (HD8, Slice 2): the
 * SSE frame's rejection/expiry enrichment on top of the reused
 * {@link PurchaseOrderMapper#toWireStatus} label.
 */
@ExtendWith(MockitoExtension.class)
class OrderStatusEventMapperTest {

    private static final String PRIVATE_PATH = "/api/market";
    private static final String EXPECTED_EXPIRED_MESSAGE =
            "La reserva de monedas expiró. No se te cobró nada, intentá de nuevo.";
    private static final String EXPECTED_CANCELLED_MESSAGE =
            "No se pudo acreditar el ítem en tu inventario; se te devolvieron las monedas.";

    @Mock
    private OrderRejectionMessageService orderRejectionMessageService;

    private OrderStatusEventMapper mapper;

    @BeforeEach
    void setUp() {
        mapper = new OrderStatusEventMapper(new PurchaseOrderMapper(PRIVATE_PATH), orderRejectionMessageService,
                chestPrizeView);
    }

    private OrderEntity orderWithStatus(OrderStatus status) {
        return orderWithStatus(status, null);
    }

    private OrderEntity orderWithStatus(OrderStatus status, OrderCancellationReason cancellationReason) {
        LocalDateTime now = LocalDateTime.now();
        boolean buildingCancelled = status == OrderStatus.CANCELLED && cancellationReason != null;
        OrderEntity order = OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(42L)
                .courseId("COURSE_PROG4_2026")
                .studentId("usr-student-001")
                .offerId(7L)
                .appliedPrice(new BigDecimal("350.00"))
                .idempotencyKey("idemp-1234")
                .status(buildingCancelled ? OrderStatus.ITEM_PROVISIONED : status)
                .createdAt(now)
                .updatedAt(now)
                .deleted(false)
                .build();
        if (buildingCancelled) {
            order.cancel(cancellationReason);
        }
        return order;
    }

    // ---- 5.1: REJECTED_INSUFFICIENT_FUNDS -> reason + message via OrderRejectionMessageService ----

    @Test
    @DisplayName("toEvent: REJECTED_INSUFFICIENT_FUNDS carries reason=INSUFFICIENT_FUNDS and the resolved message")
    void toEvent_shouldCarryReasonAndMessage_whenRejectedInsufficientFunds() {
        OrderEntity order = orderWithStatus(OrderStatus.REJECTED_INSUFFICIENT_FUNDS);
        String resolvedMessage = "No tenés monedas suficientes para esta compra.";
        when(orderRejectionMessageService.resolve(OrderRejectionReason.INSUFFICIENT_FUNDS))
                .thenReturn(new OrderRejectionDto(OrderRejectionReason.INSUFFICIENT_FUNDS, resolvedMessage));

        OrderStatusEventDto event = mapper.toEvent(order);

        assertEquals("42", event.getOrderId());
        assertEquals("REJECTED_INSUFFICIENT_FUNDS", event.getStatus());
        assertEquals(OrderRejectionReason.INSUFFICIENT_FUNDS.name(), event.getReason());
        assertEquals(resolvedMessage, event.getMessage());
    }

    @Test
    @DisplayName("toEvent: REJECTED carries reason and the resolved message from OrderRejectionMessageService")
    void toEvent_shouldCarryReasonAndMessage_whenRejected() {
        OrderEntity order = orderWithStatus(OrderStatus.HOLD_REQUESTED);
        order.reject(OrderRejectionReason.ACCOUNT_INACTIVE);
        String resolvedMessage = "Tu cuenta de monedas se encuentra inactiva.";
        when(orderRejectionMessageService.resolve(OrderRejectionReason.ACCOUNT_INACTIVE))
                .thenReturn(new OrderRejectionDto(OrderRejectionReason.ACCOUNT_INACTIVE, resolvedMessage));

        OrderStatusEventDto event = mapper.toEvent(order);

        assertEquals("42", event.getOrderId());
        assertEquals("REJECTED", event.getStatus());
        assertEquals(OrderRejectionReason.ACCOUNT_INACTIVE.name(), event.getReason());
        assertEquals(resolvedMessage, event.getMessage());
    }

    // ---- 5.2: EXPIRED -> generic D6 message, no reason ----

    @Test
    @DisplayName("toEvent: EXPIRED carries only the generic D6 message, no reason")
    void toEvent_shouldCarryOnlyGenericMessage_whenExpired() {
        OrderEntity order = orderWithStatus(OrderStatus.EXPIRED);

        OrderStatusEventDto event = mapper.toEvent(order);

        assertEquals("EXPIRED", event.getStatus());
        assertNull(event.getReason());
        assertEquals(EXPECTED_EXPIRED_MESSAGE, event.getMessage());
    }

    // ---- 5.3: any other status -> neither reason nor message ----

    @Test
    @DisplayName("toEvent: CREATED (wire PROCESSING) carries neither reason nor message")
    void toEvent_shouldCarryNeitherField_whenCreated() {
        OrderEntity order = orderWithStatus(OrderStatus.CREATED);

        OrderStatusEventDto event = mapper.toEvent(order);

        assertEquals("PROCESSING", event.getStatus());
        assertNull(event.getReason());
        assertNull(event.getMessage());
    }

    @Test
    @DisplayName("toEvent: HOLD_GRANTED carries neither reason nor message")
    void toEvent_shouldCarryNeitherField_whenHoldGranted() {
        OrderEntity order = orderWithStatus(OrderStatus.HOLD_GRANTED);

        OrderStatusEventDto event = mapper.toEvent(order);

        assertEquals("HOLD_GRANTED", event.getStatus());
        assertNull(event.getReason());
        assertNull(event.getMessage());
    }

    // ---- Phase 7 (HD8, US-138 T04): CANCELLED carries the generic compensation message, no reason ----

    @Test
    @DisplayName("toEvent: CANCELLED (null cause, legacy row) carries only the generic compensation message, no reason")
    void toEvent_shouldCarryOnlyGenericMessage_whenCancelled() {
        OrderEntity order = orderWithStatus(OrderStatus.CANCELLED);

        OrderStatusEventDto event = mapper.toEvent(order);

        assertEquals("CANCELLED", event.getStatus());
        assertNull(event.getReason());
        assertEquals(EXPECTED_CANCELLED_MESSAGE, event.getMessage());
    }

    // ---- US-138 T05 (D7): cause-specific CANCELLED message ----

    @Test
    @DisplayName("toEvent: CANCELLED with ITEM_PROVISION_FAILED keeps the legacy message byte-identical")
    void toEvent_shouldKeepLegacyMessage_whenCauseIsItemProvisionFailed() {
        OrderEntity order = orderWithStatus(OrderStatus.CANCELLED, OrderCancellationReason.ITEM_PROVISION_FAILED);

        OrderStatusEventDto event = mapper.toEvent(order);

        assertEquals("CANCELLED", event.getStatus());
        assertNull(event.getReason());
        assertEquals(EXPECTED_CANCELLED_MESSAGE, event.getMessage());
    }

    @Test
    @DisplayName("toEvent: CANCELLED with HOLD_NOT_SETTLED renders the new truthful message, no reason")
    void toEvent_shouldRenderTruthfulMessage_whenCauseIsHoldNotSettled() {
        OrderEntity order = orderWithStatus(OrderStatus.CANCELLED, OrderCancellationReason.HOLD_NOT_SETTLED);

        OrderStatusEventDto event = mapper.toEvent(order);

        assertEquals("CANCELLED", event.getStatus());
        assertNull(event.getReason());
        org.assertj.core.api.Assertions.assertThat(event.getMessage())
                .contains("inventario").doesNotContain("No se pudo acreditar");
    }

    @Test
    @DisplayName("toEvent: CANCELLED with CONFIRMATION_DEADLINE_EXCEEDED renders the deadline message, no reason")
    void toEvent_shouldRenderDeadlineMessage_whenCauseIsConfirmationDeadlineExceeded() {
        OrderEntity order = orderWithStatus(OrderStatus.CANCELLED,
                OrderCancellationReason.CONFIRMATION_DEADLINE_EXCEEDED);

        OrderStatusEventDto event = mapper.toEvent(order);

        assertEquals("CANCELLED", event.getStatus());
        assertNull(event.getReason());
        assertEquals("La compra no se completó a tiempo y se canceló. Las monedas reservadas se liberaron.",
                event.getMessage());
    }

    @Test
    @DisplayName("toEvent: CANCELLED with CANCELLED_BY_STUDENT carries reason and student cancellation message")
    void toEvent_shouldCarryReasonAndMessage_whenCauseIsCancelledByStudent() {
        OrderEntity order = orderWithStatus(OrderStatus.CANCELLED,
                OrderCancellationReason.CANCELLED_BY_STUDENT);

        OrderStatusEventDto event = mapper.toEvent(order);

        assertEquals("CANCELLED", event.getStatus());
        assertEquals(OrderCancellationReason.CANCELLED_BY_STUDENT.name(), event.getReason());
        assertEquals("Cancelaste la compra. Las monedas reservadas vuelven a tu saldo.",
                event.getMessage());
    }

    @Test
    @DisplayName("toEvent: ITEM_PROVISION_REQUESTED carries neither reason nor message")
    void toEvent_shouldCarryNeitherField_whenItemProvisionRequested() {
        OrderEntity order = orderWithStatus(OrderStatus.ITEM_PROVISION_REQUESTED);

        OrderStatusEventDto event = mapper.toEvent(order);

        assertEquals("ITEM_PROVISION_REQUESTED", event.getStatus());
        assertNull(event.getReason());
        assertNull(event.getMessage());
    }

    @Test
    @DisplayName("toEvent: ITEM_PROVISIONED carries neither reason nor message")
    void toEvent_shouldCarryNeitherField_whenItemProvisioned() {
        OrderEntity order = orderWithStatus(OrderStatus.ITEM_PROVISIONED);

        OrderStatusEventDto event = mapper.toEvent(order);

        assertEquals("ITEM_PROVISIONED", event.getStatus());
        assertNull(event.getReason());
        assertNull(event.getMessage());
    }

    @Test
    @DisplayName("toEvent: maps courseId, offerId, and createdAt through unchanged")
    void toEvent_shouldMapCommonFields() {
        OrderEntity order = orderWithStatus(OrderStatus.HOLD_REQUESTED);

        OrderStatusEventDto event = mapper.toEvent(order);

        assertEquals("COURSE_PROG4_2026", event.getCourseId());
        assertEquals(7L, event.getOfferId());
        assertEquals(order.getCreatedAt(), event.getCreatedAt());
    }

    @Test
    @DisplayName("toEvent: a CONFIRMED order marked SETTLED_UNCREDITED is labeled so and explains the pending refund (US-6268 T04)")
    void toEvent_shouldLabelSettledUncredited() {
        OrderEntity order = orderWithStatus(OrderStatus.CONFIRMED);
        order.markSettledUncredited(LifeCreditRejectionReason.ACCOUNT_INACTIVE);

        OrderStatusEventDto event = mapper.toEvent(order);

        assertThat(event.getStatus()).isEqualTo("SETTLED_UNCREDITED");
        assertThat(event.getMessage()).isEqualTo(OrderMapper.SETTLED_UNCREDITED_REASON);
        assertThat(event.getReason()).isNull();
    }

    @Test
    @DisplayName("toEvent: CANCELLED with MEMBERSHIP_NO_LONGER_VALID explains the revalidation and carries no reason (US-8403 T02)")
    void toEvent_shouldCarryMembershipMessage_whenCauseIsMembershipRevalidation() {
        OrderEntity order = orderWithStatus(OrderStatus.CANCELLED,
                OrderCancellationReason.MEMBERSHIP_NO_LONGER_VALID);

        OrderStatusEventDto event = mapper.toEvent(order);

        assertEquals("CANCELLED", event.getStatus());
        assertEquals("Tu inscripción al curso dejó de estar vigente durante la compra, "
                + "por lo que no se completó. No se te cobró nada.", event.getMessage());
        assertNull(event.getReason());
    }

    @Test
    @DisplayName("toEvent: a null order maps to a null frame")
    void toEvent_shouldReturnNull_whenOrderIsNull() {
        assertNull(mapper.toEvent(null));
    }

    @Mock
    private ar.edu.utn.frc.tup.p4.services.impl.ChestOrderPrizeView chestPrizeView;

    @Test
    @DisplayName("toEvent: a direct order says DIRECT, no chest and no prize (US-12004 T04)")
    void toEvent_shouldSayDirect_forADirectOrder() {
        OrderEntity order = OrderEntity.builder().id(42L).courseId("COURSE_PROG4_2026").offerId(7L)
                .status(OrderStatus.CONFIRMED).build();

        OrderStatusEventDto event = mapper.toEvent(order);

        assertThat(event.getOrderKind()).isEqualTo(ar.edu.utn.frc.tup.p4.models.enums.OrderKind.DIRECT);
        assertThat(event.getChestId()).isNull();
        assertThat(event.getDrawnPrize()).isNull();
    }

    @Test
    @DisplayName("toEvent: a chest order carries its kind, its chest and the prize the student may see")
    void toEvent_shouldCarryTheVisiblePrize_forTheStudent() {
        OrderEntity order = OrderEntity.builder().id(43L).courseId("COURSE_PROG4_2026")
                .orderKind(ar.edu.utn.frc.tup.p4.models.enums.OrderKind.CHEST).chestId(9L)
                .status(OrderStatus.CONFIRMED).build();
        ar.edu.utn.frc.tup.p4.dtos.order.OrderChestRewardDto prize =
                ar.edu.utn.frc.tup.p4.dtos.order.OrderChestRewardDto.builder().rewardId(31L).build();
        when(chestPrizeView.visiblePrize(order, false)).thenReturn(prize);

        OrderStatusEventDto event = mapper.toEvent(order);

        assertThat(event.getOrderKind()).isEqualTo(ar.edu.utn.frc.tup.p4.models.enums.OrderKind.CHEST);
        assertThat(event.getChestId()).isEqualTo(9L);
        assertThat(event.getOfferId()).isNull();
        assertThat(event.getDrawnPrize()).isSameAs(prize);
    }

    @Test
    @DisplayName("toEvent: a privileged reader asks for the prize in any status")
    void toEvent_shouldAskForThePrivilegedPrize() {
        OrderEntity order = OrderEntity.builder().id(43L).courseId("COURSE_PROG4_2026")
                .orderKind(ar.edu.utn.frc.tup.p4.models.enums.OrderKind.CHEST).chestId(9L)
                .status(OrderStatus.HOLD_GRANTED).build();
        ar.edu.utn.frc.tup.p4.dtos.order.OrderChestRewardDto prize =
                ar.edu.utn.frc.tup.p4.dtos.order.OrderChestRewardDto.builder().rewardId(31L).build();
        when(chestPrizeView.visiblePrize(order, true)).thenReturn(prize);

        assertThat(mapper.toEvent(order, true).getDrawnPrize()).isSameAs(prize);
    }
}
