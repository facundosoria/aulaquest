package ar.edu.utn.frc.tup.p4.mappers;

import ar.edu.utn.frc.tup.p4.dtos.order.OrderDetailDto;
import ar.edu.utn.frc.tup.p4.dtos.order.OrderStatusEventDto;
import ar.edu.utn.frc.tup.p4.dtos.order.OrderSummaryDto;
import ar.edu.utn.frc.tup.p4.dtos.order.PurchaseOrderResponseDto;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderRejectionReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderSettlementMark;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.services.impl.OrderRejectionMessageServiceImpl;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Outcome codes of success responses (US-9515 T05): every terminal state that
 * did not deliver the item carries {@code code} (+ {@code params} in the SSE
 * frame, {@code failure_code} in the order list/detail), next to the
 * unchanged {@code reason}, {@code message} and {@code failure_reason}.
 */
class OrderOutcomeCodesTest {

    private OrderStatusEventMapper eventMapper;

    private OrderMapper orderMapper;

    @BeforeEach
    void setUp() {
        eventMapper = new OrderStatusEventMapper(new PurchaseOrderMapper("/api/market"),
                new OrderRejectionMessageServiceImpl(),
                org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.services.impl.ChestOrderPrizeView.class));
        orderMapper = new OrderMapper();
    }

    private static OrderEntity order(OrderStatus status, OrderRejectionReason rejection,
                                     OrderCancellationReason cancellation, OrderSettlementMark mark) {
        LocalDateTime now = LocalDateTime.now();
        return OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(42L)
                .courseId("COURSE_PROG4_2026")
                .studentId("usr-student-001")
                .offerId(7L)
                .appliedPrice(new BigDecimal("350.00"))
                .idempotencyKey("idemp-1234")
                .status(status)
                .rejectionReason(rejection)
                .cancellationReason(cancellation)
                .settlementMark(mark)
                .createdAt(now)
                .updatedAt(now)
                .deleted(false)
                .build();
    }

    static Stream<Arguments> terminalOutcomes() {
        return Stream.of(
                Arguments.of(OrderStatus.REJECTED_INSUFFICIENT_FUNDS, null, null, null,
                        MarketErrorCode.MARKET_INSUFFICIENT_FUNDS),
                Arguments.of(OrderStatus.REJECTED, OrderRejectionReason.LIFE_CAP_REACHED, null, null,
                        MarketErrorCode.MARKET_LIFE_CAP_REACHED),
                Arguments.of(OrderStatus.REJECTED, OrderRejectionReason.ACCOUNT_NOT_FOUND, null, null,
                        MarketErrorCode.MARKET_COIN_ACCOUNT_NOT_FOUND),
                Arguments.of(OrderStatus.REJECTED, OrderRejectionReason.ACCOUNT_INACTIVE, null, null,
                        MarketErrorCode.MARKET_COIN_ACCOUNT_INACTIVE),
                Arguments.of(OrderStatus.REJECTED, OrderRejectionReason.INVALID_TTL, null, null,
                        MarketErrorCode.MARKET_HOLD_REJECTED),
                Arguments.of(OrderStatus.REJECTED, OrderRejectionReason.PROVISION_FAILED, null, null,
                        MarketErrorCode.MARKET_PURCHASE_FAILED),
                Arguments.of(OrderStatus.EXPIRED, null, null, null, MarketErrorCode.MARKET_HOLD_EXPIRED),
                Arguments.of(OrderStatus.CANCELLED, null, null, null, MarketErrorCode.MARKET_ITEM_PROVISION_FAILED),
                Arguments.of(OrderStatus.CANCELLED, null, OrderCancellationReason.ITEM_CREDIT_FAILED, null,
                        MarketErrorCode.MARKET_ITEM_PROVISION_FAILED),
                Arguments.of(OrderStatus.CANCELLED, null, OrderCancellationReason.HOLD_NOT_SETTLED, null,
                        MarketErrorCode.MARKET_HOLD_NOT_SETTLED),
                Arguments.of(OrderStatus.CANCELLED, null, OrderCancellationReason.CONFIRMATION_DEADLINE_EXCEEDED, null,
                        MarketErrorCode.MARKET_CONFIRMATION_DEADLINE_EXCEEDED),
                Arguments.of(OrderStatus.CANCELLED, null, OrderCancellationReason.MEMBERSHIP_NO_LONGER_VALID, null,
                        MarketErrorCode.MARKET_MEMBERSHIP_NO_LONGER_VALID),
                Arguments.of(OrderStatus.CONFIRMED, null, null, OrderSettlementMark.SETTLED_UNCREDITED,
                        MarketErrorCode.MARKET_SETTLED_UNCREDITED));
    }

    @ParameterizedTest(name = "{0} {1} {2} {3} -> {4}")
    @MethodSource("terminalOutcomes")
    @DisplayName("SSE frame and order list/detail carry the same outcome code")
    void terminalStatesCarryCode(OrderStatus status, OrderRejectionReason rejection,
                                 OrderCancellationReason cancellation, OrderSettlementMark mark,
                                 MarketErrorCode expected) {
        OrderEntity order = order(status, rejection, cancellation, mark);

        OrderStatusEventDto event = eventMapper.toEvent(order);
        OrderSummaryDto summary = orderMapper.toSummaryDto(order, "Vida extra");
        OrderDetailDto detail = orderMapper.toDetailDto(order, "Vida extra");

        assertThat(event.getCode()).isEqualTo(expected);
        assertThat(event.getParams()).isNotNull();
        assertThat(event.getMessage()).isNotBlank();
        assertThat(summary.getFailureCode()).isEqualTo(expected);
        assertThat(summary.getFailureReason()).isNotBlank();
        assertThat(detail.getFailureCode()).isEqualTo(expected);
    }

    @ParameterizedTest
    @EnumSource(value = OrderStatus.class, names = {"CREATED", "HOLD_REQUESTED", "HOLD_GRANTED", "CONFIRMED"})
    @DisplayName("States that did not fail carry no code and no failure_code")
    void nonFailedStatesCarryNoCode(OrderStatus status) {
        OrderEntity order = order(status, null, null, null);

        assertThat(eventMapper.toEvent(order).getCode()).isNull();
        assertThat(eventMapper.toEvent(order).getParams()).isNull();
        assertThat(orderMapper.toSummaryDto(order, null).getFailureCode()).isNull();
    }

    @Test
    @DisplayName("Life cap frame keeps its reason without inventing a global maximum")
    void lifeCapFrameDoesNotInventMaximumLives() {
        OrderStatusEventDto event = eventMapper.toEvent(
                order(OrderStatus.REJECTED, OrderRejectionReason.LIFE_CAP_REACHED, null, null));

        assertThat(event.getReason()).isEqualTo(OrderRejectionReason.LIFE_CAP_REACHED.name());
        assertThat(event.getParams()).doesNotContainKey("maxLives");
    }

    @Test
    @DisplayName("A technical hold rejection groups under MARKET_HOLD_REJECTED with params.holdReason")
    void holdRejectionCarriesHoldReason() {
        OrderStatusEventDto event = eventMapper.toEvent(
                order(OrderStatus.REJECTED, OrderRejectionReason.MALFORMED_COMMAND, null, null));

        assertThat(event.getCode()).isEqualTo(MarketErrorCode.MARKET_HOLD_REJECTED);
        assertThat(event.getParams()).isEqualTo(Map.of("holdReason", "MALFORMED_COMMAND"));
    }

    @Test
    @DisplayName("Cancelled frames keep the Spanish texts the frontend searches for")
    void cancelledFramesKeepSpanishTexts() {
        OrderStatusEventDto notSettled = eventMapper.toEvent(
                order(OrderStatus.CANCELLED, null, OrderCancellationReason.HOLD_NOT_SETTLED, null));
        OrderStatusEventDto refunded = eventMapper.toEvent(order(OrderStatus.CANCELLED, null, null, null));

        assertThat(notSettled.getMessage()).contains("no se descontaron monedas");
        assertThat(refunded.getMessage()).contains("devolvieron las monedas");
    }

    @Test
    @DisplayName("An expired order carries code MARKET_HOLD_EXPIRED and EXPIRED_MESSAGE on SSE and detail (US-10510)")
    void expiredOrderCarriesMarketHoldExpiredCodeAndMessage() {
        OrderEntity order = order(OrderStatus.EXPIRED, null, null, null);

        OrderStatusEventDto event = eventMapper.toEvent(order);
        OrderDetailDto detail = orderMapper.toDetailDto(order, "Vida extra");

        assertThat(event.getCode()).isEqualTo(MarketErrorCode.MARKET_HOLD_EXPIRED);
        assertThat(event.getMessage()).isEqualTo("La reserva de monedas expiró. No se te cobró nada, intentá de nuevo.");
        assertThat(detail.getFailureCode()).isEqualTo(MarketErrorCode.MARKET_HOLD_EXPIRED);
        assertThat(detail.getFailureReason()).isEqualTo("La reserva de monedas venció antes de completarse la compra.");
    }

    @Test
    @DisplayName("Order creation answers code MARKET_ORDER_CREATED next to its message")
    void orderCreationCarriesCode() {
        PurchaseOrderResponseDto response = new PurchaseOrderMapper("/api/market")
                .toResponse(order(OrderStatus.CREATED, null, null, null));

        assertThat(response.getCode()).isEqualTo(MarketErrorCode.MARKET_ORDER_CREATED);
        assertThat(response.getMessage()).isEqualTo("Orden creada correctamente.");
    }

    @Test
    @DisplayName("Wire names: code, params and failure_code are snake_case and omitted when absent")
    void wireNames() {
        JsonMapper mapper = JsonMapper.builder().findAndAddModules().build();
        OrderEntity failed = order(OrderStatus.EXPIRED, null, null, null);

        String event = mapper.writeValueAsString(eventMapper.toEvent(failed));
        String summary = mapper.writeValueAsString(orderMapper.toSummaryDto(failed, null));
        String ok = mapper.writeValueAsString(eventMapper.toEvent(order(OrderStatus.CONFIRMED, null, null, null)));

        assertThat(event).contains("\"code\":\"MARKET_HOLD_EXPIRED\"", "\"params\":{}");
        assertThat(summary).contains("\"failure_code\":\"MARKET_HOLD_EXPIRED\"").doesNotContain("failureCode");
        assertThat(ok).doesNotContain("\"code\"", "\"params\"");
    }
}
