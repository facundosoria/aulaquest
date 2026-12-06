package ar.edu.utn.frc.tup.p4.mappers;

import ar.edu.utn.frc.tup.p4.models.enums.LifeCreditRejectionReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderSettlementMark;
import ar.edu.utn.frc.tup.p4.dtos.order.OrderDetailDto;
import ar.edu.utn.frc.tup.p4.dtos.order.OrderSummaryDto;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderRejectionReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.models.enums.OrderReviewReason;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class OrderMapperTest {

    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final String STUDENT_ID = "STUDENT_501";
    private static final String OFFER_NAME = "Escudo de Hierro";
    private static final LocalDateTime CREATED_AT = LocalDateTime.of(2026, 9, 20, 10, 30);
    private static final LocalDateTime UPDATED_AT = LocalDateTime.of(2026, 9, 20, 10, 35);

    private static final Set<OrderStatus> NON_FAILURE_STATES = EnumSet.of(
            OrderStatus.CREATED,
            OrderStatus.HOLD_REQUESTED,
            OrderStatus.HOLD_GRANTED,
            // In-flight and successful hand-off states added by US-138 T04
            // (D3): neither ends the purchase without delivering the item,
            // so neither carries a failure reason.
            OrderStatus.ITEM_PROVISION_REQUESTED,
            OrderStatus.ITEM_PROVISIONED,
            OrderStatus.CONFIRMED,
            // Wire-response label only (D1): never persisted as an order's actual
            // status, so it can never reach this mapper with a real entity.
            OrderStatus.PROCESSING);

    private static final Map<OrderStatus, String> EXPECTED_FAILURE_MESSAGES = new EnumMap<>(Map.of(
            OrderStatus.REJECTED_INSUFFICIENT_FUNDS, "No tenías monedas suficientes para completar la compra.",
            OrderStatus.REJECTED, "No pudimos completar la compra.",
            OrderStatus.CANCELLED, "No se pudo acreditar el ítem en tu inventario; se te devolvieron las monedas.",
            OrderStatus.EXPIRED, "La reserva de monedas venció antes de completarse la compra."));

    private OrderMapper orderMapper;

    @BeforeEach
    void setUp() {
        orderMapper = new OrderMapper();
    }

    private OrderEntity buildOrder(OrderStatus status) {
        return buildOrder(status, null);
    }

    private OrderEntity buildOrder(OrderStatus status, OrderCancellationReason cancellationReason) {
        boolean buildingCancelled = status == OrderStatus.CANCELLED && cancellationReason != null;
        OrderEntity order = OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(42L)
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID)
                .offerId(7L)
                .itemType(ItemType.SHIELD)
                .iconShape(3)
                .iconVariant("amber")
                .appliedPrice(new BigDecimal("150.00"))
                .status(buildingCancelled ? OrderStatus.ITEM_PROVISIONED : status)
                .holdId("HOLD-123")
                .stockReservationId("RES-456")
                .idempotencyKey("idem-789")
                .createdAt(CREATED_AT)
                .updatedAt(UPDATED_AT)
                .deleted(Boolean.FALSE)
                .build();
        if (buildingCancelled) {
            order.cancel(cancellationReason);
        }
        return order;
    }

    @Test
    @DisplayName("Summary maps identity, offer, price snapshot, status and creation date")
    void toSummaryDto_shouldMapEveryExposedField_whenOrderIsConfirmed() {
        OrderSummaryDto dto = orderMapper.toSummaryDto(buildOrder(OrderStatus.CONFIRMED), OFFER_NAME);

        assertEquals(42L, dto.getOrderId());
        assertEquals(7L, dto.getOfferId());
        assertEquals(OFFER_NAME, dto.getCustomName());
        assertEquals(ItemType.SHIELD, dto.getItemType());
        assertEquals(0, new BigDecimal("150.00").compareTo(dto.getCoinPrice()));
        assertEquals(OrderStatus.CONFIRMED, dto.getStatus());
        assertEquals(CREATED_AT, dto.getCreatedAt());
    }

    @Test
    @DisplayName("Summary sources coinPrice from the order's appliedPrice snapshot, not the offer")
    void toSummaryDto_shouldSourceCoinPriceFromAppliedPrice_whenMapping() {
        OrderEntity order = buildOrder(OrderStatus.CONFIRMED);
        order.setAppliedPrice(new BigDecimal("1000.00"));

        OrderSummaryDto dto = orderMapper.toSummaryDto(order, OFFER_NAME);

        assertEquals(0, new BigDecimal("1000.00").compareTo(dto.getCoinPrice()));
    }

    @Test
    @DisplayName("Detail adds courseId and updatedAt on top of the summary fields")
    void toDetailDto_shouldAddCourseIdAndUpdatedAt_whenMapping() {
        OrderDetailDto dto = orderMapper.toDetailDto(buildOrder(OrderStatus.CONFIRMED), OFFER_NAME);

        assertEquals(42L, dto.getOrderId());
        assertEquals(COURSE_ID, dto.getCourseId());
        assertEquals(7L, dto.getOfferId());
        assertEquals(OFFER_NAME, dto.getCustomName());
        assertEquals(ItemType.SHIELD, dto.getItemType());
        assertEquals(OrderStatus.CONFIRMED, dto.getStatus());
        assertEquals(CREATED_AT, dto.getCreatedAt());
        assertEquals(UPDATED_AT, dto.getUpdatedAt());
    }

    @Test
    @DisplayName("An unresolved offer name leaves customName null on both payloads")
    void toDto_shouldLeaveCustomNameNull_whenOfferNameCouldNotBeResolved() {
        OrderEntity order = buildOrder(OrderStatus.CONFIRMED);

        assertNull(orderMapper.toSummaryDto(order, null).getCustomName());
        assertNull(orderMapper.toDetailDto(order, null).getCustomName());
    }

    @Test
    @DisplayName("Both payloads expose the icon copied at purchase time in snake_case (Task #13385)")
    void toDtos_shouldExposeTheCopiedIcon_inSnakeCase() {
        OrderEntity order = buildOrder(OrderStatus.CONFIRMED);
        com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules();

        com.fasterxml.jackson.databind.JsonNode summary = mapper.valueToTree(orderMapper.toSummaryDto(order, OFFER_NAME));
        com.fasterxml.jackson.databind.JsonNode detail = mapper.valueToTree(orderMapper.toDetailDto(order, OFFER_NAME));

        assertThat(summary.get("icon_shape").asInt()).isEqualTo(3);
        assertThat(summary.get("icon_variant").asText()).isEqualTo("amber");
        assertThat(detail.get("icon_shape").asInt()).isEqualTo(3);
        assertThat(detail.get("icon_variant").asText()).isEqualTo("amber");
    }

    @Test
    @DisplayName("Legacy orders serialize a null item type explicitly on both payloads")
    void toDto_shouldSerializeNullItemType_whenOrderHasNoSnapshot() {
        OrderEntity order = buildOrder(OrderStatus.CONFIRMED);
        order.setItemType(null);
        com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules();

        com.fasterxml.jackson.databind.JsonNode summary = mapper.valueToTree(orderMapper.toSummaryDto(order, OFFER_NAME));
        com.fasterxml.jackson.databind.JsonNode detail = mapper.valueToTree(orderMapper.toDetailDto(order, OFFER_NAME));

        assertThat(summary.has("item_type")).isTrue();
        assertThat(summary.get("item_type").isNull()).isTrue();
        assertThat(detail.has("item_type")).isTrue();
        assertThat(detail.get("item_type").isNull()).isTrue();
    }

    @Test
    @DisplayName("Rejected purchase explains the missing funds")
    void toSummaryDto_shouldExplainInsufficientFunds_whenOrderWasRejected() {
        OrderSummaryDto dto =
                orderMapper.toSummaryDto(buildOrder(OrderStatus.REJECTED_INSUFFICIENT_FUNDS), OFFER_NAME);

        assertEquals("No tenías monedas suficientes para completar la compra.", dto.getFailureReason());
    }

    @Test
    @DisplayName("Compensated purchase (null cause, legacy row) explains the refund")
    void toSummaryDto_shouldExplainTheRefund_whenOrderWasCancelled() {
        OrderSummaryDto dto = orderMapper.toSummaryDto(buildOrder(OrderStatus.CANCELLED), OFFER_NAME);

        assertEquals("No se pudo acreditar el ítem en tu inventario; se te devolvieron las monedas.",
                dto.getFailureReason());
    }

    // ---- US-138 T05 (D7): cause-specific CANCELLED text ----

    @Test
    @DisplayName("CANCELLED with ITEM_PROVISION_FAILED keeps the legacy text byte-identical")
    void toSummaryDto_shouldKeepLegacyText_whenCauseIsItemProvisionFailed() {
        OrderSummaryDto dto = orderMapper.toSummaryDto(
                buildOrder(OrderStatus.CANCELLED, OrderCancellationReason.ITEM_PROVISION_FAILED), OFFER_NAME);

        assertEquals("No se pudo acreditar el ítem en tu inventario; se te devolvieron las monedas.",
                dto.getFailureReason());
    }

    @Test
    @DisplayName("CANCELLED with HOLD_NOT_SETTLED renders the new truthful text")
    void toSummaryDto_shouldRenderTruthfulText_whenCauseIsHoldNotSettled() {
        OrderSummaryDto dto = orderMapper.toSummaryDto(
                buildOrder(OrderStatus.CANCELLED, OrderCancellationReason.HOLD_NOT_SETTLED), OFFER_NAME);

        assertEquals(0, dto.getFailureReason().indexOf("El ítem ya está en tu inventario"));
        org.assertj.core.api.Assertions.assertThat(dto.getFailureReason()).doesNotContain("No se pudo acreditar");
    }

    @Test
    @DisplayName("toDetailDto: CANCELLED with HOLD_NOT_SETTLED renders the new truthful text")
    void toDetailDto_shouldRenderTruthfulText_whenCauseIsHoldNotSettled() {
        OrderDetailDto dto = orderMapper.toDetailDto(
                buildOrder(OrderStatus.CANCELLED, OrderCancellationReason.HOLD_NOT_SETTLED), OFFER_NAME);

        org.assertj.core.api.Assertions.assertThat(dto.getFailureReason())
                .contains("inventario").doesNotContain("No se pudo acreditar");
    }

    @Test
    @DisplayName("CANCELLED with CONFIRMATION_DEADLINE_EXCEEDED renders the deadline text (US-7697 T03)")
    void toSummaryDto_shouldRenderDeadlineText_whenCauseIsConfirmationDeadlineExceeded() {
        OrderSummaryDto dto = orderMapper.toSummaryDto(buildOrder(OrderStatus.CANCELLED,
                OrderCancellationReason.CONFIRMATION_DEADLINE_EXCEEDED), OFFER_NAME);

        assertEquals("La compra no se completó a tiempo y se canceló. Las monedas reservadas se liberaron.",
                dto.getFailureReason());
    }

    @Test
    @DisplayName("toDetailDto: CANCELLED with CONFIRMATION_DEADLINE_EXCEEDED renders the deadline text")
    void toDetailDto_shouldRenderDeadlineText_whenCauseIsConfirmationDeadlineExceeded() {
        OrderDetailDto dto = orderMapper.toDetailDto(buildOrder(OrderStatus.CANCELLED,
                OrderCancellationReason.CONFIRMATION_DEADLINE_EXCEEDED), OFFER_NAME);

        assertEquals("La compra no se completó a tiempo y se canceló. Las monedas reservadas se liberaron.",
                dto.getFailureReason());
    }

    @Test
    @DisplayName("CANCELLED with CANCELLED_BY_STUDENT renders the student cancellation explanation and maps cancellation_reason")
    void toDetailDto_shouldRenderStudentCancellationText_andCancellationReason() {
        OrderDetailDto dto = orderMapper.toDetailDto(buildOrder(OrderStatus.CANCELLED,
                OrderCancellationReason.CANCELLED_BY_STUDENT), OFFER_NAME);

        assertEquals("Cancelaste la compra. Las monedas reservadas vuelven a tu saldo.",
                dto.getFailureReason());
        assertEquals(OrderCancellationReason.CANCELLED_BY_STUDENT, dto.getCancellationReason());
    }

    @Test
    @DisplayName("Expired hold explains the timeout")
    void toSummaryDto_shouldExplainTheTimeout_whenHoldExpired() {
        OrderSummaryDto dto = orderMapper.toSummaryDto(buildOrder(OrderStatus.EXPIRED), OFFER_NAME);

        assertEquals("La reserva de monedas venció antes de completarse la compra.", dto.getFailureReason());
    }

    @Test
    @DisplayName("The detail payload carries the same failure reason as the summary")
    void toDetailDto_shouldCarryTheFailureReason_whenOrderFailed() {
        OrderDetailDto dto = orderMapper.toDetailDto(buildOrder(OrderStatus.REJECTED_INSUFFICIENT_FUNDS), OFFER_NAME);

        assertEquals("No tenías monedas suficientes para completar la compra.", dto.getFailureReason());
    }

    @Test
    @DisplayName("REJECTED with ACCOUNT_INACTIVE renders the specific provisional message")
    void toSummaryDto_shouldRenderSpecificMessage_whenOrderIsRejectedWithReason() {
        OrderEntity order = buildOrder(OrderStatus.HOLD_REQUESTED);
        order.reject(OrderRejectionReason.ACCOUNT_INACTIVE);

        OrderSummaryDto summary = orderMapper.toSummaryDto(order, OFFER_NAME);
        OrderDetailDto detail = orderMapper.toDetailDto(order, OFFER_NAME);

        assertEquals("Tu cuenta de monedas se encuentra inactiva.", summary.getFailureReason());
        assertEquals("Tu cuenta de monedas se encuentra inactiva.", detail.getFailureReason());
    }

    @ParameterizedTest
    @EnumSource(OrderStatus.class)
    @DisplayName("Every state either yields its failure message or none at all")
    void toSummaryDto_shouldResolveFailureReasonForEveryState_whenMappingAnyStatus(OrderStatus status) {
        OrderSummaryDto dto = orderMapper.toSummaryDto(buildOrder(status), OFFER_NAME);

        if (NON_FAILURE_STATES.contains(status)) {
            assertNull(dto.getFailureReason(), "A non-failure state must not carry a failure reason: " + status);
        } else {
            assertNotNull(dto.getFailureReason(), "A failure state must carry a failure reason: " + status);
            assertEquals(EXPECTED_FAILURE_MESSAGES.get(status), dto.getFailureReason());
        }
    }

    @Test
    @DisplayName("The failure-reason mapping is total: every OrderStatus is classified")
    void failureReasonMapping_shouldCoverEveryOrderStatus_whenTheStateMachineGrows() {
        Set<OrderStatus> classified = EnumSet.copyOf(NON_FAILURE_STATES);
        classified.addAll(EXPECTED_FAILURE_MESSAGES.keySet());

        assertEquals(EnumSet.allOf(OrderStatus.class), classified,
                "A new OrderStatus was added without deciding whether it carries a failure reason");
    }

    @Test
    @DisplayName("toDetailDto: a CONFIRMED order marked SETTLED_UNCREDITED carries the uncredited failure reason (US-6268 T04)")
    void toDetailDto_shouldExplainSettledUncredited() {
        OrderEntity order = buildOrder(OrderStatus.CONFIRMED);
        order.markSettledUncredited(LifeCreditRejectionReason.ACCOUNT_NOT_FOUND);

        assertThat(orderMapper.toDetailDto(order, OFFER_NAME).getFailureReason())
                .isEqualTo(OrderMapper.SETTLED_UNCREDITED_REASON);
        assertThat(orderMapper.toDetailDto(buildOrder(OrderStatus.CONFIRMED), OFFER_NAME).getFailureReason()).isNull();
    }

    @Test
    @DisplayName("toSummaryDto/toDetailDto: expose settlementMark so REST clients tell a charged-but-uncredited order apart (US-6268 T04)")
    void shouldExposeSettlementMark() {
        OrderEntity order = buildOrder(OrderStatus.CONFIRMED);
        order.markSettledUncredited(LifeCreditRejectionReason.ACCOUNT_INACTIVE);

        assertThat(orderMapper.toSummaryDto(order, OFFER_NAME).getSettlementMark())
                .isEqualTo(OrderSettlementMark.SETTLED_UNCREDITED);
        assertThat(orderMapper.toDetailDto(order, OFFER_NAME).getSettlementMark())
                .isEqualTo(OrderSettlementMark.SETTLED_UNCREDITED);
        assertThat(orderMapper.toSummaryDto(buildOrder(OrderStatus.CONFIRMED), OFFER_NAME).getSettlementMark()).isNull();
    }

    @Test
    void shouldExposeReviewReason_withoutChangingPurchaseState() {
        OrderEntity order = buildOrder(OrderStatus.ITEM_PROVISIONED);
        order.markForReview(OrderReviewReason.HOLD_VERIFICATION_UNRESOLVED);

        assertThat(orderMapper.toDetailDto(order, OFFER_NAME).getReviewReason())
                .isEqualTo(OrderReviewReason.HOLD_VERIFICATION_UNRESOLVED);
        assertThat(orderMapper.toSummaryDto(order, OFFER_NAME).getReviewReason())
                .isEqualTo(OrderReviewReason.HOLD_VERIFICATION_UNRESOLVED);
        assertThat(orderMapper.toDetailDto(order, OFFER_NAME).getStatus()).isEqualTo(OrderStatus.ITEM_PROVISIONED);
        assertThat(orderMapper.toDetailDto(buildOrder(OrderStatus.CONFIRMED), OFFER_NAME).getReviewReason()).isNull();
    }

    @Test
    void reviewReason_shouldSerializeSnakeCase_andOmitUnmarkedField() {
        OrderEntity order = buildOrder(OrderStatus.ITEM_PROVISIONED);
        order.markForReview(OrderReviewReason.HOLD_VERIFICATION_UNRESOLVED);
        com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper()
                .findAndRegisterModules();
        com.fasterxml.jackson.databind.JsonNode marked = mapper.valueToTree(orderMapper.toDetailDto(order, OFFER_NAME));
        com.fasterxml.jackson.databind.JsonNode unmarked = mapper.valueToTree(
                orderMapper.toDetailDto(buildOrder(OrderStatus.CONFIRMED), OFFER_NAME));

        assertThat(marked.get("review_reason").asText()).isEqualTo("HOLD_VERIFICATION_UNRESOLVED");
        assertThat(marked.has("reviewReason")).isFalse();
        assertThat(unmarked.has("review_reason")).isFalse();
    }

    @Test
    void revokeFailed_shouldBeExposedSnakeCase_evenWithAnotherReviewReason_andOmittedOtherwise() {
        OrderEntity order = buildOrder(OrderStatus.CANCELLED);
        order.markForReview(OrderReviewReason.LIFE_CREDIT_SHORTFALL);
        order.markRevokeFailed();
        com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper()
                .findAndRegisterModules();
        com.fasterxml.jackson.databind.JsonNode flagged = mapper.valueToTree(orderMapper.toDetailDto(order, OFFER_NAME));
        com.fasterxml.jackson.databind.JsonNode summary = mapper.valueToTree(orderMapper.toSummaryDto(order, OFFER_NAME));
        com.fasterxml.jackson.databind.JsonNode clean = mapper.valueToTree(
                orderMapper.toDetailDto(buildOrder(OrderStatus.CONFIRMED), OFFER_NAME));

        assertThat(flagged.get("review_reason").asText()).isEqualTo("LIFE_CREDIT_SHORTFALL");
        assertThat(flagged.get("revoke_failed").asBoolean()).isTrue();
        assertThat(summary.get("revoke_failed").asBoolean()).isTrue();
        assertThat(clean.has("revoke_failed")).isFalse();
    }

    @Test
    @DisplayName("CANCELLED with MEMBERSHIP_NO_LONGER_VALID explains the membership revalidation veto (US-8403 T02)")
    void toDetailDto_shouldRenderMembershipNoLongerValidText_whenCauseIsMembershipRevalidation() {
        OrderSummaryDto summary = orderMapper.toSummaryDto(
                buildOrder(OrderStatus.CANCELLED, OrderCancellationReason.MEMBERSHIP_NO_LONGER_VALID), OFFER_NAME);
        OrderDetailDto detail = orderMapper.toDetailDto(
                buildOrder(OrderStatus.CANCELLED, OrderCancellationReason.MEMBERSHIP_NO_LONGER_VALID), OFFER_NAME);

        assertEquals("Tu inscripción al curso dejó de estar vigente durante la compra, "
                + "por lo que no se completó. No se te cobró nada.", summary.getFailureReason());
        assertEquals("Tu inscripción al curso dejó de estar vigente durante la compra, "
                + "por lo que no se completó. No se te cobró nada.", detail.getFailureReason());
        assertEquals(OrderCancellationReason.MEMBERSHIP_NO_LONGER_VALID, detail.getCancellationReason());
    }

    @Test
    @DisplayName("A null order is mapped to null DTOs")
    void toDtos_shouldReturnNull_whenOrderIsNull() {
        assertNull(orderMapper.toSummaryDto(null, OFFER_NAME));
        assertNull(orderMapper.toDetailDto(null, OFFER_NAME));
    }

    @Test
    @DisplayName("toDetailDto: a chest order carries its kind, its chest and the given prize (US-12004 T04)")
    void toDetailDto_shouldCarryTheChestAndThePrize() {
        OrderEntity order = OrderEntity.builder().id(43L).courseId(COURSE_ID).studentId(STUDENT_ID)
                .orderKind(ar.edu.utn.frc.tup.p4.models.enums.OrderKind.CHEST).chestId(9L).offerName("Cofre")
                .itemType(ItemType.SHIELD).appliedPrice(new BigDecimal("150.00")).status(OrderStatus.CONFIRMED)
                .createdAt(CREATED_AT).updatedAt(UPDATED_AT).build();
        ar.edu.utn.frc.tup.p4.dtos.order.OrderChestRewardDto prize =
                ar.edu.utn.frc.tup.p4.dtos.order.OrderChestRewardDto.builder().rewardId(31L).build();

        OrderDetailDto dto = new OrderMapper().toDetailDto(order, "Cofre", prize);

        assertThat(dto.getOrderKind()).isEqualTo(ar.edu.utn.frc.tup.p4.models.enums.OrderKind.CHEST);
        assertThat(dto.getChestId()).isEqualTo(9L);
        assertThat(dto.getOfferId()).isNull();
        assertThat(dto.getCustomName()).isEqualTo("Cofre");
        assertThat(dto.getDrawnPrize()).isSameAs(prize);
    }

    @Test
    @DisplayName("toDetailDto: a direct order says DIRECT and has no prize")
    void toDetailDto_shouldSayDirect_withoutPrize() {
        OrderEntity order = OrderEntity.builder().id(42L).courseId(COURSE_ID).studentId(STUDENT_ID).offerId(7L)
                .appliedPrice(new BigDecimal("10.00")).status(OrderStatus.CONFIRMED).build();

        OrderDetailDto dto = new OrderMapper().toDetailDto(order, OFFER_NAME);

        assertThat(dto.getOrderKind()).isEqualTo(ar.edu.utn.frc.tup.p4.models.enums.OrderKind.DIRECT);
        assertThat(dto.getChestId()).isNull();
        assertThat(dto.getDrawnPrize()).isNull();
    }
}
