package ar.edu.utn.frc.tup.p4.llm.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.DeserializationFeature;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.Set;

/** Checks the immutable serialized event before any broker delivery. */
@Component
@RequiredArgsConstructor
@EnableConfigurationProperties(TutorEvaluationDeliveryProperties.class)
@SuppressWarnings("PMD.CommentSize")
public class TutorEvaluationDeliveryPolicy {
    /** Pilot maximum number of transcript turns. */
    private static final int MAX_TURNS = 200;
    /** Pilot maximum Unicode code points per turn. */
    private static final int MAX_CODE_POINTS = 4000;
    /** Pilot maximum UTF-8 bytes of the complete envelope. */
    private static final int MAX_EVENT_BYTES = 512 * 1024;
    /** Safe diagnostic for malformed immutable evidence. */
    private static final String INVALID_SNAPSHOT = "INVALID_SNAPSHOT";
    /** Published outcome vocabulary at the external adapter boundary. */
    private static final Set<String> OUTCOMES = Set.of("completed", "blocked", "unavailable");
    /** JSON parser, never used to rewrite the stored event. */
    private final ObjectMapper mapper;
    /** Outcome-aware contract rollout gate. */
    private final TutorEvaluationSnapshotProperties snapshotProperties;
    /** Independently verified terminal no-evidence support. */
    private final TutorEvaluationDeliveryProperties deliveryProperties;

    /**
     * Returns a safe diagnostic code, or null when delivery is allowed.
     * @param body complete persisted envelope
     * @return retention reason without chat content
     */
    public String retentionReason(String body) {
        if (body.getBytes(StandardCharsets.UTF_8).length > MAX_EVENT_BYTES) {
            return "EVENT_BYTES_EXCEEDED";
        }
        try {
            return inspect(mapper.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readTree(body));
        } catch (JsonProcessingException failure) {
            return INVALID_SNAPSHOT;
        }
    }

    /**
     * Tells whether the frozen evidence proves that the student never opened the tutor.
     * Only a well-formed envelope whose transcript is an empty array qualifies; malformed, oversized or
     * partially unusable evidence never does, so those cases keep waiting for the evaluator.
     * @param body complete persisted envelope
     * @return true when the transcript holds no turn at all
     */
    public boolean noChat(String body) {
        if (body == null || body.getBytes(StandardCharsets.UTF_8).length > MAX_EVENT_BYTES) {
            return false;
        }
        try {
            JsonNode turns = mapper.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .readTree(body).path("payload").path("transcript");
            return turns.isArray() && turns.isEmpty();
        } catch (JsonProcessingException failure) {
            return false;
        }
    }

    private String inspect(JsonNode envelope) {
        if (envelope == null) {
            return INVALID_SNAPSHOT;
        }
        JsonNode payload = envelope.path("payload");
        JsonNode turns = payload.path("transcript");
        if (!turns.isArray()) {
            return INVALID_SNAPSHOT;
        }
        if (turns.size() > MAX_TURNS) {
            return "TURN_COUNT_EXCEEDED";
        }
        boolean usable = false;
        boolean enriched = outcomeAware(payload, turns);
        for (JsonNode turn : turns) {
            String reason = turnReason(turn, enriched);
            if (reason != null) {
                return reason;
            }
            usable |= "tutor".equals(turn.path("role").asText()) && !turn.path("content").asText().isBlank()
                    && !"unavailable".equals(turn.path("outcome").asText());
        }
        if (enriched && !snapshotProperties.enabled()) {
            return "OUTCOME_CONTRACT_PENDING";
        }
        return !usable && !deliveryProperties.notEvaluatedReady() ? "NO_USABLE_EVIDENCE" : null;
    }

    /**
     * Tells whether the event uses the outcome-aware shape that still waits for the evaluator of Tema 07.
     * The legacy event also carries {@code challenge_id} now, so that key no longer identifies the shape.
     * The snapshot is recognised by what only it writes: the always-present {@code conversation_id} (an explicit
     * null when there is none) or an {@code outcome} on a turn. Rows queued before the snake_case wire are
     * still stored with the previous key.
     * @param payload the event payload
     * @param turns the transcript array of the payload
     * @return true when the event has the outcome-aware shape
     */
    private boolean outcomeAware(JsonNode payload, JsonNode turns) {
        if (payload.has("conversation_id") || payload.has("conversationId")) {
            return true;
        }
        for (JsonNode turn : turns) {
            if (turn.has("outcome")) {
                return true;
            }
        }
        return false;
    }

    private String turnReason(JsonNode turn, boolean enriched) {
        String role = turn.path("role").asText();
        JsonNode content = turn.path("content");
        if ((!"student".equals(role) && !"tutor".equals(role)) || !content.isTextual()
                || (enriched && !OUTCOMES.contains(turn.path("outcome").asText()))) {
            return INVALID_SNAPSHOT;
        }
        String text = content.asText();
        return text.codePointCount(0, text.length()) > MAX_CODE_POINTS ? "TURN_CONTENT_EXCEEDED" : null;
    }
}
