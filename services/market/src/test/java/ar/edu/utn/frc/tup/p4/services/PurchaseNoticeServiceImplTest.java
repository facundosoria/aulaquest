package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.clients.OrderEventPublisher;
import ar.edu.utn.frc.tup.p4.configs.MessagingProperties;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.events.PurchaseConfirmedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.PurchaseFailedPayloadDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderRejectionReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.models.enums.PurchaseFailureReason;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.services.impl.PurchaseNoticeServiceImpl;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link PurchaseNoticeServiceImpl} (US-1051 T02): each
 * notice is written on {@code market.events} with the contract payload,
 * the offer is read only for orders without the snapshot, and a missing
 * offer or a delivered-but-unpaid order writes nothing.
 */
@ExtendWith({MockitoExtension.class, OutputCaptureExtension.class})
class PurchaseNoticeServiceImplTest {

    private static final Instant NOW = Instant.parse("2026-10-10T15:30:00Z");
    private static final Long ORDER_ID = 42L;
    private static final Long OFFER_ID = 7L;
    private static final UUID ORDER_REF = UUID.fromString("6f1c2e8a-9b3d-4a57-8e21-0c4d5f6a7b8c");
    private static final String STUDENT_ID = "3fa85f64-5717-4562-b3fc-2c963f66afa6";
    private static final String COURSE_ID = "COURSE_PROG4_2026";

    @Mock
    private OrderEventPublisher orderEventPublisher;

    @Mock
    private CourseCatalogOfferRepository offerRepository;

    private PurchaseNoticeServiceImpl noticeService;

    @BeforeEach
    void setUp() {
        noticeService = new PurchaseNoticeServiceImpl(orderEventPublisher, new MessagingProperties(),
                offerRepository, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static OrderEntity orderAt(OrderStatus status) {
        return OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(ORDER_ID)
                .orderRef(ORDER_REF)
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID)
                .offerId(OFFER_ID)
                .itemType(ItemType.SHIELD)
                .offerName("Escudo anti-error")
                .quantity(1)
                .appliedPrice(new BigDecimal("120.00"))
                .holdId("hld-77")
                .status(status)
                .build();
    }

    private static OrderEntity legacyOrderAt(OrderStatus status) {
        OrderEntity order = orderAt(status);
        order.setItemType(null);
        order.setOfferName(null);
        order.setQuantity(null);
        return order;
    }

    private EventEnvelope<?> capturePublished() {
        ArgumentCaptor<EventEnvelope<?>> captor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(orderEventPublisher).publishForOrder(eq("market.events"), any(), captor.capture());
        return captor.getValue();
    }

    @Test
    @DisplayName("noticeConfirmed: writes PURCHASE_CONFIRMED with the contract payload from the order snapshot")
    void noticeConfirmed_shouldWriteContractPayload_fromSnapshot() {
        OrderEntity order = orderAt(OrderStatus.CONFIRMED);

        noticeService.noticeConfirmed(order);

        EventEnvelope<?> envelope = capturePublished();
        assertThat(envelope.eventType()).isEqualTo("PURCHASE_CONFIRMED");
        assertThat(envelope.eventVersion()).isEqualTo(1);
        assertThat(envelope.producer()).isEqualTo("market-service");
        assertThat(envelope.payload()).isEqualTo(new PurchaseConfirmedPayloadDto(ORDER_REF.toString(), STUDENT_ID,
                COURSE_ID, "7", "Escudo anti-error", ItemType.SHIELD, 1, 120, "hld-77", NOW, ORDER_ID));
        assertThat(envelope.timestamp()).isEqualTo(NOW);
        verifyNoInteractions(offerRepository);
    }

    @Test
    @DisplayName("noticeConfirmed: writes on the configured order events topic")
    void noticeConfirmed_shouldUseConfiguredOrderEventsTopic() {
        MessagingProperties properties = new MessagingProperties();
        properties.getTopics().setOrderEvents("custom.order.events");
        PurchaseNoticeServiceImpl configured = new PurchaseNoticeServiceImpl(orderEventPublisher, properties,
                offerRepository, Clock.fixed(NOW, ZoneOffset.UTC));

        configured.noticeConfirmed(orderAt(OrderStatus.CONFIRMED));

        verify(orderEventPublisher).publishForOrder(eq("custom.order.events"), any(), any(EventEnvelope.class));
    }

    @Test
    @DisplayName("noticeConfirmed: a legacy order without orderRef sends its numeric id as orderId")
    void noticeConfirmed_shouldUseNumericId_whenOrderRefIsNull() {
        OrderEntity order = orderAt(OrderStatus.CONFIRMED);
        order.setOrderRef(null);

        noticeService.noticeConfirmed(order);

        PurchaseConfirmedPayloadDto payload = (PurchaseConfirmedPayloadDto) capturePublished().payload();
        assertThat(payload.orderId()).isEqualTo("42");
    }

    @Test
    @DisplayName("noticeConfirmed: an order without the snapshot reads name, type and lives from the offer")
    void noticeConfirmed_shouldReadOffer_whenSnapshotIsMissing() {
        OrderEntity order = legacyOrderAt(OrderStatus.CONFIRMED);
        when(offerRepository.findById(OFFER_ID)).thenReturn(Optional.of(CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(OFFER_ID).itemType(ItemType.LIFE).customName("Pack de vidas").livesGranted(3).build()));

        noticeService.noticeConfirmed(order);

        PurchaseConfirmedPayloadDto payload = (PurchaseConfirmedPayloadDto) capturePublished().payload();
        assertThat(payload.offerName()).isEqualTo("Pack de vidas");
        assertThat(payload.itemType()).isEqualTo(ItemType.LIFE);
        assertThat(payload.quantity()).isEqualTo(3);
    }

    @Test
    @DisplayName("noticeConfirmed: an order without the snapshot whose offer is gone writes nothing and logs ERROR")
    void noticeConfirmed_shouldWriteNothing_whenSnapshotAndOfferAreMissing(CapturedOutput output) {
        OrderEntity order = legacyOrderAt(OrderStatus.CONFIRMED);
        when(offerRepository.findById(OFFER_ID)).thenReturn(Optional.empty());

        noticeService.noticeConfirmed(order);

        verify(orderEventPublisher, never()).publishForOrder(anyString(), any(), any());
        assertThat(output.getAll()).contains("ERROR", "Skipping PURCHASE_CONFIRMED notice for orderId=42");
    }

    @Test
    @DisplayName("noticeFailed: writes PURCHASE_FAILED with the normalized reason and no price")
    void noticeFailed_shouldWriteContractPayload_withNormalizedReason() {
        OrderEntity order = OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(ORDER_ID).orderRef(ORDER_REF).courseId(COURSE_ID).studentId(STUDENT_ID).offerId(OFFER_ID)
                .itemType(ItemType.SHIELD).offerName("Escudo anti-error").quantity(1)
                .appliedPrice(new BigDecimal("120.00"))
                .status(OrderStatus.REJECTED).rejectionReason(OrderRejectionReason.ACCOUNT_INACTIVE)
                .build();

        noticeService.noticeFailed(order);

        EventEnvelope<?> envelope = capturePublished();
        assertThat(envelope.eventType()).isEqualTo("PURCHASE_FAILED");
        assertThat(envelope.producer()).isEqualTo("market-service");
        assertThat(envelope.payload()).isEqualTo(new PurchaseFailedPayloadDto(ORDER_REF.toString(), STUDENT_ID,
                COURSE_ID, "7", "Escudo anti-error", ItemType.SHIELD, 1,
                PurchaseFailureReason.ACCOUNT_UNAVAILABLE, NOW, ORDER_ID));
    }

    @Test
    @DisplayName("noticeFailed: an expired order writes RESERVATION_EXPIRED")
    void noticeFailed_shouldWriteReservationExpired_whenOrderExpired() {
        noticeService.noticeFailed(orderAt(OrderStatus.EXPIRED));

        PurchaseFailedPayloadDto payload = (PurchaseFailedPayloadDto) capturePublished().payload();
        assertThat(payload.reason()).isEqualTo(PurchaseFailureReason.RESERVATION_EXPIRED);
    }

    @Test
    @DisplayName("noticeFailed: a delivered item left unpaid (HOLD_NOT_SETTLED) writes nothing (Q-019)")
    void noticeFailed_shouldWriteNothing_whenHoldNotSettled() {
        OrderEntity order = OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(ORDER_ID).offerId(OFFER_ID).status(OrderStatus.CANCELLED)
                .cancellationReason(OrderCancellationReason.HOLD_NOT_SETTLED)
                .build();

        noticeService.noticeFailed(order);

        verifyNoInteractions(orderEventPublisher, offerRepository);
    }

    @ParameterizedTest
    @EnumSource(value = OrderStatus.class, names = "CONFIRMED", mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("noticeConfirmed (T03): an order not at CONFIRMED writes nothing and logs WARN")
    void noticeConfirmed_shouldWriteNothing_whenOrderIsNotConfirmed(OrderStatus status, CapturedOutput output) {
        noticeService.noticeConfirmed(orderAt(status));

        verifyNoInteractions(orderEventPublisher, offerRepository);
        assertThat(output.getAll()).contains("WARN", "Rejecting PURCHASE_CONFIRMED notice for orderId=42");
    }

    @ParameterizedTest
    @EnumSource(value = OrderStatus.class, names = {"CREATED", "HOLD_REQUESTED", "HOLD_GRANTED",
        "ITEM_PROVISION_REQUESTED", "ITEM_PROVISIONED", "CONFIRMED", "PROCESSING"})
    @DisplayName("noticeFailed (T03): an order not at a failure final state writes nothing and logs WARN")
    void noticeFailed_shouldWriteNothing_whenOrderIsNotAtFailureState(OrderStatus status, CapturedOutput output) {
        noticeService.noticeFailed(orderAt(status));

        verifyNoInteractions(orderEventPublisher, offerRepository);
        assertThat(output.getAll()).contains("WARN", "Rejecting PURCHASE_FAILED notice for orderId=42");
    }

    @Test
    @DisplayName("noticeFailed: an order without the snapshot whose offer is gone writes nothing")
    void noticeFailed_shouldWriteNothing_whenSnapshotAndOfferAreMissing(CapturedOutput output) {
        OrderEntity order = legacyOrderAt(OrderStatus.EXPIRED);
        when(offerRepository.findById(OFFER_ID)).thenReturn(Optional.empty());

        noticeService.noticeFailed(order);

        verify(orderEventPublisher, never()).publishForOrder(anyString(), any(), any());
        assertThat(output.getAll()).contains("Skipping PURCHASE_FAILED notice for orderId=42");
    }

    @Test
    @DisplayName("noticeFailed: the envelope timestamp is the same instant as failedAt")
    void noticeFailed_shouldStampEnvelopeWithFailedAt() {
        noticeService.noticeFailed(orderAt(OrderStatus.EXPIRED));

        EventEnvelope<?> envelope = capturePublished();
        assertThat(envelope.timestamp()).isEqualTo(NOW);
        assertThat(((PurchaseFailedPayloadDto) envelope.payload()).failedAt()).isEqualTo(NOW);
    }

    @Test
    @DisplayName("noticeConfirmed: an applied price with a fractional part writes nothing and logs ERROR, "
            + "instead of truncating it")
    void noticeConfirmed_shouldWriteNothing_whenAppliedPriceIsNotWholeCoins(CapturedOutput output) {
        OrderEntity order = orderAt(OrderStatus.CONFIRMED);
        order.setAppliedPrice(new BigDecimal("10.50"));

        noticeService.noticeConfirmed(order);

        verify(orderEventPublisher, never()).publishForOrder(anyString(), any(), any());
        assertThat(output.getAll()).contains("ERROR", "applied price 10.50 is not a whole number of coins");
    }

    @Test
    @DisplayName("noticeConfirmed: a life order whose quantity is not positive writes nothing and logs ERROR, "
            + "like the skipped life credit")
    void noticeConfirmed_shouldWriteNothing_whenLifeQuantityIsInvalid(CapturedOutput output) {
        OrderEntity order = orderAt(OrderStatus.CONFIRMED);
        order.setItemType(ItemType.LIFE);
        order.setQuantity(0);

        noticeService.noticeConfirmed(order);

        verify(orderEventPublisher, never()).publishForOrder(anyString(), any(), any());
        assertThat(output.getAll()).contains("ERROR", "invalid quantity 0 for a LIFE offer");
    }

    @Test
    @DisplayName("noticeFailed: an order without the snapshot whose life offer has no livesGranted writes nothing")
    void noticeFailed_shouldWriteNothing_whenOfferLivesAreMissing(CapturedOutput output) {
        OrderEntity order = legacyOrderAt(OrderStatus.EXPIRED);
        when(offerRepository.findById(OFFER_ID)).thenReturn(Optional.of(CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(OFFER_ID).itemType(ItemType.LIFE).customName("Pack de vidas").build()));

        noticeService.noticeFailed(order);

        verify(orderEventPublisher, never()).publishForOrder(anyString(), any(), any());
        assertThat(output.getAll()).contains("invalid quantity null for a LIFE offer");
    }

    private static OrderEntity chestOrderAt(OrderStatus status) {
        OrderEntity order = orderAt(status);
        order.setOfferId(null);
        order.setOrderKind(ar.edu.utn.frc.tup.p4.models.enums.OrderKind.CHEST);
        order.setChestId(9L);
        order.setOfferName("Cofre de la semana");
        return order;
    }

    @Test
    @DisplayName("noticeConfirmed: a chest order carries a JSON null offer_id and the chest name (US-12004 T04)")
    void noticeConfirmed_shouldSendANullOfferId_forAChestOrder() throws Exception {
        noticeService.noticeConfirmed(chestOrderAt(OrderStatus.CONFIRMED));

        PurchaseConfirmedPayloadDto payload = (PurchaseConfirmedPayloadDto) capturePublished().payload();
        assertThat(payload.offerId()).isNull();
        assertThat(payload.offerName()).isEqualTo("Cofre de la semana");
        assertThat(payload.itemType()).isEqualTo(ItemType.SHIELD);
        String json = new com.fasterxml.jackson.databind.ObjectMapper()
                .registerModule(new com.fasterxml.jackson.datatype.jsr310.JavaTimeModule()).writeValueAsString(payload);
        assertThat(json).contains("\"offer_id\":null").doesNotContain("\"null\"");
        verifyNoInteractions(offerRepository);
    }

    @Test
    @DisplayName("noticeFailed: a chest order carries a null offer_id and the chest name (US-12004 T04)")
    void noticeFailed_shouldSendANullOfferId_forAChestOrder() {
        OrderEntity order = chestOrderAt(OrderStatus.ITEM_PROVISION_REQUESTED);
        order.cancel(ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason.ITEM_CREDIT_FAILED);

        noticeService.noticeFailed(order);

        PurchaseFailedPayloadDto payload = (PurchaseFailedPayloadDto) capturePublished().payload();
        assertThat(payload.offerId()).isNull();
        assertThat(payload.offerName()).isEqualTo("Cofre de la semana");
        verifyNoInteractions(offerRepository);
    }

    @Test
    @DisplayName("noticeConfirmed: a chest order that drew coins carries a null item_type and quantity 1 (DEC-034)")
    void noticeConfirmed_shouldSendANullItemType_forACoinsChestOrder() throws Exception {
        OrderEntity order = chestOrderAt(OrderStatus.CONFIRMED);
        order.setItemType(null);
        order.setQuantity(1);

        noticeService.noticeConfirmed(order);

        PurchaseConfirmedPayloadDto payload = (PurchaseConfirmedPayloadDto) capturePublished().payload();
        assertThat(payload.itemType()).isNull();
        assertThat(payload.quantity()).isEqualTo(1);
        assertThat(payload.offerName()).isEqualTo("Cofre de la semana");
        String json = new com.fasterxml.jackson.databind.ObjectMapper()
                .registerModule(new com.fasterxml.jackson.datatype.jsr310.JavaTimeModule()).writeValueAsString(payload);
        assertThat(json).contains("\"item_type\":null");
        verifyNoInteractions(offerRepository);
    }

    @Test
    @DisplayName("noticeFailed: a chest order that drew coins is noticed without reading any offer (DEC-034)")
    void noticeFailed_shouldNotReadAnOffer_forACoinsChestOrder() {
        OrderEntity order = chestOrderAt(OrderStatus.ITEM_PROVISIONED);
        order.setItemType(null);
        order.setQuantity(1);
        order.cancel(ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason.CONFIRMATION_DEADLINE_EXCEEDED);

        noticeService.noticeFailed(order);

        PurchaseFailedPayloadDto payload = (PurchaseFailedPayloadDto) capturePublished().payload();
        assertThat(payload.itemType()).isNull();
        assertThat(payload.quantity()).isEqualTo(1);
        verifyNoInteractions(offerRepository);
    }
}
