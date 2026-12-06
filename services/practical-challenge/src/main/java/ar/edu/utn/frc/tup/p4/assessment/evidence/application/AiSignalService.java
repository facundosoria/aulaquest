package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.contract.AiEvidenceTypes;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.AgentEditAnalysis;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.AgentEditAnalysis.Provenance;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.FlagCode;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.TimelineFlag;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AiEvidenceProperties;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository.AttemptEvent;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.CrossStudentReadRepository;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.EditPaceProperties;

import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Signals about how a student used AI. None has been calibrated, so each one is off unless its setting turns it on, and
 * each flag carries a caveat. They describe what the evidence shows, never what the student meant: a long question may
 * be a student pasting the statement to understand it, a Copilot file may be a classroom template, and a loop of runs
 * may be a student who asked the agent to keep the tests green.
 */
@Component
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidInstantiatingObjectsInLoops", "PMD.TooManyMethods"})
public class AiSignalService {

    /** What every flag of this service carries. */
    static final String CAVEAT = "Uncalibrated heuristic: it describes how AI was used, not the intention of the "
            + "student.";

    /** Most run events a flag lists. */
    private static final int MAX_EVIDENCE = 50;

    /** Payload field with the file of an event. */
    private static final String PATH = "path";

    /** Payload field with the question of a request. */
    private static final String MESSAGE = "message";

    /** Payload field with the key of a request. */
    private static final String INTERACTION_KEY = "interactionKey";

    /** Payload field of a run start with who launched it. */
    private static final String LAUNCHED_BY = "launchedBy";

    /** Intent label of a request that asks for the solution. */
    private static final String ASKS_SOLUTION = "asks_solution";

    /** Launcher value of a run the agent started. */
    private static final String AGENT = "AGENT";

    /** Read access to the stored evidence. */
    private final AssessmentEventReadRepository events;

    /** Matching of agent edits. */
    private final AgentEditCorrelationService agentEdits;

    /** Facts that need more than one attempt. */
    private final CrossStudentReadRepository crossStudent;

    /** Settings of the signals. */
    private final AiEvidenceProperties properties;

    /** Start of a session to ignore, shared with the edit-pace signals. */
    private final EditPaceProperties editPace;

    /** JSON codec of the stored payloads. */
    private final JsonMapper json;

    /**
     * Creates the service.
     * @param eventReadRepository read access to the stored evidence
     * @param agentEditCorrelation matching of agent edits
     * @param crossStudentReadRepository facts that need more than one attempt
     * @param aiEvidenceProperties settings of the signals
     * @param editPaceProperties start of a session to ignore
     * @param jsonMapper the shared JSON mapper
     */
    public AiSignalService(AssessmentEventReadRepository eventReadRepository,
            AgentEditCorrelationService agentEditCorrelation, CrossStudentReadRepository crossStudentReadRepository,
            AiEvidenceProperties aiEvidenceProperties, EditPaceProperties editPaceProperties,
            JsonMapper jsonMapper) {
        this.events = eventReadRepository;
        this.agentEdits = agentEditCorrelation;
        this.crossStudent = crossStudentReadRepository;
        this.properties = aiEvidenceProperties;
        this.editPace = editPaceProperties;
        this.json = jsonMapper;
    }

    /**
     * Evaluates the AI signals that are turned on.
     * @param attemptId the attempt
     * @return the flags, empty while every signal is off
     */
    public List<TimelineFlag> analyze(String attemptId) {
        AiEvidenceProperties.Signals signals = properties.signals();
        List<TimelineFlag> flags = new ArrayList<>();
        if (signals.delegatedStatement().enabled() || signals.unrecognizedClient().enabled()) {
            flags.addAll(requestSignals(attemptId, signals));
        }
        if (signals.copilotCustomization().enabled()) {
            flags.addAll(copilotCustomization(attemptId, signals.copilotCustomization()));
        }
        if (signals.revertThenPaste().enabled() || signals.lateAgentCompletion().enabled()) {
            flags.addAll(agentSignals(attemptId, signals));
        }
        if (signals.agentTestLoop().enabled()) {
            flags.addAll(agentTestLoop(attemptId, signals.agentTestLoop()));
        }
        if (signals.sharedPrompt().enabled()) {
            flags.addAll(sharedPrompts(attemptId, signals.sharedPrompt()));
        }
        return flags;
    }

    private List<TimelineFlag> requestSignals(String attemptId, AiEvidenceProperties.Signals signals) {
        List<TimelineFlag> flags = new ArrayList<>();
        Set<String> reportedClients = new HashSet<>();
        Set<String> recognized = new HashSet<>();
        signals.unrecognizedClient().recognizedClients().forEach(name -> recognized.add(name.toLowerCase(Locale.ROOT)));
        for (AttemptEvent event : events.findAiServerEvents(attemptId)) {
            JsonNode payload = read(event.payload());
            if (!AiEvidenceTypes.AI_REQUEST.equals(event.type()) || payload == null
                    || payload.path("erased").asBoolean(false)) {
                continue;
            }
            String message = payload.path(MESSAGE).asString("");
            boolean student = !payload.has("initiator") || "STUDENT".equals(payload.path("initiator").asString(""));
            if (signals.delegatedStatement().enabled() && student
                    && ASKS_SOLUTION.equals(payload.path("intentLabel").asString(""))
                    && message.length() >= signals.delegatedStatement().minChars()) {
                flags.add(flag(FlagCode.DELEGATED_STATEMENT, List.of(event.eventId()), detail()
                        .put("chars", message.length()).put(INTERACTION_KEY, payload.path(INTERACTION_KEY)
                                .asString("")).put("minChars", signals.delegatedStatement().minChars())));
            }
            String client = payload.path("client").asString("").toLowerCase(Locale.ROOT);
            if (signals.unrecognizedClient().enabled() && !client.isEmpty() && !recognized.contains(client)
                    && reportedClients.add(client)) {
                flags.add(flag(FlagCode.AI_REQUEST_UNRECOGNIZED_CLIENT, List.of(event.eventId()),
                        detail().put("client", client)));
            }
        }
        return flags;
    }

    private List<TimelineFlag> copilotCustomization(String attemptId,
            AiEvidenceProperties.CopilotCustomization settings) {
        Map<UUID, Instant> starts = new HashMap<>();
        events.findFirstClientTsBySession(attemptId)
                .forEach(start -> starts.put(start.sessionId(), start.firstClientTs()));
        List<TimelineFlag> flags = new ArrayList<>();
        Set<String> reported = new HashSet<>();
        for (AttemptEvent event : events.findAgentClientEvents(attemptId)) {
            JsonNode payload = read(event.payload());
            if (!"FILE_CHANGED".equals(event.type()) || payload == null) {
                continue;
            }
            String path = AgentEditAnalyzer.normalize(payload.path(PATH).asString(""));
            Instant start = starts.get(event.sessionId());
            // The files the IDE loads in the first seconds are the template of the challenge.
            boolean template = start == null || event.clientTs().isBefore(start.plus(editPace.sessionWarmup()));
            if (!template && customizes(path, settings.paths()) && reported.add(path)) {
                flags.add(flag(FlagCode.COPILOT_CUSTOMIZATION_IN_WORKSPACE, List.of(event.eventId()),
                        detail().put(PATH, path).put("op", payload.path("op").asString(""))));
            }
        }
        return flags;
    }

    private static boolean customizes(String path, List<String> patterns) {
        for (String pattern : patterns) {
            String normalized = AgentEditAnalyzer.normalize(pattern);
            if (normalized.endsWith("/") ? path.startsWith(normalized) || path.contains("/" + normalized)
                    : path.equals(normalized) || path.endsWith("/" + normalized)) {
                return true;
            }
        }
        return false;
    }

    private List<TimelineFlag> agentSignals(String attemptId, AiEvidenceProperties.Signals signals) {
        List<TimelineFlag> flags = new ArrayList<>();
        List<AgentEditAnalysis.Match> matches = agentEdits.analyze(attemptId).matches();
        if (signals.revertThenPaste().enabled()) {
            for (AgentEditAnalysis.Match match : matches) {
                if (match.pastedAfterRevert()) {
                    flags.add(flag(FlagCode.AGENT_REVERT_THEN_PASTE, List.of(match.call().eventId(),
                            match.revertEventId(), match.pasteAfterRevertEventId()),
                            detail().put(PATH, match.call().path()).put("toolCallId", match.call().toolCallId())));
                }
            }
        }
        if (signals.lateAgentCompletion().enabled()) {
            Instant frozen = events.findFrozenAt(attemptId).orElse(null);
            for (AgentEditAnalysis.Match match : matches) {
                boolean kept = match.classification() == Provenance.AGENT_APPLIED
                        || match.classification() == Provenance.AGENT_APPLIED_THEN_EDITED;
                if (frozen != null && kept && !match.call().at().isAfter(frozen)
                        && !match.call().at().isBefore(frozen.minus(signals.lateAgentCompletion().window()))) {
                    flags.add(flag(FlagCode.LATE_AGENT_COMPLETION, List.of(match.call().eventId()),
                            detail().put(PATH, match.call().path()).put("secondsBeforeDelivery",
                                    java.time.Duration.between(match.call().at(), frozen).toSeconds())
                                    .put("windowSeconds", signals.lateAgentCompletion().window().toSeconds())));
                }
            }
        }
        return flags;
    }

    private List<TimelineFlag> agentTestLoop(String attemptId, AiEvidenceProperties.AgentTestLoop settings) {
        List<UUID> runs = new ArrayList<>();
        for (AttemptEvent event : events.findAgentClientEvents(attemptId)) {
            JsonNode payload = read(event.payload());
            if ("RUN_STARTED".equals(event.type()) && payload != null
                    && AGENT.equals(payload.path(LAUNCHED_BY).asString(""))) {
                runs.add(event.eventId());
            }
        }
        if (runs.size() < settings.minRuns()) {
            return List.of();
        }
        return List.of(flag(FlagCode.AGENT_TEST_LOOP, runs.subList(0, Math.min(runs.size(), MAX_EVIDENCE)),
                detail().put("runs", runs.size()).put("minRuns", settings.minRuns())));
    }

    private List<TimelineFlag> sharedPrompts(String attemptId, AiEvidenceProperties.SharedPrompt settings) {
        Map<UUID, List<String>> others = new java.util.LinkedHashMap<>();
        for (CrossStudentReadRepository.SharedPrompt prompt : crossStudent.findSharedPrompts(attemptId,
                settings.minChars())) {
            others.computeIfAbsent(prompt.eventId(), key -> new ArrayList<>()).add(prompt.otherAttemptId());
        }
        List<TimelineFlag> flags = new ArrayList<>();
        others.forEach((eventId, attempts) -> flags.add(flag(FlagCode.SHARED_PROMPT, List.of(eventId),
                detail().put("otherAttempts", attempts.stream().distinct().count())
                        .put("minChars", settings.minChars()))));
        return flags;
    }

    private static ObjectNode detail() {
        return JsonNodeFactory.instance.objectNode().put("note", CAVEAT);
    }

    private static TimelineFlag flag(FlagCode code, List<UUID> evidence, ObjectNode detail) {
        return TimelineFlag.of(code, evidence, detail);
    }

    private JsonNode read(String payload) {
        try {
            return json.readTree(payload);
        } catch (RuntimeException unreadable) {
            return null;
        }
    }
}
