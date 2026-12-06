package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.configs.KafkaIntegrationProperties;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.ProfessorUnassigned;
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
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Verifies the PROFESSOR_UNASSIGNED Kafka contract published on withdrawal. */
@ExtendWith(MockitoExtension.class)
class ProfessorUnassignedDispatcherTest {

    @Mock
    private OutboxEventPublisher kafkaEventPublisher;

    private ProfessorUnassignedDispatcher dispatcher;

    private final ProfessorUnassigned payload = new ProfessorUnassigned(
            UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
            Instant.parse("2026-10-09T03:00:00Z"));

    @BeforeEach
    void setUp() {
        dispatcher = new ProfessorUnassignedDispatcher(kafkaEventPublisher);
    }

    @Test
    void publishesTheUnassignmentKeyedByCohort() {
        when(kafkaEventPublisher.publish(any(String.class), any(EventEnvelope.class)))
                .thenReturn(CompletableFuture.completedFuture(null));

        dispatcher.dispatch(payload);

        ArgumentCaptor<EventEnvelope<?>> eventCaptor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(kafkaEventPublisher).publish(eq(payload.courseCohortId().toString()), eventCaptor.capture());
        EventEnvelope<?> event = eventCaptor.getValue();
        assertEquals("PROFESSOR_UNASSIGNED", event.eventType());
        assertEquals(1, event.eventVersion());
        assertEquals("tema-02-cursos-matricula", event.producer());
        assertEquals(payload, event.payload());
    }

    @Test
    void aBrokerThatNeverAcceptsDoesNotUndoTheWithdrawal() {
        when(kafkaEventPublisher.publish(any(String.class), any(EventEnvelope.class)))
                .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("broker down")));

        assertDoesNotThrow(() -> dispatcher.dispatch(payload));

        verify(kafkaEventPublisher, atLeast(1)).publish(any(String.class), any(EventEnvelope.class));
    }
}
