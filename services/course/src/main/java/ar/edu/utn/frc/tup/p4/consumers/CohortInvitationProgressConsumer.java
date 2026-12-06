package ar.edu.utn.frc.tup.p4.consumers;

import ar.edu.utn.frc.tup.p4.events.UserEventPayloads.CohortInvitationProgress;
import ar.edu.utn.frc.tup.p4.security.OrganizationScope;
import ar.edu.utn.frc.tup.p4.events.UserEventTypes;
import ar.edu.utn.frc.tup.p4.services.invitation.InvitationEventHandler;
import ar.edu.utn.frc.tup.p4.services.messaging.KafkaInboxExecutor;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Applies the steps a student takes through an invitation: confirming the
 * email, entering the course code, running out of attempts. Redeeming the
 * code is what enrolls the student, so this listener is the only enrollment
 * path of an invited student: those accounts do not announce STUDENT_REGISTERED.
 */
@Component
public class CohortInvitationProgressConsumer {

    /** Consumer group of this listener, apart from every other listener of the service. */
    public static final String GROUP_ID = "course-invitation-progress";

    /** What this listener accepts. */
    private static final InvitationEnvelopeReader.Contract<CohortInvitationProgress> CONTRACT =
            new InvitationEnvelopeReader.Contract<>(UserEventTypes.COHORT_INVITATION_PROGRESS,
                    UserEventTypes.COHORT_INVITATION_EVENTS_VERSION, UserEventTypes.EVENT_PRODUCER,
                    CohortInvitationProgress.class);

    /** Reads the envelope and keeps only the expected event. */
    private final InvitationEnvelopeReader reader;

    /** Applies the event to the roster. */
    private final InvitationEventHandler handler;

    /** Runs each message once while the handler keeps its row-level guard. */
    private final KafkaInboxExecutor inbox;

    /**
     * Creates the consumer.
     * @param envelopeReader reads and validates the envelope
     * @param eventHandler applies the event to the roster
     * @param inboxExecutor executes the effect once with its inbox record
     */
    public CohortInvitationProgressConsumer(InvitationEnvelopeReader envelopeReader,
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
                .ifPresent(event -> inbox.execute(event.eventId(), "cohort-invitation-progress",
                        event.eventType(), () -> OrganizationScope.withEventOrganization(
                                event.organizationId(),
                                () -> handler.progress(event.eventId(), event.payload()))));
    }
}
