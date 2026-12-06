package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.AiFragment;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AiEvidenceProperties;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.EvidenceProperties;

import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Correlates a large paste with a preceding completed AI response (TML-013, P13): the
 * paste must follow the response inside the configured window, in the same session,
 * reach the size and token minimums, and its normalized five-token-shingle Jaccard
 * similarity must reach the configured threshold. One response explains at most one
 * paste (the closest in time) and one paste is consumed once. Only recorded text is
 * compared, and the flag links facts for review, never authorship.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class PasteAiCorrelationService {

    /** Scale of the rounded similarity. */
    private static final double SIMILARITY_SCALE = 1000.0;

    /** Client paste event type. */
    private static final String PASTE = "EDITOR_PASTE";

    /** Server AI response event type. */
    private static final String RESPONSE = "AI_RESPONSE";

    /** Estado de una respuesta del asistente ya entregada (el tutor escribe completed). */
    private static final String ANSWERED = "ANSWERED";

    /** Estado de una respuesta del tutor ya entregada. */
    private static final String COMPLETED = "completed";

    /** Read access to the stored evidence. */
    private final AssessmentEventReadRepository events;

    /** Thresholds of the correlation. */
    private final EvidenceProperties properties;

    /** JSON codec of the stored payloads. */
    private final JsonMapper json;

    /** Fingerprints of the code the AI returned. */
    private final AiCodeFragmentService fragmentIndex;

    /** Settings of the comparison against returned code. */
    private final AiEvidenceProperties aiProperties;

    /**
     * Creates the service.
     * @param eventReadRepository read access to the stored evidence
     * @param evidenceProperties thresholds of the correlation
     * @param jsonMapper the shared JSON mapper
     * @param aiCodeFragmentService fingerprints of the code the AI returned
     * @param aiEvidenceProperties settings of the comparison against returned code
     */
    public PasteAiCorrelationService(AssessmentEventReadRepository eventReadRepository,
            EvidenceProperties evidenceProperties, JsonMapper jsonMapper, AiCodeFragmentService aiCodeFragmentService,
            AiEvidenceProperties aiEvidenceProperties) {
        this.events = eventReadRepository;
        this.properties = evidenceProperties;
        this.json = jsonMapper;
        this.fragmentIndex = aiCodeFragmentService;
        this.aiProperties = aiEvidenceProperties;
    }

    /**
     * Correlates the pastes and AI responses of an attempt.
     * @param attemptId the attempt
     * @return one match per explained paste, in response order
     */
    public List<PasteAiMatch> analyze(String attemptId) {
        List<Paste> pastes = new ArrayList<>();
        List<Response> responses = new ArrayList<>();
        List<RawPaste> rawPastes = new ArrayList<>();
        Map<UUID, String> interactionKeys = new HashMap<>();
        for (AssessmentEventReadRepository.PasteAiEvent event : events.findPasteAiEvents(attemptId)) {
            JsonNode payload = read(event.payload());
            if (payload == null) {
                continue;
            }
            if (PASTE.equals(event.type())) {
                Paste paste = pasteOf(event, payload);
                if (paste != null) {
                    pastes.add(paste);
                }
                rawPastes.add(new RawPaste(event.eventId(), event.sessionId(), event.serverTs(),
                        text(payload, "textHash"), text(payload, "content"),
                        Math.max(payload.path("originalBytes").asLong(0L), text(payload, "content").length())));
            } else {
                interactionKeys.put(event.eventId(), text(payload, "interactionKey"));
                Response response = responseOf(event, payload);
                if (response != null) {
                    responses.add(response);
                }
            }
        }
        List<PasteAiMatch> found = new ArrayList<>(matches(responses, pastes));
        found.addAll(fingerprintMatches(attemptId, rawPastes, interactionKeys, found));
        return found;
    }

    // Matches the pastes that no similar response explained against the fingerprints of the code the AI returned:
    // the hash of the paste, or of its text, equals a returned fragment, the fragment is big enough, and the paste
    // follows it inside the window in the same session.
    private List<PasteAiMatch> fingerprintMatches(String attemptId, List<RawPaste> rawPastes,
            Map<UUID, String> interactionKeys, List<PasteAiMatch> alreadyMatched) {
        if (rawPastes.isEmpty()) {
            return List.of();
        }
        List<AiFragment> returned = fragmentIndex.sync(attemptId);
        if (returned.isEmpty()) {
            return List.of();
        }
        Set<UUID> explained = new HashSet<>();
        alreadyMatched.forEach(match -> explained.add(match.pasteEventId()));
        List<PasteAiMatch> matches = new ArrayList<>();
        Duration window = properties.thresholds().pasteAiWindow();
        for (RawPaste paste : rawPastes) {
            AiFragment fragment = explained.contains(paste.eventId()) ? null
                    : AiCodeFragmentService.matching(returned, paste.textHash(), paste.content());
            if (fragment != null && fragment.lines() >= aiProperties.fragments().minLines()
                    && fragment.sessionId().equals(paste.sessionId()) && !paste.at().isBefore(fragment.observedAt())
                    && !paste.at().isAfter(fragment.observedAt().plus(window))) {
                explained.add(paste.eventId());
                matches.add(new PasteAiMatch(fragment.sourceEventId(), paste.eventId(),
                        interactionKeys.getOrDefault(fragment.sourceEventId(), fragment.sourceType()),
                        (int) paste.chars(), fragment.observedAt(), paste.at(), 1.0));
            }
        }
        return matches;
    }

    private List<PasteAiMatch> matches(List<Response> responses, List<Paste> pastes) {
        List<PasteAiMatch> matches = new ArrayList<>();
        Set<UUID> consumed = new HashSet<>();
        Duration window = properties.thresholds().pasteAiWindow();
        double threshold = properties.thresholds().pasteAiSimilarity();
        for (Response response : responses) {
            Paste closest = null;
            double similarity = 0;
            for (Paste paste : pastes) {
                if (consumed.contains(paste.eventId()) || !paste.sessionId().equals(response.sessionId())
                        || paste.at().isBefore(response.at()) || paste.at().isAfter(response.at().plus(window))) {
                    continue;
                }
                double candidate = TextShingles.similarity(response.text(), paste.text());
                if (candidate >= threshold && (closest == null || paste.at().isBefore(closest.at()))) {
                    closest = paste;
                    similarity = candidate;
                }
            }
            if (closest != null) {
                consumed.add(closest.eventId());
                matches.add(new PasteAiMatch(response.eventId(), closest.eventId(), response.interactionKey(),
                        closest.text().length(), response.at(), closest.at(), round(similarity)));
            }
        }
        return matches;
    }

    private Paste pasteOf(AssessmentEventReadRepository.PasteAiEvent event, JsonNode payload) {
        String text = text(payload, "content");
        if (text.isBlank() || text.length() < properties.thresholds().pasteSizeChars()
                || TextShingles.tokens(text).size() < properties.thresholds().pasteMinTokens()) {
            return null;
        }
        return new Paste(event.eventId(), event.sessionId(), event.serverTs(), text);
    }

    /**
     * Tells whether a response state means the answer was delivered: the tutor writes {@code completed} and the
     * assistant writes {@code ANSWERED}.
     * @param state the stored state
     * @return true for either spelling, ignoring case
     */
    static boolean isAnswered(String state) {
        return COMPLETED.equalsIgnoreCase(state) || ANSWERED.equalsIgnoreCase(state);
    }

    private Response responseOf(AssessmentEventReadRepository.PasteAiEvent event, JsonNode payload) {
        String message = text(payload, "message");
        if (!isAnswered(text(payload, "state")) || message.isBlank()) {
            return null;
        }
        return new Response(event.eventId(), event.sessionId(), event.serverTs(),
                text(payload, "interactionKey"), message);
    }

    private static double round(double similarity) {
        return Math.round(similarity * SIMILARITY_SCALE) / SIMILARITY_SCALE;
    }

    private JsonNode read(String payloadJson) {
        try {
            return json.readTree(payloadJson);
        } catch (RuntimeException unreadable) {
            return null;
        }
    }

    private String text(JsonNode payload, String field) {
        return payload.path(field).asString("");
    }

    /**
     * One explained paste.
     *
     * @param aiResponseEventId the completed response
     * @param pasteEventId the paste it explains
     * @param interactionKey the stable identity of the exchange
     * @param pasteChars recorded characters of the paste
     * @param aiResponseAt when the server stored the response
     * @param pasteAt when the server stored the paste
     * @param similarity the rounded Jaccard similarity
     */
    public record PasteAiMatch(UUID aiResponseEventId, UUID pasteEventId, String interactionKey,
            int pasteChars, Instant aiResponseAt, Instant pasteAt, double similarity) {
    }

    /**
     * A large recorded paste.
     *
     * @param eventId the paste event
     * @param sessionId the session active for the paste
     * @param at when the server stored it
     * @param text the recorded text
     */
    private record Paste(UUID eventId, UUID sessionId, Instant at, String text) {
    }

    /**
     * A paste with the hash and the text it was recorded with, whatever its size.
     *
     * @param eventId the paste event
     * @param sessionId the session active for the paste
     * @param at when the server stored it
     * @param textHash hash the client wrote for the pasted text
     * @param content the recorded text, empty when it was erased or never recorded
     * @param chars size of the paste, in characters
     */
    private record RawPaste(UUID eventId, UUID sessionId, Instant at, String textHash, String content, long chars) {
    }

    /**
     * A completed AI response.
     *
     * @param eventId the response event
     * @param sessionId the session active for the response
     * @param at when the server stored it
     * @param interactionKey the stable identity of the exchange
     * @param text the response text
     */
    private record Response(UUID eventId, UUID sessionId, Instant at, String interactionKey, String text) {
    }
}
