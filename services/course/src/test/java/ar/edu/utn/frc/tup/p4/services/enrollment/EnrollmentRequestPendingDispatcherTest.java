package ar.edu.utn.frc.tup.p4.services.enrollment;

import ar.edu.utn.frc.tup.p4.configs.KafkaIntegrationProperties;
import ar.edu.utn.frc.tup.p4.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.events.NotificationEventPayloads.EnrollmentRequestPending;
import ar.edu.utn.frc.tup.p4.services.outbox.OutboxEventPublisher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Verifies the ENROLLMENT_REQUEST_PENDING shape proposed to Notifications. */
@ExtendWith(MockitoExtension.class)
class EnrollmentRequestPendingDispatcherTest {

    /** Infrastructure adapter receiving the built envelope. */
    @Mock
    private OutboxEventPublisher kafkaEventPublisher;

    private EnrollmentRequestPendingDispatcher dispatcher;

    @BeforeEach
    void setUp() {
        KafkaIntegrationProperties properties = new KafkaIntegrationProperties();
        properties.setRetryAttempts(3);
        properties.setRetryBackoffMs(0);
        dispatcher = new EnrollmentRequestPendingDispatcher(
                kafkaEventPublisher, properties);
    }

    private EnrollmentRequestPending payload(UUID recipientId) {
        return new EnrollmentRequestPending(recipientId, UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), "Un alumno solicitó ingresar a tu curso.");
    }

    private void acceptAnySend() {
        when(kafkaEventPublisher.publishTo(any(String.class), any(String.class), any(EventEnvelope.class)))
                .thenReturn(CompletableFuture.completedFuture(null));
    }

    @Test
    void buildsTheEnvelopeWithTheProposedTypeVersionAndProducer() {
        acceptAnySend();

        dispatcher.dispatch(payload(UUID.randomUUID()));

        ArgumentCaptor<EventEnvelope<?>> captor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(kafkaEventPublisher).publishTo(
                eq("notifications.events"), any(String.class), captor.capture());
        EventEnvelope<?> event = captor.getValue();
        assertEquals("ENROLLMENT_REQUEST_PENDING", event.eventType());
        assertEquals(1, event.eventVersion());
        assertEquals("tema-02-cursos-matricula", event.producer());
    }

    @Test
    void keysTheMessageByRecipientAndCarriesThePayloadUntouched() {
        acceptAnySend();
        UUID professorId = UUID.randomUUID();
        EnrollmentRequestPending payload = payload(professorId);

        dispatcher.dispatch(payload);

        ArgumentCaptor<EventEnvelope<?>> captor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(kafkaEventPublisher).publishTo(
                eq("notifications.events"), eq(professorId.toString()), captor.capture());
        assertEquals(payload, captor.getValue().payload());
    }

    @Test
    void doesNotPropagateABrokerFailureToTheCaller() {
        when(kafkaEventPublisher.publishTo(any(String.class), any(String.class), any(EventEnvelope.class)))
                .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("broker caido")));

        assertDoesNotThrow(() -> dispatcher.dispatch(payload(UUID.randomUUID())));
        verify(kafkaEventPublisher, times(1)).publishTo(
                any(String.class), any(String.class), any(EventEnvelope.class));
    }
}
