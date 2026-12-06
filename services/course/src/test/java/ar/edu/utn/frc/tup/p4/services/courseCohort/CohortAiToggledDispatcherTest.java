package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CourseCohortAiToggled;
import ar.edu.utn.frc.tup.p4.events.CourseEventTypes;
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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Verifies the COURSE_COHORT_AI_TOGGLED Kafka contract agreed with LLM (issue #274). */
@ExtendWith(MockitoExtension.class)
class CohortAiToggledDispatcherTest {

    @Mock
    private OutboxEventPublisher kafkaEventPublisher;

    private CohortAiToggledDispatcher dispatcher;

    private final UUID cohortId = UUID.randomUUID();
    private final Instant changedAt = Instant.parse("2026-11-01T12:00:00Z");

    @BeforeEach
    void setUp() {
        dispatcher = new CohortAiToggledDispatcher(kafkaEventPublisher);
    }

    @Test
    void publishesAiToggledEventKeyedByCohort() {
        when(kafkaEventPublisher.publish(any(String.class), any(EventEnvelope.class)))
                .thenReturn(CompletableFuture.completedFuture(null));

        CourseCohortAiToggled payload = new CourseCohortAiToggled(cohortId, true, changedAt);
        dispatcher.dispatch(payload);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<EventEnvelope<?>> eventCaptor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(kafkaEventPublisher).publish(eq(cohortId.toString()), eventCaptor.capture());

        EventEnvelope<?> event = eventCaptor.getValue();
        assertEquals(CourseEventTypes.COURSE_COHORT_AI_TOGGLED, event.eventType());
        assertEquals(1, event.eventVersion());
        assertEquals("tema-02-cursos-matricula", event.producer());
        assertEquals(changedAt, event.timestamp());
        assertEquals(payload, event.payload());
    }

    @Test
    void dispatchesWithCurrentTimestampWhenNull() {
        when(kafkaEventPublisher.publish(any(String.class), any(EventEnvelope.class)))
                .thenReturn(CompletableFuture.completedFuture(null));

        CourseCohortAiToggled payload = new CourseCohortAiToggled(cohortId, false, null);
        dispatcher.dispatch(payload);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<EventEnvelope<?>> eventCaptor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(kafkaEventPublisher).publish(eq(cohortId.toString()), eventCaptor.capture());

        EventEnvelope<?> event = eventCaptor.getValue();
        assertNotNull(event.timestamp());
        assertEquals(payload, event.payload());
    }

    @Test
    void nullPayloadIsIgnored() {
        dispatcher.dispatch(null);
        verify(kafkaEventPublisher, never()).publish(any(), any());
    }
}
