package ar.edu.utn.frc.tup.p4.consumers;

import ar.edu.utn.frc.tup.p4.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.events.KafkaEventWire;
import ar.edu.utn.frc.tup.p4.events.UserEventPayloads.StudentRegistered;
import ar.edu.utn.frc.tup.p4.events.UserEventTypes;
import ar.edu.utn.frc.tup.p4.services.enrollment.StudentRegistrationEnroller;
import ar.edu.utn.frc.tup.p4.services.messaging.KafkaInboxExecutor;
import ar.edu.utn.frc.tup.p4.security.OrganizationScope;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Enrolls a student as soon as the users service announces the registration.
 * The student cannot call us himself: the gateway rejects a PENDING_COURSE
 * account outside /api/users/**, so this consumer is the only entry point.
 */
@Component
public class StudentRegisteredConsumer {

    /** Reader of the platform wire format (snake_case, unknown fields ignored). */
    private final KafkaEventWire wire;

    /** Enrolls the announced student. */
    private final StudentRegistrationEnroller registrationEnroller;

    /** Runs the enrollment once in the same transaction as its Inbox record. */
    private final KafkaInboxExecutor inbox;

    /**
     * Creates the student registration consumer.
     *
     * @param eventWire reader of the platform wire format
     * @param enroller enrolls the announced student
     * @param inboxExecutor executes the effect once with its inbox record
     */
    public StudentRegisteredConsumer(KafkaEventWire eventWire, StudentRegistrationEnroller enroller,
                                     KafkaInboxExecutor inboxExecutor) {
        this.wire = eventWire;
        this.registrationEnroller = enroller;
        this.inbox = inboxExecutor;
    }

    /**
     * Consumes a student registration and enrolls the student. Unknown event
     * types are ignored because the topic carries every user lifecycle event.
     *
     * @param message serialized event envelope
     */
    @KafkaListener(topics = "${app.kafka.user-events-topic:users.events}")
    public void consume(String message) {
        EventEnvelope<JsonNode> event = deserialize(message);
        if (event == null) {
            throw new IllegalArgumentException("User event envelope is required");
        }
        if (!UserEventTypes.STUDENT_REGISTERED.equals(event.eventType())) {
            return;
        }
        validateVersion(event);
        StudentRegistered registration = deserializePayload(event.payload());
        UUID organizationId = event.organizationId();
        inbox.execute(event.eventId(), "student-registered", event.eventType(),
                () -> OrganizationScope.withEventOrganization(organizationId,
                        () -> registrationEnroller.enroll(registration)));
    }

    private EventEnvelope<JsonNode> deserialize(String message) {
        try {
            return wire.readEnvelope(message);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Invalid user event payload", exception);
        }
    }

    private StudentRegistered deserializePayload(JsonNode payload) {
        if (payload == null || payload.isNull()) {
            throw new IllegalArgumentException("User event payload is required");
        }
        try {
            return wire.readPayload(payload, StudentRegistered.class);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Invalid user event payload", exception);
        }
    }

    private void validateVersion(EventEnvelope<JsonNode> event) {
        if (event.eventVersion() != UserEventTypes.STUDENT_REGISTERED_VERSION) {
            throw new IllegalArgumentException(
                    "Unsupported student registration event version: " + event.eventVersion());
        }
    }
}
