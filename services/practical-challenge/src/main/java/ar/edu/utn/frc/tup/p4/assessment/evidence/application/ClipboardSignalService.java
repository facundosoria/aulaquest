package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.FlagCode;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.TimelineFlag;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.ClipboardSignalProperties;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.EvidenceProperties;

import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Signals of a large paste whose text did not come from the editor. A paste is "outside" when its
 * text hash matches no earlier editor copy of the attempt, so pasting back something the student
 * copied from their own code is never flagged. A paste that a completed AI response already
 * explains is left to that flag, and one that follows a long absence of the app is reported with
 * that context instead of as a plain outside paste. The signals link facts for review, never
 * authorship.
 */
@Component
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidInstantiatingObjectsInLoops", "PMD.CognitiveComplexity"})
public class ClipboardSignalService {

    /** Client copy event type. */
    private static final String COPY = "EDITOR_COPY";

    /** Client paste event type. */
    private static final String PASTE = "EDITOR_PASTE";

    /** Large insertion event type, a block of text that entered with no keyboard paste. */
    private static final String INSERTION = "EDITOR_INSERTION";

    /** Most event ids a cumulative flag lists; the detail carries the full count. */
    private static final int MAX_CUMULATIVE_EVIDENCE = 50;

    /** App focus regained event type. */
    private static final String FOCUS_GAINED = "APP_FOCUS_GAINED";

    /** Payload field with the hash of the copied or pasted text. */
    private static final String TEXT_HASH = "textHash";

    /** Read access to the stored evidence. */
    private final AssessmentEventReadRepository events;

    /** Paste-vs-AI correlation, whose pastes this service leaves alone. */
    private final PasteAiCorrelationService pasteCorrelation;

    /** Thresholds of the paste-vs-AI correlation. */
    private final EvidenceProperties evidenceProperties;

    /** Thresholds of the signals. */
    private final ClipboardSignalProperties properties;

    /** JSON codec of the stored payloads. */
    private final JsonMapper json;

    /** The edits an agent made, which are not outside text. */
    private final AgentEditCorrelationService agentEdits;

    /**
     * Creates the service.
     * @param eventReadRepository read access to the stored evidence
     * @param pasteAiCorrelation paste-vs-AI correlation
     * @param evidenceThresholds thresholds of the paste-vs-AI correlation
     * @param clipboardProperties thresholds of the signals
     * @param jsonMapper the shared JSON mapper
     * @param agentEditCorrelation the edits an agent made
     */
    public ClipboardSignalService(AssessmentEventReadRepository eventReadRepository,
            PasteAiCorrelationService pasteAiCorrelation, EvidenceProperties evidenceThresholds,
            ClipboardSignalProperties clipboardProperties, JsonMapper jsonMapper,
            AgentEditCorrelationService agentEditCorrelation) {
        this.events = eventReadRepository;
        this.pasteCorrelation = pasteAiCorrelation;
        this.evidenceProperties = evidenceThresholds;
        this.properties = clipboardProperties;
        this.json = jsonMapper;
        this.agentEdits = agentEditCorrelation;
    }

    /**
     * Evaluates the outside pastes of an attempt.
     * @param attemptId the attempt
     * @return the paste-vs-AI flags, then one flag per outside paste in timeline order
     */
    public List<TimelineFlag> analyze(String attemptId) {
        Set<UUID> explainedPastes = new HashSet<>();
        List<TimelineFlag> flags = new ArrayList<>();
        for (PasteAiCorrelationService.PasteAiMatch match : pasteCorrelation.analyze(attemptId)) {
            explainedPastes.add(match.pasteEventId());
            ObjectNode detail = JsonNodeFactory.instance.objectNode()
                    .put("interactionKey", match.interactionKey())
                    .put("similarity", match.similarity())
                    .put("windowSeconds", evidenceProperties.thresholds().pasteAiWindow().toSeconds())
                    .put("pasteChars", match.pasteChars())
                    .put("aiResponseAt", match.aiResponseAt().toString())
                    .put("pasteAt", match.pasteAt().toString());
            flags.add(TimelineFlag.of(FlagCode.PASTE_BURST_VS_AI,
                    List.of(match.aiResponseEventId(), match.pasteEventId()), detail));
        }
        Set<UUID> agentOwn = agentEdits.analyze(attemptId).recognizedEventIds();
        Set<String> copiedHashes = new HashSet<>();
        Map<UUID, FocusReturn> returns = new HashMap<>();
        List<OutsideText> outside = new ArrayList<>();
        for (AssessmentEventReadRepository.EditActivityEvent event : events.findClipboardEvents(attemptId)) {
            JsonNode payload = read(event.payload());
            if (payload == null) {
                continue;
            }
            switch (event.type()) {
                case COPY -> copiedHashes.add(payload.path(TEXT_HASH).asString(""));
                case FOCUS_GAINED -> {
                    Duration absence = Duration.ofMillis(Math.max(0L, payload.path("durationMs").asLong(0L)));
                    // A quick glance away must not erase the long absence a paste may still follow.
                    if (absence.compareTo(properties.focusAbsence()) >= 0) {
                        returns.put(event.sessionId(), new FocusReturn(event.clientTs(), absence));
                    }
                }
                case PASTE -> {
                    TimelineFlag flag = pasteFlag(event, payload, copiedHashes, explainedPastes,
                            returns.get(event.sessionId()));
                    if (flag != null) {
                        flags.add(flag);
                    }
                    addOutside(outside, event, pasteChars(payload), payload.path(TEXT_HASH).asString(""),
                            copiedHashes);
                }
                case INSERTION -> {
                    if (agentOwn.contains(event.eventId())) {
                        continue;
                    }
                    long chars = payload.path("insertedChars").asLong(0L);
                    String hash = payload.path(TEXT_HASH).asString("");
                    if (chars >= properties.insertionMinChars() && !copiedHashes.contains(hash)) {
                        flags.add(insertionFlag(event, payload, chars));
                    }
                    addOutside(outside, event, chars, hash, copiedHashes);
                }
                default -> { }
            }
        }
        cumulativeFlag(outside).ifPresent(flags::add);
        return flags;
    }

    /**
     * Adds an outside text to the attempt total when it is big enough and its text was not copied in the editor.
     * @param outside the outside texts collected so far
     * @param event the paste or insertion event
     * @param chars its size in characters
     * @param hash the hash of its text, empty when the payload carries none
     * @param copiedHashes hashes of the text copied inside the editor so far
     */
    private void addOutside(List<OutsideText> outside, AssessmentEventReadRepository.EditActivityEvent event,
            long chars, String hash, Set<String> copiedHashes) {
        if (chars >= properties.cumulativeMinChars() && (hash.isEmpty() || !copiedHashes.contains(hash))) {
            outside.add(new OutsideText(event.eventId(), chars));
        }
    }

    private TimelineFlag insertionFlag(AssessmentEventReadRepository.EditActivityEvent event, JsonNode payload,
            long chars) {
        ObjectNode detail = JsonNodeFactory.instance.objectNode()
                .put("chars", chars)
                .put("lines", payload.path("insertedLines").asLong(0L))
                .put("file", payload.path("path").asString(""))
                .put("insertedAt", event.clientTs().toString())
                .put("minChars", properties.insertionMinChars());
        return TimelineFlag.of(FlagCode.LARGE_INSERTION, List.of(event.eventId()), detail);
    }

    private Optional<TimelineFlag> cumulativeFlag(List<OutsideText> outside) {
        long total = outside.stream().mapToLong(OutsideText::chars).sum();
        if (total < properties.cumulativeChars()) {
            return Optional.empty();
        }
        ObjectNode detail = JsonNodeFactory.instance.objectNode()
                .put("totalChars", total)
                .put("events", outside.size())
                .put("threshold", properties.cumulativeChars())
                .put("minChars", properties.cumulativeMinChars());
        List<UUID> evidence = outside.stream().sorted(Comparator.comparingLong(OutsideText::chars).reversed())
                .limit(MAX_CUMULATIVE_EVIDENCE).map(OutsideText::eventId).toList();
        return Optional.of(TimelineFlag.of(FlagCode.CUMULATIVE_EXTERNAL_PASTE, evidence, detail));
    }

    private static long pasteChars(JsonNode payload) {
        return Math.max(payload.path("originalBytes").asLong(0L), payload.path("content").asString("").length());
    }

    private TimelineFlag pasteFlag(AssessmentEventReadRepository.EditActivityEvent event, JsonNode payload,
            Set<String> copiedHashes, Set<UUID> explainedPastes, FocusReturn focusReturn) {
        String hash = payload.path(TEXT_HASH).asString("");
        long chars = pasteChars(payload);
        if (chars < properties.minChars() || explainedPastes.contains(event.eventId())
                || !hash.isEmpty() && copiedHashes.contains(hash)) {
            return null;
        }
        ObjectNode detail = JsonNodeFactory.instance.objectNode()
                .put("chars", chars)
                .put("file", payload.path("file").asString(""))
                .put("pasteAt", event.clientTs().toString())
                .put("minChars", properties.minChars());
        boolean afterAbsence = focusReturn != null && !event.clientTs().isBefore(focusReturn.at())
                && !event.clientTs().isAfter(focusReturn.at().plus(properties.focusPasteWindow()));
        if (afterAbsence) {
            detail.put("absenceSeconds", focusReturn.absence().toSeconds())
                    .put("secondsAfterReturn", Duration.between(focusReturn.at(), event.clientTs()).toSeconds());
            return TimelineFlag.of(FlagCode.PASTE_AFTER_FOCUS_LOSS, List.of(event.eventId()), detail);
        }
        return TimelineFlag.of(FlagCode.EXTERNAL_PASTE, List.of(event.eventId()), detail);
    }

    private JsonNode read(String payload) {
        try {
            return json.readTree(payload);
        } catch (RuntimeException ex) {
            return null;
        }
    }

    /**
     * The last long absence of a session.
     *
     * @param at when the app regained focus
     * @param absence how long it was away
     */
    private record FocusReturn(Instant at, Duration absence) {
    }

    /**
     * Text that entered the editor from outside, counted toward the attempt total.
     *
     * @param eventId the paste or insertion event
     * @param chars its size in characters
     */
    private record OutsideText(UUID eventId, long chars) {
    }
}
