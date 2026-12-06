package ar.edu.utn.frc.tup.p4.attempts.events;

import ar.edu.utn.frc.tup.p4.shared.events.ChallengeEventTypes;
import ar.edu.utn.frc.tup.p4.shared.events.ClosurePerformer;
import ar.edu.utn.frc.tup.p4.shared.events.Event;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.OutboxEventEntity;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/** Repeats an original closure payload as a {@code CHALLENGE_REVERSED} event.
 * The reversal carries the payload Accounting settled, byte for byte, plus the
 * reason and the identity of the staff member that requested it. */
@Component
public class AttemptReversalEventAssembler {
    /** Reversal reason written by the requesting staff member. */
    public static final String FIELD_REASON = "reason";
    /** Identifier of the staff member that requested the reversal. */
    public static final String FIELD_REQUESTED_BY = "requested_by";
    /** Role of the staff member that requested the reversal. */
    public static final String FIELD_REQUESTED_BY_ROLE = "requested_by_role";
    /** Reversal assembly failures are auditable. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AttemptReversalEventAssembler.class);
    /** Envelope member carrying the payload to repeat. */
    private static final String FIELD_PAYLOAD = "payload";

    /** Jackson 3 mapper reading the stored closure envelope. */
    private final ObjectMapper mapper;
    /** Application clock defining the reversal instant. */
    private final Clock clock;

    /** Creates the reversal event assembler.
     * @param jsonMapper Boot-configured parser for stored envelopes
     * @param applicationClock application clock
     */
    public AttemptReversalEventAssembler(ObjectMapper jsonMapper, Clock applicationClock) {
        mapper = jsonMapper;
        clock = applicationClock;
    }

    /** Repeats the original completed closure payload as a reversal event.
     * @param originalClosure original {@code CHALLENGE_COMPLETED} outbox row
     * @param reason reason written by the requesting staff member
     * @param performer staff actor that requested the reversal
     * @return reversal event carrying the untouched closure payload
     */
    public Event<JsonNode> reversed(
            OutboxEventEntity originalClosure, String reason, ClosurePerformer performer) {
        requireStaff(performer);
        ObjectNode payload = originalClosurePayload(originalClosure);
        payload.put(FIELD_REASON, reason);
        payload.put(FIELD_REQUESTED_BY, performer.userId().toString());
        payload.put(FIELD_REQUESTED_BY_ROLE, performer.role());
        return new Event<>(
                UUID.randomUUID(), ChallengeEventTypes.CHALLENGE_REVERSED, Instant.now(clock),
                originalClosure.getOrganizationId(), payload);
    }

    private void requireStaff(ClosurePerformer performer) {
        if (performer == null || performer.userId() == null || performer.role() == null) {
            throw new IllegalArgumentException("Reversal needs an identified staff performer");
        }
    }

    private ObjectNode originalClosurePayload(OutboxEventEntity originalClosure) {
        JsonNode envelope;
        try {
            envelope = mapper.readTree(originalClosure.getPayload());
        } catch (JacksonException malformed) {
            LOGGER.error("REVERSAL_ORIGINAL_PAYLOAD_UNREADABLE closureEventId={}", originalClosure.getId());
            throw new IllegalStateException("Failed to read the original closure payload", malformed);
        }
        JsonNode payload = envelope.path(FIELD_PAYLOAD);
        if (!payload.isObject()) {
            LOGGER.error("REVERSAL_ORIGINAL_PAYLOAD_INVALID closureEventId={}", originalClosure.getId());
            throw new IllegalStateException("Original closure payload is not an object");
        }
        return ((ObjectNode) payload).deepCopy();
    }
}
