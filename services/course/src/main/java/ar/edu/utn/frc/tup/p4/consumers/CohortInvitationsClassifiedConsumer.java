package ar.edu.utn.frc.tup.p4.consumers;

import ar.edu.utn.frc.tup.p4.events.UserEventPayloads.CohortInvitationsClassified;
import ar.edu.utn.frc.tup.p4.security.OrganizationScope;
import ar.edu.utn.frc.tup.p4.events.UserEventTypes;
import ar.edu.utn.frc.tup.p4.services.invitation.InvitationEventHandler;
import ar.edu.utn.frc.tup.p4.services.messaging.KafkaInboxExecutor;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Applies how the users service classified the emails of an invitation batch.
 * It has its own consumer group: sharing the one of the registration consumer
 * would make them compete for the partitions of users.events, and the one that
 * received an event it does not handle would discard it for the other.
 */
@Component
public class CohortInvitationsClassifiedConsumer {

    /** Consumer group of this listener, apart from every other listener of the service. */
    public static final String GROUP_ID = "course-invitations-classified";

    /** What this listener accepts. */
    private static final InvitationEnvelopeReader.Contract<CohortInvitationsClassified> CONTRACT =
            new InvitationEnvelopeReader.Contract<>(UserEventTypes.COHORT_INVITATIONS_CLASSIFIED,
                    UserEventTypes.COHORT_INVITATION_EVENTS_VERSION, UserEventTypes.EVENT_PRODUCER,
                    CohortInvitationsClassified.class);

    /** Reads the envelope and keeps only the expected event. */
    private final InvitationEnvelopeReader reader;

    /** Applies the event to the roster. */
    private final InvitationEventHandler handler;

    /** Executes the batch once while retaining per-roster-entry deduplication. */
    private final KafkaInboxExecutor inbox;

    /**
     * Creates the consumer.
     * @param envelopeReader reads and validates the envelope
     * @param eventHandler applies the event to the roster
     * @param inboxExecutor executes the effect once with its inbox record
     */
    public CohortInvitationsClassifiedConsumer(InvitationEnvelopeReader envelopeReader,
                                               InvitationEventHandler eventHandler,
                                               KafkaInboxExecutor inboxExecutor) {
        this.reader = envelopeReader;
        this.handler = eventHandler;
        this.inbox = inboxExecutor;
    }

    /**
     * Consumes an event of users.events; other types of the topic are ignored.
     * @param message serialized event envelope
     */
    @KafkaListener(topics = "${app.kafka.user-events-topic:users.events}", groupId = GROUP_ID)
    public void consume(String message) {
        reader.read(message, CONTRACT)
                .ifPresent(event -> inbox.execute(event.eventId(), "cohort-invitations-classified",
                        event.eventType(), () -> OrganizationScope.withEventOrganization(
                                event.organizationId(),
                                () -> handler.classified(event.eventId(), event.payload()))));
    }
}
