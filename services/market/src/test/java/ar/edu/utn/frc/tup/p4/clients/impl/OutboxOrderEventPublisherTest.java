package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.events.PurchaseConfirmedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;

/**
 * Unit test for {@link OutboxOrderEventPublisher} (US-138 T07, design KD15;
 * order-events spec: "OrderEventPublisher port and mock implementation").
 * Delegates to {@link OutboxWriter}; rejects a payload that does not
 * implement {@code OrderScopedPayload}.
 */
@ExtendWith(MockitoExtension.class)
class OutboxOrderEventPublisherTest {

    private static final String TOPIC = "market.events";
    private static final Long ORDER_ID = 42L;

    @Mock
    private OutboxWriter outboxWriter;

    private OutboxOrderEventPublisher publisher;

    @BeforeEach
    void setUp() {
        publisher = new OutboxOrderEventPublisher(outboxWriter);
    }

    private EventEnvelope<PurchaseConfirmedPayloadDto> buildEnvelope() {
        PurchaseConfirmedPayloadDto payload = new PurchaseConfirmedPayloadDto(
                "6f1c2e8a-9b3d-4a57-8e21-0c4d5f6a7b8c", "usr-student-001", "COURSE_PROG4_2026", "7",
                "Escudo anti-error", ItemType.SHIELD, 1, 350, "hld-mock-42", Instant.now(), ORDER_ID);
        return EventEnvelope.of("PURCHASE_CONFIRMED", "market-service", payload);
    }

    @Test
    @DisplayName("publish: delegates to OutboxWriter, routing by the payload's orderId")
    void publish_shouldDelegateToOutboxWriter() {
        EventEnvelope<PurchaseConfirmedPayloadDto> envelope = buildEnvelope();

        publisher.publishForOrder(TOPIC, TestOrganizations.ORG_A, envelope);

        ArgumentCaptor<SagaRouting> routingCaptor = ArgumentCaptor.forClass(SagaRouting.class);
        verify(outboxWriter).append(eq(TOPIC), routingCaptor.capture(), eq(envelope));
        assertThat(routingCaptor.getValue().aggregateId()).isEqualTo(ORDER_ID);
    }

    @Test
    @DisplayName("publish: a payload that is not OrderScopedPayload throws IllegalArgumentException")
    void publish_shouldThrowIllegalArgumentException_whenPayloadIsNotOrderScoped() {
        EventEnvelope<String> envelope = EventEnvelope.of("SOMETHING", "market-service", "not-order-scoped");

        assertThatIllegalArgumentException().isThrownBy(() -> publisher.publishForOrder(TOPIC, TestOrganizations.ORG_A, envelope));
        verify(outboxWriter, org.mockito.Mockito.never()).append(any(), any(SagaRouting.class), any());
    }

    @Test
    @DisplayName("publish with a routing: writes the row with that routing, for an event of no order (US-9474 T03)")
    void publishWithRouting_shouldWriteThatRouting() {
        EventEnvelope<String> envelope = EventEnvelope.of("ITEM_CONFIRMED", "market-service", "goal-item");
        SagaRouting routing = SagaRouting.goalItem(9L, "usr-student-001", TestOrganizations.ORG_A);

        publisher.publish(TOPIC, routing, envelope);

        verify(outboxWriter).append(TOPIC, routing, envelope);
    }

    @Test
    @DisplayName("publish with a routing: a null routing throws NullPointerException")
    void publishWithRouting_shouldRejectNullRouting() {
        EventEnvelope<String> envelope = EventEnvelope.of("ITEM_CONFIRMED", "market-service", "goal-item");

        assertThatNullPointerException().isThrownBy(() -> publisher.publish(TOPIC, null, envelope));
    }
}
