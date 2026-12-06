package ar.edu.utn.frc.tup.p4.consumers;

import ar.edu.utn.frc.tup.p4.events.MailEventPayloads.MailDeliveryResult;
import ar.edu.utn.frc.tup.p4.security.OrganizationScope;
import ar.edu.utn.frc.tup.p4.events.MailEventTypes;
import ar.edu.utn.frc.tup.p4.services.invitation.InvitationEventHandler;
import ar.edu.utn.frc.tup.p4.services.messaging.KafkaInboxExecutor;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Applies what Notifications reports about the mails of an invitation. The
 * topic carries every mail request of the platform too, so anything that is
 * not a delivery result is ignored.
 */
@Component
public class MailDeliveryResultConsumer {

    /** Consumer group of this listener, apart from every other listener of the service. */
    public static final String GROUP_ID = "course-mail-delivery-result";

    /** What this listener accepts. */
    private static final InvitationEnvelopeReader.Contract<MailDeliveryResult> CONTRACT =
            new InvitationEnvelopeReader.Contract<>(MailEventTypes.MAIL_DELIVERY_RESULT,
                    MailEventTypes.MAIL_DELIVERY_RESULT_VERSION, MailEventTypes.EVENT_PRODUCER,
                    MailDeliveryResult.class);

    /** Reads the envelope and keeps only the expected event. */
    private final InvitationEnvelopeReader reader;

    /** Applies the event to the roster. */
    private final InvitationEventHandler handler;

    /** Runs each delivery effect once in the same transaction as its Inbox mark. */
    private final KafkaInboxExecutor inbox;

    /**
     * Creates the consumer.
     * @param envelopeReader reads and validates the envelope
     * @param eventHandler applies the event to the roster
     * @param inboxExecutor executes the effect once with its inbox record
     */
    public MailDeliveryResultConsumer(InvitationEnvelopeReader envelopeReader,
                                      InvitationEventHandler eventHandler,
                                      KafkaInboxExecutor inboxExecutor) {
        this.reader = envelopeReader;
        this.handler = eventHandler;
        this.inbox = inboxExecutor;
    }

    /**
     * Consumes an event of notifications.events; other types of the topic are ignored.
     * @param message serialized event envelope
     */
    @KafkaListener(topics = "${app.kafka.notification-events-topic:notifications.events}", groupId = GROUP_ID)
    public void consume(String message) {
        reader.read(message, CONTRACT)
                .ifPresent(event -> inbox.execute(event.eventId(), "mail-delivery-result",
                        event.eventType(), () -> OrganizationScope.withEventOrganization(
                                event.organizationId(),
                                () -> handler.deliveryResult(event.eventId(), event.payload()))));
    }
}
