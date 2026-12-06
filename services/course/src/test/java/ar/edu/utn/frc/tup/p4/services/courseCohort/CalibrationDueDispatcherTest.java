package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.configs.KafkaIntegrationProperties;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CourseCohortCalibrationDue;
import ar.edu.utn.frc.tup.p4.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.services.outbox.OutboxEventPublisher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Verifies the COURSE_COHORT_CALIBRATION_DUE Kafka contract; the wire is pinned in KafkaEventPublisherTest. */
@ExtendWith(MockitoExtension.class)
class CalibrationDueDispatcherTest {

    @Mock
    private OutboxEventPublisher kafkaEventPublisher;

    private CalibrationDueDispatcher dispatcher;

    @BeforeEach
    void setUp() {
        dispatcher = new CalibrationDueDispatcher(kafkaEventPublisher);
    }

    @Test
    void publishesTheSnapshotWithTheCohortKey() {
        UUID cohortId = UUID.randomUUID();
        CourseCohortCalibrationDue payload = new CourseCohortCalibrationDue(
                cohortId, UUID.randomUUID(), LocalDate.of(2026, 3, 15), true, Instant.now(), true, "UTC", List.of(UUID.randomUUID()),
                UUID.randomUUID(), Instant.parse("2026-10-10T12:00:00Z"));
        when(kafkaEventPublisher.publish(any(String.class), any(EventEnvelope.class)))
                .thenReturn(CompletableFuture.completedFuture(null));

        dispatcher.dispatch(payload);

        ArgumentCaptor<EventEnvelope<?>> eventCaptor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(kafkaEventPublisher).publish(eq(cohortId.toString()), eventCaptor.capture());
        EventEnvelope<?> event = eventCaptor.getValue();
        assertEquals("COURSE_COHORT_CALIBRATION_DUE", event.eventType());
        assertEquals(1, event.eventVersion());
        assertEquals("tema-02-cursos-matricula", event.producer());
        assertEquals(payload, event.payload());
    }
}
