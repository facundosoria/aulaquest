package ar.edu.utn.frc.tup.p4.assessment.evidence.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * The fingerprint of a piece of code the AI returned to a student. It never holds the text.
 *
 * @param sessionId the session the AI event belongs to
 * @param sourceEventId the AI_RESPONSE or AI_TOOL_CALL event that returned the code
 * @param sourceType the type of that event
 * @param fingerprint hash of the fragment text, as the producer wrote it
 * @param normalizedFingerprint hash of the fragment text with its whitespace normalized, or null
 * @param lines how many lines the fragment has
 * @param observedAt when the server stored the source event
 */
@SuppressWarnings("PMD.CommentSize")
public record AiFragment(UUID sessionId, UUID sourceEventId, String sourceType, String fingerprint,
        String normalizedFingerprint, int lines, Instant observedAt) {
}
