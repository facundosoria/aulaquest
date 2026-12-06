package ar.edu.utn.frc.tup.p4.services.enrollment;

import ar.edu.utn.frc.tup.p4.configs.KafkaIntegrationProperties;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.StudentUnenrolled;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Verifies the audited STUDENT_UNENROLLED Kafka contract. */
@ExtendWith(MockitoExtension.class)
class StudentUnenrolledDispatcherTest {

    @Mock
    private OutboxEventPublisher kafkaEventPublisher;

    private StudentUnenrolledDispatcher dispatcher;

    @BeforeEach
    void setUp() {
        KafkaIntegrationProperties properties = new KafkaIntegrationProperties();
        properties.setRetryBackoffMs(0);
        dispatcher = new StudentUnenrolledDispatcher(
                kafkaEventPublisher);
    }

    @Test
    void publishesTheUnenrollmentWithItsEnrollmentKey() {
        UUID enrollmentId = UUID.randomUUID();
        StudentUnenrolled payload = new StudentUnenrolled(
                enrollmentId, UUID.randomUUID(), UUID.randomUUID(), "Abandono",
                UUID.randomUUID(), Instant.parse("2026-10-08T12:00:00Z"));
        when(kafkaEventPublisher.publish(any(String.class), any(EventEnvelope.class)))
                .thenReturn(CompletableFuture.completedFuture(null));

        dispatcher.dispatch(payload);

        ArgumentCaptor<EventEnvelope<?>> eventCaptor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(kafkaEventPublisher).publish(eq(enrollmentId.toString()), eventCaptor.capture());
        EventEnvelope<?> event = eventCaptor.getValue();
        assertEquals("STUDENT_UNENROLLED", event.eventType());
        assertEquals(1, event.eventVersion());
        assertEquals("tema-02-cursos-matricula", event.producer());
        assertEquals(payload, event.payload());
    }
}
