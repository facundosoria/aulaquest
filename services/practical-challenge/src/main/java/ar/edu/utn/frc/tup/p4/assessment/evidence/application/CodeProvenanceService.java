package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.AgentEditAnalysis;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.CodeOriginBreakdown;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.EditPaceProperties;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.CodeProvenanceResponse;

import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Estimates where the code of an attempt came from by attributing every counted edit to what happened next to it:
 * an outside paste or insertion, a paste that resembles a tutor response, nothing but a large block that no paste
 * explains, or plain typing. It reads the edits exactly as the signals do. The result is an estimate by timing: it
 * says how the text appeared, not who wrote it, and text moved inside the editor counts as typing.
 */
@Service
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidInstantiatingObjectsInLoops", "PMD.CognitiveComplexity"})
public class CodeProvenanceService {

    /** Copy event type. */
    private static final String COPY = "EDITOR_COPY";

    /** Paste event type. */
    private static final String PASTE = "EDITOR_PASTE";

    /** Insertion event type. */
    private static final String INSERTION = "EDITOR_INSERTION";

    /** Payload field with the hash of the copied, pasted or inserted text. */
    private static final String TEXT_HASH = "textHash";

    /** Edits as the signals count them. */
    private final EditPaceSignalService editPace;

    /** Read access to the stored evidence. */
    private final AssessmentEventReadRepository events;

    /** The pastes that resemble a tutor response. */
    private final PasteAiCorrelationService pasteAi;

    /** Window and size the edit-pace signals use. */
    private final EditPaceProperties properties;

    /** JSON codec of the stored payloads. */
    private final JsonMapper json;

    /** The edits an agent made. */
    private final AgentEditCorrelationService agentEdits;

    /** How a paste or insertion relates to the text that followed it. */
    private enum Source { INTERNAL, OUTSIDE, AI }

    /**
     * A paste or an insertion on the client clock.
     *
     * @param sessionId the session it happened in
     * @param at when the client recorded it
     * @param source how it relates to the text that followed
     */
    private record Anchor(UUID sessionId, Instant at, Source source) {
    }

    /**
     * Creates the service.
     * @param editPaceSignalService the edits as the signals count them
     * @param eventReadRepository read access to the stored evidence
     * @param pasteAiCorrelation pastes that resemble a tutor response
     * @param editPaceProperties window and size of the edit-pace signals
     * @param jsonMapper the shared JSON mapper
     * @param agentEditCorrelation the edits an agent made
     */
    public CodeProvenanceService(EditPaceSignalService editPaceSignalService,
            AssessmentEventReadRepository eventReadRepository, PasteAiCorrelationService pasteAiCorrelation,
            EditPaceProperties editPaceProperties, JsonMapper jsonMapper,
            AgentEditCorrelationService agentEditCorrelation) {
        this.editPace = editPaceSignalService;
        this.events = eventReadRepository;
        this.pasteAi = pasteAiCorrelation;
        this.properties = editPaceProperties;
        this.json = jsonMapper;
        this.agentEdits = agentEditCorrelation;
    }

    /** Where one counted edit came from. */
    private enum Origin { TYPED, OUTSIDE, AI, UNEXPLAINED, AGENT }

    /**
     * One counted edit with its origin.
     *
     * @param origin where it came from
     * @param chars characters it adds
     * @param lines lines it adds
     */
    private record Attributed(Origin origin, long chars, long lines) {
    }

    /**
     * Estimates the provenance of the code of an attempt.
     * @param attemptId the attempt
     * @return the estimate, always flagged as estimated
     */
    public CodeProvenanceResponse estimate(String attemptId) {
        long[] totals = new long[Origin.values().length];
        for (Attributed item : attribute(attemptId)) {
            totals[item.origin().ordinal()] += item.chars();
        }
        long typed = totals[Origin.TYPED.ordinal()];
        long pasted = totals[Origin.OUTSIDE.ordinal()];
        long ai = totals[Origin.AI.ordinal()];
        long unexplained = totals[Origin.UNEXPLAINED.ordinal()];
        long agent = totals[Origin.AGENT.ordinal()];
        return new CodeProvenanceResponse(attemptId, true, typed, pasted, ai, unexplained, agent,
                typed + pasted + ai + unexplained + agent);
    }

    /**
     * Counts the lines of an attempt by origin. Agent lines come from the classification of each agent edit, so a
     * patch the student undid adds nothing and one the student changed afterwards is reported as such; the lines a
     * person typed, pasted or could not be placed come from the edits, which skip whatever an agent applied.
     * @param attemptId the attempt
     * @return the lines by origin
     */
    public CodeOriginBreakdown originBreakdown(String attemptId) {
        long[] lines = new long[Origin.values().length];
        for (Attributed item : attribute(attemptId)) {
            lines[item.origin().ordinal()] += item.lines();
        }
        long applied = 0;
        long thenEdited = 0;
        long unknown = lines[Origin.UNEXPLAINED.ordinal()] + lines[Origin.OUTSIDE.ordinal()];
        for (AgentEditAnalysis.Match match : agentEdits.analyze(attemptId).matches()) {
            AgentEditAnalysis.Provenance kind = match.classification();
            int added = match.call().linesAdded();
            if (kind == AgentEditAnalysis.Provenance.AGENT_APPLIED) {
                applied += added;
            } else if (kind == AgentEditAnalysis.Provenance.AGENT_APPLIED_THEN_EDITED) {
                thenEdited += added;
            } else if (kind == AgentEditAnalysis.Provenance.UNKNOWN) {
                unknown += added;
            }
        }
        return new CodeOriginBreakdown(lines[Origin.TYPED.ordinal()], applied, thenEdited,
                lines[Origin.AI.ordinal()], unknown);
    }

    private List<Attributed> attribute(String attemptId) {
        Set<UUID> aiPastes = new HashSet<>();
        pasteAi.analyze(attemptId).forEach(match -> aiPastes.add(match.pasteEventId()));
        Set<UUID> agentOwn = agentEdits.analyze(attemptId).recognizedEventIds();
        List<Anchor> anchors = anchors(attemptId, aiPastes, agentOwn);
        List<Attributed> result = new ArrayList<>();
        for (Map.Entry<UUID, List<EditPaceSignalService.Edit>> session
                : editPace.activity(attemptId).editsBySession().entrySet()) {
            for (EditPaceSignalService.Edit edit : session.getValue()) {
                Optional<Source> source = nearest(anchors, session.getKey(), edit.at());
                Origin origin;
                if (agentOwn.contains(edit.eventId())) {
                    origin = Origin.AGENT;
                } else if (source.isPresent() && source.get() == Source.AI) {
                    origin = Origin.AI;
                } else if (source.isPresent() && source.get() == Source.OUTSIDE) {
                    origin = Origin.OUTSIDE;
                } else if (source.isEmpty() && edit.chars() >= properties.minChars()) {
                    origin = Origin.UNEXPLAINED;
                } else {
                    origin = Origin.TYPED;
                }
                result.add(new Attributed(origin, edit.chars(), edit.lines()));
            }
        }
        return result;
    }

    private List<Anchor> anchors(String attemptId, Set<UUID> aiPastes, Set<UUID> agentOwn) {
        Set<String> copied = new HashSet<>();
        List<Anchor> anchors = new ArrayList<>();
        for (AssessmentEventReadRepository.EditActivityEvent event
                : events.findClipboardEvents(attemptId)) {
            JsonNode payload = read(event.payload());
            String hash = payload == null ? "" : payload.path(TEXT_HASH).asString("");
            if (COPY.equals(event.type())) {
                copied.add(hash);
            } else if (agentOwn.contains(event.eventId())) {
                continue;
            } else if (PASTE.equals(event.type()) || INSERTION.equals(event.type())) {
                Source source = !hash.isEmpty() && copied.contains(hash) ? Source.INTERNAL
                        : aiPastes.contains(event.eventId()) ? Source.AI : Source.OUTSIDE;
                anchors.add(new Anchor(event.sessionId(), event.clientTs(), source));
            }
        }
        return anchors;
    }

    private Optional<Source> nearest(List<Anchor> anchors, UUID sessionId, Instant at) {
        Duration window = properties.pasteLinkWindow();
        Anchor best = null;
        Duration bestGap = null;
        for (Anchor anchor : anchors) {
            Duration gap = Duration.between(anchor.at(), at).abs();
            if (anchor.sessionId().equals(sessionId) && gap.compareTo(window) <= 0
                    && (bestGap == null || gap.compareTo(bestGap) < 0)) {
                best = anchor;
                bestGap = gap;
            }
        }
        return best == null ? Optional.empty() : Optional.of(best.source());
    }

    private JsonNode read(String payload) {
        try {
            return json.readTree(payload);
        } catch (RuntimeException ex) {
            return null;
        }
    }
}
