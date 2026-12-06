package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.time.Instant;
import java.util.UUID;

/**
 * Read-time corroboration of a client-declared fact against server evidence (CON-500,
 * TML-003). A match is a rule plus a related server fact; a client-chosen label alone
 * never corroborates anything.
 *
 * <p>The default implementation matches nothing, so every client item stays
 * {@code CLIENT_REPORTED}. Production currently implements Git push diff matching;
 * server-run and AI-response matches remain pending until those server facts exist.
 */
@SuppressWarnings("PMD.CommentSize")
public interface CorroborationPort {

    /**
     * Looks for an implemented rule that matches a stored fact with related server evidence.
     *
     * @param fact the stored fact under examination
     * @return the match, or empty when no implemented rule applies
     */
    Optional<Corroboration> corroborate(EvidenceFact fact);

    /**
     * Looks for matches for a group of facts without forcing one storage query per item.
     * Implementations with a batch-capable store should override this method.
     * @param facts stored facts under examination
     * @return matches keyed by client event id
     */
    default Map<UUID, Corroboration> corroborateAll(List<EvidenceFact> facts) {
        Map<UUID, Corroboration> matches = new LinkedHashMap<>();
        for (EvidenceFact fact : facts) {
            corroborate(fact).ifPresent(match -> matches.put(fact.eventId(), match));
        }
        return Map.copyOf(matches);
    }

    /**
     * A stored fact as read for the projection, without its payload.
     *
     * @param eventId the event
     * @param attemptId the attempt it belongs to
     * @param sessionId the session it belongs to
     * @param serverTs when the server stored it
     * @param stream CLIENT or SERVER (CON-003)
     * @param type the event type
     * @param source the event source
     * @param confidence the stored confidence label
     */
    record EvidenceFact(UUID eventId, String attemptId, UUID sessionId, Instant serverTs,
            String stream, String type, String source, String confidence) {
    }

    /**
     * A rule match, always backed by the server facts that support it.
     *
     * @param rule the code of the rule that matched
     * @param referenceEventIds the server facts that support the match, never empty
     */
    record Corroboration(String rule, List<UUID> referenceEventIds) {

        /** Copies the references, so the match stays immutable. */
        public Corroboration {
            referenceEventIds = List.copyOf(referenceEventIds);
        }
    }
}
