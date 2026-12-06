package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.clients.OrderEventPublisher;
import ar.edu.utn.frc.tup.p4.configs.CreditRetryProperties;
import ar.edu.utn.frc.tup.p4.configs.MessagingProperties;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.events.ItemConfirmedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.LifePurchaseConfirmedPayloadDto;
import ar.edu.utn.frc.tup.p4.entities.OrderCreditRetryEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.CreditRetryKind;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.LifeCreditRejectionReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderSettlementMark;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.OrderCreditRetryRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.services.impl.ConfirmationDeadlinePolicy;
import ar.edu.utn.frc.tup.p4.services.impl.CreditRetryMetrics;
import ar.edu.utn.frc.tup.p4.services.impl.CreditRetryServiceImpl;
import ar.edu.utn.frc.tup.p4.services.impl.LifePurchaseMetrics;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link CreditRetryServiceImpl} (tpi-market#427).
 */
@ExtendWith(MockitoExtension.class)
class CreditRetryServiceImplTest {

    private static final ZoneId ZONE = ZoneId.of("America/Argentina/Cordoba");
    private static final Instant NOW = Instant.parse("2026-11-21T15:00:00Z");
    private static final LocalDateTime LOCAL_NOW = LocalDateTime.ofInstant(NOW, ZONE);
    private static final Long ORDER_ID = 42L;
    private static final String ORDER_REF = "c73e1c66-419b-4b21-b0db-6e65b7f1165d";
    private static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules();

    @Mock
    private OrderCreditRetryRepository retryRepository;

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private OutboxEventRepository outboxEventRepository;

    @Mock
    private OrderEventPublisher orderEventPublisher;

    @Mock
    private ConfirmationDeadlinePolicy deadlinePolicy;

    @Mock
    private LifePurchaseMetrics lifePurchaseMetrics;

    private SimpleMeterRegistry registry;

    private CreditRetryServiceImpl service;

    @BeforeEach
    void setUp() {
        registry = new SimpleMeterRegistry();
        service = new CreditRetryServiceImpl(retryRepository, orderRepository, outboxEventRepository,
                orderEventPublisher, new MessagingProperties(), new CreditRetryProperties(), deadlinePolicy,
                lifePurchaseMetrics, new CreditRetryMetrics(registry), JSON,
                new TransactionTemplate(mock(PlatformTransactionManager.class)), Clock.fixed(NOW, ZONE));
    }

    private static OrderEntity order(OrderStatus status, ItemType itemType) {
        return OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(ORDER_ID)
                .orderRef(UUID.fromString(ORDER_REF))
                .courseId("COURSE_PROG4_2026")
                .studentId("usr-student-001")
                .offerId(7L)
                .itemType(itemType)
                .appliedPrice(new BigDecimal("100.00"))
                .status(status)
                .idempotencyKey("idem-427")
                .createdAt(LOCAL_NOW)
                .updatedAt(LOCAL_NOW)
                .deleted(false)
                .build();
    }

    private static OrderCreditRetryEntity dueRetry(OrderEntity order, CreditRetryKind kind) {
        OrderCreditRetryEntity retry = OrderCreditRetryEntity.start(order, kind, LOCAL_NOW.minusMinutes(2));
        retry.scheduleNext(new CreditRetryProperties().delaysFor(kind), LOCAL_NOW.minusMinutes(2));
        return retry;
    }

    private static OutboxEventEntity outboxRow(String eventType, Object payload, Instant createdAt) throws Exception {
        EventEnvelope<Object> envelope = EventEnvelope.of(eventType, "tema-09-market-service", payload);
        return OutboxEventEntity.builder()
                .id(envelope.eventId())
                .organizationId(TestOrganizations.ORG_A)
                .aggregateType(OutboxEventEntity.AGGREGATE_ORDER)
                .aggregateId(ORDER_ID)
                .topic("market.events")
                .eventType(eventType)
                .payload(JSON.writeValueAsString(envelope))
                .createdAt(createdAt)
                .build();
    }

    private static ItemConfirmedPayloadDto itemPayload() {
        return ItemConfirmedPayloadDto.builder()
                .studentId("usr-student-001").courseId("COURSE_PROG4_2026").orderId(ORDER_REF)
                .catalogItemId("7").itemName("Escudo").itemType(ItemType.SHIELD).effect("ABSORB_FAILURE")
                .maxCharges(2).applicableChallengeScope(ChallengeApplicability.ALL).usableInExams(true)
                .iconShape(3).iconVariant("gold").aggregateOrderId(ORDER_ID).build();
    }

    @Test
    @DisplayName("The first TECHNICAL_FAILURE creates the record and schedules the first wait")
    void firstFailureSchedulesFirstWait() {
        OrderEntity order = order(OrderStatus.CONFIRMED, ItemType.LIFE);
        when(retryRepository.findById(ORDER_ID)).thenReturn(Optional.empty());

        assertThat(service.scheduleResend(order, CreditRetryKind.LIFE)).isTrue();

        ArgumentCaptor<OrderCreditRetryEntity> saved = ArgumentCaptor.forClass(OrderCreditRetryEntity.class);
        verify(retryRepository).save(saved.capture());
        assertThat(saved.getValue().getNextResendAt()).isEqualTo(LOCAL_NOW.plusMinutes(1));
        assertThat(saved.getValue().getKind()).isEqualTo(CreditRetryKind.LIFE);
        assertThat(registry.counter(CreditRetryMetrics.SCHEDULED_METRIC, "kind", "LIFE").count()).isEqualTo(1);
    }

    @Test
    @DisplayName("After the last item resend, scheduleResend reports the resends exhausted")
    void reportsExhausted() {
        OrderEntity order = order(OrderStatus.ITEM_PROVISION_REQUESTED, ItemType.SHIELD);
        OrderCreditRetryEntity retry = OrderCreditRetryEntity.start(order, CreditRetryKind.ITEM, LOCAL_NOW);
        retry.markResent(LOCAL_NOW);
        retry.markResent(LOCAL_NOW);
        when(retryRepository.findById(ORDER_ID)).thenReturn(Optional.of(retry));

        assertThat(service.scheduleResend(order, CreditRetryKind.ITEM)).isFalse();

        verify(retryRepository, never()).save(any());
        assertThat(registry.counter(CreditRetryMetrics.EXHAUSTED_METRIC, "kind", "ITEM").count()).isEqualTo(1);
    }

    @Test
    @DisplayName("A due item resend copies the original payload into a new envelope")
    void resendsOriginalItemPayloadWithNewEventId() throws Exception {
        OrderEntity order = order(OrderStatus.ITEM_PROVISION_REQUESTED, ItemType.SHIELD);
        OrderCreditRetryEntity retry = dueRetry(order, CreditRetryKind.ITEM);
        OutboxEventEntity original = outboxRow("ITEM_CONFIRMED", itemPayload(), NOW.minusSeconds(200));
        OutboxEventEntity laterResend = outboxRow("ITEM_CONFIRMED",
                itemPayload().toBuilder().itemName("Otro").build(), NOW.minusSeconds(10));
        when(retryRepository.findByNextResendAtLessThanEqualOrderByNextResendAtAscOrderIdAsc(eq(LOCAL_NOW), any()))
                .thenReturn(List.of(retry));
        when(retryRepository.findById(ORDER_ID)).thenReturn(Optional.of(retry));
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        when(outboxEventRepository.findByAggregateTypeAndAggregateIdAndEventType(
                OutboxEventEntity.AGGREGATE_ORDER, ORDER_ID, "ITEM_CONFIRMED"))
                .thenReturn(List.of(laterResend, original));

        service.resendDue();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<EventEnvelope<?>> sent = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(orderEventPublisher).publishForOrder(eq("market.events"), eq(TestOrganizations.ORG_A),
                sent.capture());
        assertThat(sent.getValue().eventId()).isNotEqualTo(original.getId());
        assertThat(sent.getValue().eventType()).isEqualTo("ITEM_CONFIRMED");
        assertThat((Object) JSON.valueToTree(sent.getValue().payload()))
                .isEqualTo(JSON.readTree(original.getPayload()).get("payload"));
        assertThat(((ItemConfirmedPayloadDto) sent.getValue().payload()).aggregateOrderId()).isEqualTo(ORDER_ID);
        assertThat(retry.getResends()).isEqualTo(1);
        assertThat(retry.getNextResendAt()).isNull();
        assertThat(registry.counter(CreditRetryMetrics.RESENT_METRIC, "kind", "ITEM").count()).isEqualTo(1);
    }

    @Test
    @DisplayName("A due life resend copies the original LIFE_PURCHASE_CONFIRMED")
    void resendsOriginalLifePayload() throws Exception {
        OrderEntity order = order(OrderStatus.CONFIRMED, ItemType.LIFE);
        OrderCreditRetryEntity retry = dueRetry(order, CreditRetryKind.LIFE);
        OutboxEventEntity original = outboxRow("LIFE_PURCHASE_CONFIRMED", new LifePurchaseConfirmedPayloadDto(
                "usr-student-001", "COURSE_PROG4_2026", ORDER_REF, 2, ORDER_ID), NOW.minusSeconds(100));
        when(retryRepository.findByNextResendAtLessThanEqualOrderByNextResendAtAscOrderIdAsc(eq(LOCAL_NOW), any()))
                .thenReturn(List.of(retry));
        when(retryRepository.findById(ORDER_ID)).thenReturn(Optional.of(retry));
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        when(outboxEventRepository.findByAggregateTypeAndAggregateIdAndEventType(
                OutboxEventEntity.AGGREGATE_ORDER, ORDER_ID, "LIFE_PURCHASE_CONFIRMED"))
                .thenReturn(List.of(original));

        service.resendDue();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<EventEnvelope<?>> sent = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(orderEventPublisher).publishForOrder(eq("market.events"), eq(TestOrganizations.ORG_A),
                sent.capture());
        assertThat(sent.getValue().eventId()).isNotEqualTo(original.getId());
        assertThat((Object) JSON.valueToTree(sent.getValue().payload()))
                .isEqualTo(JSON.readTree(original.getPayload()).get("payload"));
        assertThat(retry.getResends()).isEqualTo(1);
    }

    @Test
    @DisplayName("An item order past its confirmation deadline is left to the deadline job")
    void dropsItemResendPastDeadline() {
        OrderEntity order = order(OrderStatus.ITEM_PROVISION_REQUESTED, ItemType.SHIELD);
        OrderCreditRetryEntity retry = dueRetry(order, CreditRetryKind.ITEM);
        when(retryRepository.findByNextResendAtLessThanEqualOrderByNextResendAtAscOrderIdAsc(eq(LOCAL_NOW), any()))
                .thenReturn(List.of(retry));
        when(retryRepository.findById(ORDER_ID)).thenReturn(Optional.of(retry));
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        when(deadlinePolicy.isPastConfirmationDeadline(order)).thenReturn(true);

        service.resendDue();

        verify(orderEventPublisher, never()).publishForOrder(anyString(), any(), any());
        assertThat(retry.getNextResendAt()).isNull();
        assertThat(retry.getResends()).isZero();
    }

    @Test
    @DisplayName("An order that no longer waits for the credit drops the resend")
    void dropsResendOfCancelledOrder() {
        OrderEntity order = order(OrderStatus.CANCELLED, ItemType.SHIELD);
        OrderCreditRetryEntity retry = dueRetry(order, CreditRetryKind.ITEM);
        when(retryRepository.findByNextResendAtLessThanEqualOrderByNextResendAtAscOrderIdAsc(eq(LOCAL_NOW), any()))
                .thenReturn(List.of(retry));
        when(retryRepository.findById(ORDER_ID)).thenReturn(Optional.of(retry));
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));

        service.resendDue();

        verify(orderEventPublisher, never()).publishForOrder(anyString(), any(), any());
        assertThat(retry.getNextResendAt()).isNull();
    }

    @Test
    @DisplayName("Without the original LIFE_PURCHASE_CONFIRMED the order is marked charged but not credited")
    void marksLifeOrderWithoutOriginalCommand() {
        OrderEntity order = order(OrderStatus.CONFIRMED, ItemType.LIFE);
        OrderCreditRetryEntity retry = dueRetry(order, CreditRetryKind.LIFE);
        when(retryRepository.findByNextResendAtLessThanEqualOrderByNextResendAtAscOrderIdAsc(eq(LOCAL_NOW), any()))
                .thenReturn(List.of(retry));
        when(retryRepository.findById(ORDER_ID)).thenReturn(Optional.of(retry));
        when(orderRepository.findByIdAndDeletedFalse(ORDER_ID)).thenReturn(Optional.of(order));
        when(outboxEventRepository.findByAggregateTypeAndAggregateIdAndEventType(
                OutboxEventEntity.AGGREGATE_ORDER, ORDER_ID, "LIFE_PURCHASE_CONFIRMED")).thenReturn(List.of());

        service.resendDue();

        verify(orderEventPublisher, never()).publishForOrder(anyString(), any(), any());
        assertThat(order.getSettlementMark()).isEqualTo(OrderSettlementMark.SETTLED_UNCREDITED);
        assertThat(order.getUncreditedReason()).isEqualTo(LifeCreditRejectionReason.TECHNICAL_FAILURE);
        verify(lifePurchaseMetrics).recordUncredited(LifeCreditRejectionReason.TECHNICAL_FAILURE);
        assertThat(registry.counter(CreditRetryMetrics.EXHAUSTED_METRIC, "kind", "LIFE").count()).isEqualTo(1);
        assertThat(retry.getNextResendAt()).isNull();
    }

    @Test
    @DisplayName("A resend not yet due is skipped")
    void skipsResendNotDue() {
        OrderEntity order = order(OrderStatus.CONFIRMED, ItemType.LIFE);
        OrderCreditRetryEntity retry = OrderCreditRetryEntity.start(order, CreditRetryKind.LIFE, LOCAL_NOW);
        retry.scheduleNext(new CreditRetryProperties().getLifeDelays(), LOCAL_NOW);
        when(retryRepository.findByNextResendAtLessThanEqualOrderByNextResendAtAscOrderIdAsc(eq(LOCAL_NOW), any()))
                .thenReturn(List.of(retry));
        when(retryRepository.findById(ORDER_ID)).thenReturn(Optional.of(retry));

        service.resendDue();

        verify(orderRepository, never()).findByIdAndDeletedFalse(any());
        verify(orderEventPublisher, never()).publishForOrder(anyString(), any(), any());
    }
}
