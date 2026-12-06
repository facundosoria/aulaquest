package ar.edu.utn.frc.tup.p4.services.invitation;

import ar.edu.utn.frc.tup.p4.configs.KafkaIntegrationProperties;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CohortInvitationsRequested;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.InvitationEntry;
import ar.edu.utn.frc.tup.p4.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.events.NotificationEventPayloads.EmailCohortInvitationAlert;
import ar.edu.utn.frc.tup.p4.services.outbox.OutboxEventPublisher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The envelopes the invitation dispatchers put on the wire. */
@ExtendWith(MockitoExtension.class)
class InvitationDispatchersTest {

    @Mock
    private OutboxEventPublisher kafkaEventPublisher;

    private KafkaIntegrationProperties properties;

    private CohortInvitationsDispatcher invitations;

    private InvitationAlertDispatcher alerts;

    @BeforeEach
    void setUp() {
        properties = new KafkaIntegrationProperties();
        properties.setRetryAttempts(3);
        properties.setRetryBackoffMs(0);
        invitations = new CohortInvitationsDispatcher(kafkaEventPublisher);
        alerts = new InvitationAlertDispatcher(kafkaEventPublisher, properties);
    }

    private CohortInvitationsRequested request(UUID batchId, UUID cohortId) {
        return new CohortInvitationsRequested(batchId, cohortId, "Programacion IV", 259200L, false,
                List.of(new InvitationEntry(UUID.randomUUID(), "usuario25@example.com")));
    }

    private InvitationAlert alert(UUID professorId) {
        return new InvitationAlert(professorId, new EmailCohortInvitationAlert("usuario157@example.com",
                Map.of("materia", "Programacion IV", "cantidad", "3", "enlace_panel", "https://front/x"),
                "cohort"));
    }

    private void acceptAnySend() {
        when(kafkaEventPublisher.publish(any(String.class), any(EventEnvelope.class)))
                .thenReturn(CompletableFuture.completedFuture(null));
    }

    // --- E1 ----------------------------------------------------------------

    @Test
    void theInvitationsEnvelopeCarriesTheAgreedTypeVersionProducerAndKey() {
        acceptAnySend();
        UUID cohortId = UUID.randomUUID();
        CohortInvitationsRequested request = request(UUID.randomUUID(), cohortId);

        invitations.dispatch(request);

        ArgumentCaptor<EventEnvelope<?>> captor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(kafkaEventPublisher).publish(eq(cohortId.toString()), captor.capture());
        EventEnvelope<?> event = captor.getValue();
        assertEquals("COHORT_INVITATIONS_REQUESTED", event.eventType());
        assertEquals(1, event.eventVersion());
        assertEquals("tema-02-cursos-matricula", event.producer());
        assertEquals(request, event.payload());
    }

    @Test
    void publishingTheSameBatchTwiceIsTheSameEventForTheUsersService() {
        acceptAnySend();
        UUID batchId = UUID.randomUUID();
        UUID cohortId = UUID.randomUUID();

        invitations.dispatch(request(batchId, cohortId));
        invitations.dispatch(request(batchId, cohortId));

        ArgumentCaptor<EventEnvelope<?>> captor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(kafkaEventPublisher, times(2)).publish(any(String.class), captor.capture());
        assertEquals(captor.getAllValues().get(0).eventId(), captor.getAllValues().get(1).eventId());
        assertEquals(InvitationRequests.eventId(batchId), captor.getAllValues().get(0).eventId());
    }

    @Test
    void differentBatchesGetDifferentEventIds() {
        assertNotEquals(InvitationRequests.eventId(UUID.randomUUID()), InvitationRequests.eventId(UUID.randomUUID()));
    }

    @Test
    void aBrokerFailureIsRetriedWithTheSameEnvelopeAndNeverReachesTheCaller() {
        when(kafkaEventPublisher.publish(any(String.class), any(EventEnvelope.class)))
                .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("broker caido")));

        assertDoesNotThrow(() -> invitations.dispatch(request(UUID.randomUUID(), UUID.randomUUID())));

        ArgumentCaptor<EventEnvelope<?>> captor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(kafkaEventPublisher, times(1)).publish(any(String.class), captor.capture());
        assertEquals(1, captor.getAllValues().stream().map(EventEnvelope::eventId).distinct().count());
    }

    // --- E6 ----------------------------------------------------------------

    @Test
    void theAlertGoesToTheNotificationsTopicKeyedByTheProfessor() {
        UUID professorId = UUID.randomUUID();
        when(kafkaEventPublisher.publishTo(any(String.class), any(String.class), any(EventEnvelope.class)))
                .thenReturn(CompletableFuture.completedFuture(null));

        alerts.dispatch(alert(professorId));

        ArgumentCaptor<EventEnvelope<?>> captor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(kafkaEventPublisher).publishTo(eq("notifications.events"), eq(professorId.toString()),
                captor.capture());
        EventEnvelope<?> event = captor.getValue();
        assertEquals("EMAIL_COHORT_INVITATION_ALERT", event.eventType());
        assertEquals(1, event.eventVersion());
        assertEquals("tema-02-cursos-matricula", event.producer());
        assertEquals(alert(professorId).mail(), event.payload());
    }

    @Test
    void anAlertThatCannotBeSentIsRetriedAndNeverReachesTheCaller() {
        when(kafkaEventPublisher.publishTo(any(String.class), any(String.class), any(EventEnvelope.class)))
                .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("broker caido")));

        assertDoesNotThrow(() -> alerts.dispatch(alert(UUID.randomUUID())));

        verify(kafkaEventPublisher, times(1)).publishTo(
                any(String.class), any(String.class), any(EventEnvelope.class));
    }
}
