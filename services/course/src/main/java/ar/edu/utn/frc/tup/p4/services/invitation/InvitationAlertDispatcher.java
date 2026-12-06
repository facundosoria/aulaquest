package ar.edu.utn.frc.tup.p4.services.invitation;

import ar.edu.utn.frc.tup.p4.configs.KafkaIntegrationProperties;
import ar.edu.utn.frc.tup.p4.events.CourseEventMessageKeys;
import ar.edu.utn.frc.tup.p4.events.CourseEventTypes;
import ar.edu.utn.frc.tup.p4.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.events.NotificationEventPayloads.EmailCohortInvitationAlert;
import ar.edu.utn.frc.tup.p4.services.outbox.OutboxEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

/**
 * Sends EMAIL_COHORT_INVITATION_ALERT to notifications.events once the entries
 * were committed as alerted, so a rollback never mails a professor. A send
 * that fails after its retries is only logged: the alert is a courtesy and
 * the panel still shows the students who did not finish.
 */
@Component
public class InvitationAlertDispatcher {

    /** Infrastructure adapter that sends the envelope to a topic. */
    private final OutboxEventPublisher eventPublisher;

    /** Names the notifications topic. */
    private final KafkaIntegrationProperties properties;

    /**
     * Creates the dispatcher.
     * @param publisher integration event publisher
     * @param integrationProperties Kafka settings holding the notifications topic
     */
    public InvitationAlertDispatcher(OutboxEventPublisher publisher,
                                     KafkaIntegrationProperties integrationProperties) {
        this.eventPublisher = publisher;
        this.properties = integrationProperties;
    }

    /**
     * Publishes the alert after the commit, off the request thread.
     * @param alert alert addressed to one professor
     */
    @EventListener
    public void dispatch(InvitationAlert alert) {
        EventEnvelope<EmailCohortInvitationAlert> event = new EventEnvelope<>(
                UUID.randomUUID(),
                CourseEventTypes.EMAIL_COHORT_INVITATION_ALERT,
                CourseEventTypes.EMAIL_COHORT_INVITATION_ALERT_VERSION,
                Instant.now(),
                CourseEventTypes.EVENT_PRODUCER,
                alert.mail());
        String messageKey = CourseEventMessageKeys.forRecipient(alert.professorId());

        eventPublisher.publishTo(properties.getNotificationEventsTopic(), messageKey, event);
    }
}
