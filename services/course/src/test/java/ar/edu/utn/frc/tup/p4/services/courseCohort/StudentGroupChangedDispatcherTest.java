package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.configs.KafkaIntegrationProperties;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.StudentGroupChanged;
import ar.edu.utn.frc.tup.p4.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.services.outbox.OutboxEventPublisher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Verifies the STUDENT_GROUP_CHANGED Kafka contract. */
@ExtendWith(MockitoExtension.class)
class StudentGroupChangedDispatcherTest {

    @Mock
    private OutboxEventPublisher kafkaEventPublisher;

    private StudentGroupChangedDispatcher dispatcher;

    @BeforeEach
    void setUp() {
        dispatcher = new StudentGroupChangedDispatcher(kafkaEventPublisher);
    }

    @Test
    void publishesTheGroupChangeWithTheEnrollmentKey() {
        UUID enrollmentId = UUID.randomUUID();
        StudentGroupChanged payload = new StudentGroupChanged(
                enrollmentId, UUID.randomUUID(), UUID.randomUUID(), List.of(UUID.randomUUID()),
                UUID.randomUUID(), UUID.randomUUID(), Instant.parse("2026-10-08T12:00:00Z"));
        when(kafkaEventPublisher.publish(any(String.class), any(EventEnvelope.class)))
                .thenReturn(CompletableFuture.completedFuture(null));

        dispatcher.dispatch(payload);

        ArgumentCaptor<EventEnvelope<?>> eventCaptor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(kafkaEventPublisher).publish(eq(enrollmentId.toString()), eventCaptor.capture());
        EventEnvelope<?> event = eventCaptor.getValue();
        assertEquals("STUDENT_GROUP_CHANGED", event.eventType());
        assertEquals(1, event.eventVersion());
        assertEquals("tema-02-cursos-matricula", event.producer());
        assertEquals(payload, event.payload());
    }
}
