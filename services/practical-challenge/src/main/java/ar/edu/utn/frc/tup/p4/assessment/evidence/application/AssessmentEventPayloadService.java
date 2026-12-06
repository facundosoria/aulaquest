package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.EvidenceEventNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository;

import org.springframework.stereotype.Service;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;
import java.util.Optional;

/**
 * Reads the stored payload of one evidence event (TML-022, CON-502). An erased payload is
 * stored as its CON-008 marker and returned verbatim: the endpoint never invents content,
 * and an event of another attempt is not found.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class AssessmentEventPayloadService {

    /** Read access to the stored events. */
    private final AssessmentEventReadRepository events;

    /** JSON reader of the stored payload. */
    private final JsonMapper json;

    /**
     * Creates the payload service.
     * @param eventReadRepository read access to events
     * @param jsonMapper the shared JSON mapper
     */
    public AssessmentEventPayloadService(AssessmentEventReadRepository eventReadRepository, JsonMapper jsonMapper) {
        this.events = eventReadRepository;
        this.json = jsonMapper;
    }

    /**
     * Finds the audit only after database validation of the marker and its provenance.
     * @param attemptId owning attempt
     * @param eventId original event
     * @return trusted audit identifier, never parsed from client content
     */
    public Optional<UUID> erasureAuditId(UUID attemptId, UUID eventId) {
        return events.findErasureAuditByEvent(attemptId.toString(), eventId);
    }

    /**
     * Reads the typed payload of an event, or its erasure marker.
     * @param attemptId the attempt
     * @param eventId the event
     * @return the stored payload or the CON-008 marker
     * @throws EvidenceEventNotFoundException when the event is not part of the attempt
     */
    public JsonNode payload(UUID attemptId, UUID eventId) {
        String payloadJson = events.findPayloadByEvent(attemptId.toString(), eventId)
                .orElseThrow(() -> new EvidenceEventNotFoundException(eventId.toString()));
        try {
            return json.readTree(payloadJson);
        } catch (RuntimeException unreadable) {
            throw new IllegalStateException("Stored payload of event " + eventId + " is not valid JSON", unreadable);
        }
    }
}
