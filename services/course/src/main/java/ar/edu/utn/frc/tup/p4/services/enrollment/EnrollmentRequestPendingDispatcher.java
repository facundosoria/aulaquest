package ar.edu.utn.frc.tup.p4.services.enrollment;

import ar.edu.utn.frc.tup.p4.configs.KafkaIntegrationProperties;
import ar.edu.utn.frc.tup.p4.events.CourseEventMessageKeys;
import ar.edu.utn.frc.tup.p4.events.CourseEventTypes;
import ar.edu.utn.frc.tup.p4.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.events.NotificationEventPayloads.EnrollmentRequestPending;
import ar.edu.utn.frc.tup.p4.services.outbox.OutboxEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

/**
 * Sends ENROLLMENT_REQUEST_PENDING to notifications.events once the pending
 * Enrollment is committed, so a rolled back request never alerts a professor
 * about something that does not exist. The alert is a courtesy: a send that
 * fails after its retries is logged and the professor still finds the request
 * in the pending list.
 */
@Component
public class EnrollmentRequestPendingDispatcher {

    /** Infrastructure adapter that sends the envelope to a topic. */
    private final OutboxEventPublisher eventPublisher;

    /** Names the notifications topic. */
    private final KafkaIntegrationProperties properties;

    /**
     * Creates the dispatcher.
     * @param publisher integration event publisher
     * @param integrationProperties Kafka settings holding the notifications topic
     */
    public EnrollmentRequestPendingDispatcher(OutboxEventPublisher publisher,
                                              KafkaIntegrationProperties integrationProperties) {
        this.eventPublisher = publisher;
        this.properties = integrationProperties;
    }

    /**
     * Publishes the alert after the commit, off the request thread.
     * fallbackExecution keeps it working outside a transaction.
     * @param payload alert addressed to one professor
     */
    @EventListener
    public void dispatch(EnrollmentRequestPending payload) {
        EventEnvelope<EnrollmentRequestPending> event = new EventEnvelope<>(
                UUID.randomUUID(),
                CourseEventTypes.ENROLLMENT_REQUEST_PENDING,
                CourseEventTypes.ENROLLMENT_REQUEST_PENDING_VERSION,
                Instant.now(),
                CourseEventTypes.EVENT_PRODUCER,
                payload);
        String messageKey = CourseEventMessageKeys.forRecipient(payload.docenteId());

        eventPublisher.publishTo(properties.getNotificationEventsTopic(), messageKey, event);
    }
}
