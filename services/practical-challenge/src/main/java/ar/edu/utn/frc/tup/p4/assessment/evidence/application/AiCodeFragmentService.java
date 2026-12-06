package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.contract.AiEvidenceTypes;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.AiFragment;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AiCodeFragmentRepository;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository;

import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;

/**
 * Keeps the fingerprints of the code the AI returned. They come from the {@code codeFragments} of an
 * {@code AI_RESPONSE} and the {@code fingerprints} of an allowed {@code AI_TOOL_CALL}; the table is only an index of
 * what the events already say, so it is filled from them whenever it is read and a fragment is never stored twice.
 */
@Service
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidInstantiatingObjectsInLoops"})
public class AiCodeFragmentService {

    /** Payload field of a response with its returned fragments. */
    private static final String CODE_FRAGMENTS = "codeFragments";

    /** Read access to the stored evidence. */
    private final AssessmentEventReadRepository events;

    /** The fragment index. */
    private final AiCodeFragmentRepository fragments;

    /** JSON codec of the stored payloads. */
    private final JsonMapper json;

    /** Time source of the stored rows. */
    private final Clock clock;

    /**
     * Creates the service.
     * @param eventReadRepository read access to the stored evidence
     * @param fragmentRepository the fragment index
     * @param jsonMapper the shared JSON mapper
     * @param timeSource time source of the stored rows
     */
    public AiCodeFragmentService(AssessmentEventReadRepository eventReadRepository,
            AiCodeFragmentRepository fragmentRepository, JsonMapper jsonMapper, Clock timeSource) {
        this.events = eventReadRepository;
        this.fragments = fragmentRepository;
        this.json = jsonMapper;
        this.clock = timeSource;
    }

    /**
     * Reads the fingerprints of the code returned to an attempt, indexing the ones not indexed yet.
     * @param attemptId the attempt
     * @return the fragments, oldest first
     */
    public List<AiFragment> sync(String attemptId) {
        List<AiFragment> derived = derive(events.findAiServerEvents(attemptId));
        if (derived.isEmpty()) {
            return derived;
        }
        return fragments.organizationOf(attemptId).map(organization -> {
            fragments.insertMissing(attemptId, organization, derived, clock.instant());
            return fragments.findByAttempt(attemptId);
        }).orElse(derived);
    }

    /**
     * Extracts the fragments the events carry.
     * @param serverEvents the AI server events of an attempt
     * @return one fragment per fingerprint, in event order
     */
    List<AiFragment> derive(List<AssessmentEventReadRepository.AttemptEvent> serverEvents) {
        List<AiFragment> derived = new ArrayList<>();
        for (AssessmentEventReadRepository.AttemptEvent event : serverEvents) {
            JsonNode payload = read(event.payload());
            if (payload == null || payload.path("erased").asBoolean(false)) {
                continue;
            }
            if (AiEvidenceTypes.AI_RESPONSE.equals(event.type())) {
                fromResponse(event, payload, derived);
            } else if (AiEvidenceTypes.AI_TOOL_CALL.equals(event.type())
                    && payload.path("allowed").asBoolean(true)) {
                fromToolCall(event, payload, derived);
            }
        }
        return derived;
    }

    private void fromResponse(AssessmentEventReadRepository.AttemptEvent event, JsonNode payload,
            List<AiFragment> derived) {
        for (JsonNode fragment : payload.path(CODE_FRAGMENTS)) {
            String fingerprint = fragment.path("fingerprint").asString("");
            if (!fingerprint.isBlank()) {
                derived.add(new AiFragment(event.sessionId(), event.eventId(), event.type(), fingerprint,
                        blankToNull(fragment.path("normalizedFingerprint").asString("")),
                        Math.max(0, fragment.path("lines").asInt(0)), event.serverTs()));
            }
        }
    }

    private void fromToolCall(AssessmentEventReadRepository.AttemptEvent event, JsonNode payload,
            List<AiFragment> derived) {
        int lines = Math.max(0, payload.path("linesAdded").asInt(0));
        for (JsonNode fingerprint : payload.path("fingerprints")) {
            if (!fingerprint.asString("").isBlank()) {
                derived.add(new AiFragment(event.sessionId(), event.eventId(), event.type(),
                        fingerprint.asString(), null, lines, event.serverTs()));
            }
        }
    }

    /**
     * Whether a text is one of the fragments that were returned.
     * @param fragmentsOfAttempt the fragments of the attempt
     * @param textHash hash the client wrote for the text, or null
     * @param content the recorded text, or null
     * @return the fragment the text matches, or null
     */
    public static AiFragment matching(List<AiFragment> fragmentsOfAttempt, String textHash, String content) {
        String hash = AiFragmentFingerprints.canonical(textHash);
        String exact = content == null || content.isBlank() ? "" : AiFragmentFingerprints.fingerprintOf(content);
        String normalized = content == null || content.isBlank() ? ""
                : AiFragmentFingerprints.normalizedFingerprintOf(content);
        for (AiFragment fragment : fragmentsOfAttempt) {
            String fingerprint = AiFragmentFingerprints.canonical(fragment.fingerprint());
            String normalizedFingerprint = AiFragmentFingerprints.canonical(fragment.normalizedFingerprint());
            boolean sameHash = !hash.isEmpty() && (hash.equals(fingerprint) || hash.equals(normalizedFingerprint));
            boolean sameText = !exact.isEmpty() && (exact.equals(fingerprint)
                    || normalized.equals(normalizedFingerprint) && !normalizedFingerprint.isEmpty());
            if (sameHash || sameText) {
                return fragment;
            }
        }
        return null;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private JsonNode read(String payload) {
        try {
            return json.readTree(payload);
        } catch (RuntimeException unreadable) {
            return null;
        }
    }
}
