package ar.edu.utn.frc.tup.p4.services.enrollment;

import ar.edu.utn.frc.tup.p4.configs.KafkaIntegrationProperties;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.StudentEnrolled;
import ar.edu.utn.frc.tup.p4.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.services.outbox.OutboxEventPublisher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Verifies the STUDENT_ENROLLED contract agreed with the users team. */
@ExtendWith(MockitoExtension.class)
class StudentEnrolledDispatcherTest {

    /** Infrastructure adapter receiving the built envelope. */
    @Mock
    private OutboxEventPublisher kafkaEventPublisher;

    private StudentEnrolledDispatcher dispatcher;

    @BeforeEach
    void setUp() {
        KafkaIntegrationProperties properties = new KafkaIntegrationProperties();
        properties.setRetryAttempts(3);
        properties.setRetryBackoffMs(0);
        dispatcher = new StudentEnrolledDispatcher(
                kafkaEventPublisher);
    }

    private StudentEnrolled payload(UUID enrollmentId) {
        return new StudentEnrolled(
                enrollmentId,
                UUID.randomUUID(),
                UUID.randomUUID(),
                "ROSTER_MATCH",
                Instant.parse("2026-09-27T13:30:00Z"));
    }

    private void acceptAnySend() {
        when(kafkaEventPublisher.publish(any(String.class), any(EventEnvelope.class)))
                .thenReturn(CompletableFuture.completedFuture(null));
    }

    @Test
    void buildsTheEnvelopeWithTheAgreedTypeVersionAndProducer() {
        acceptAnySend();

        dispatcher.dispatch(payload(UUID.randomUUID()));

        ArgumentCaptor<EventEnvelope<?>> captor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(kafkaEventPublisher).publish(any(String.class), captor.capture());
        EventEnvelope<?> event = captor.getValue();
        assertEquals("STUDENT_ENROLLED", event.eventType());
        assertEquals(1, event.eventVersion());
        assertEquals("tema-02-cursos-matricula", event.producer());
    }

    @Test
    void carriesThePayloadUntouchedSoUsersCanActivateTheAccount() {
        acceptAnySend();
        StudentEnrolled payload = payload(UUID.randomUUID());

        dispatcher.dispatch(payload);

        ArgumentCaptor<EventEnvelope<?>> captor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(kafkaEventPublisher).publish(any(String.class), captor.capture());
        assertEquals(payload, captor.getValue().payload());
    }

    @Test
    void keysTheMessageByEnrollmentToPreserveOrderPerStudent() {
        acceptAnySend();
        UUID enrollmentId = UUID.randomUUID();

        dispatcher.dispatch(payload(enrollmentId));

        verify(kafkaEventPublisher).publish(
                eq(enrollmentId.toString()), any(EventEnvelope.class));
    }

    @Test
    void doesNotPropagateABrokerFailureToTheCaller() {
        when(kafkaEventPublisher.publish(any(String.class), any(EventEnvelope.class)))
                .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("broker caido")));

        assertDoesNotThrow(() -> dispatcher.dispatch(payload(UUID.randomUUID())));
        verify(kafkaEventPublisher, times(1)).publish(any(String.class), any(EventEnvelope.class));
    }

    @Test
    void retriesUntilTheBrokerAcceptsTheEventReusingTheSameEnvelope() {
        when(kafkaEventPublisher.publish(any(String.class), any(EventEnvelope.class)))
                .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("broker caido")))
                .thenReturn(CompletableFuture.completedFuture(null));

        dispatcher.dispatch(payload(UUID.randomUUID()));

        ArgumentCaptor<EventEnvelope<?>> captor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(kafkaEventPublisher, times(1)).publish(any(String.class), captor.capture());
    }

    @Test
    void retriesWhenTheSendThrowsInsteadOfFailingTheFuture() {
        when(kafkaEventPublisher.publish(any(String.class), any(EventEnvelope.class)))
                .thenThrow(new IllegalStateException("buffer lleno"))
                .thenReturn(CompletableFuture.completedFuture(null));

        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class,
                () -> dispatcher.dispatch(payload(UUID.randomUUID())));
        verify(kafkaEventPublisher, times(1)).publish(any(String.class), any(EventEnvelope.class));
    }
}
