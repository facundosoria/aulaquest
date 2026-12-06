package ar.edu.utn.frc.tup.p4.llm.outbox;

import ar.edu.utn.frc.tup.p4.assessment.contract.AiEvidenceTypes;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.AgentEditCorrelationService;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.AiEventReading;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.AgentEditAnalysis;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository.AttemptEvent;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Builds the transcript turns of the Ask and Agent assistants for the closing event of an attempt. The tutor turns come
 * from the tutor ledger; these come from the evidence events {@code AI_REQUEST} and {@code AI_RESPONSE}: every turn
 * says which profile answered, the answer lists the fingerprints of the code it returned (never the code) and, for an
 * agent, the actions it took with their times and what became of every edit.
 */
@Component
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidInstantiatingObjectsInLoops", "PMD.CognitiveComplexity", "PMD.AvoidDuplicateLiterals"})
public class AiAssistantTranscriptBuilder {

    /** Diagnostics of the reader. */
    private static final Logger LOG = LoggerFactory.getLogger(AiAssistantTranscriptBuilder.class);

    /** Payload field with the key that pairs a request with its answer. */
    private static final String INTERACTION_KEY = "interactionKey";

    /** Read access to the stored evidence. */
    private final AssessmentEventReadRepository events;

    /** Classification of the agent edits. */
    private final AgentEditCorrelationService agentEdits;

    /** JSON codec of the stored payloads. */
    private final JsonMapper json;

    /**
     * Creates the builder.
     * @param eventReadRepository read access to the stored evidence
     * @param agentEditCorrelation classification of the agent edits
     * @param jsonMapper the shared JSON mapper
     */
    public AiAssistantTranscriptBuilder(AssessmentEventReadRepository eventReadRepository,
            AgentEditCorrelationService agentEditCorrelation, JsonMapper jsonMapper) {
        this.events = eventReadRepository;
        this.agentEdits = agentEditCorrelation;
        this.json = jsonMapper;
    }

    /**
     * Builds the Ask and Agent turns of an attempt up to the delivery.
     * @param attemptId the attempt
     * @param cutoff the delivery time; later events are left out
     * @return the turns, oldest first, with positions starting at zero
     */
    public List<TutorEvaluationSnapshot.Turn> turns(String attemptId, Instant cutoff) {
        try {
            return build(attemptId, cutoff);
        } catch (RuntimeException unavailable) {
            // The closing of the attempt must never fail because the evidence reader is unavailable (for example a
            // datasource without the evidence tables): the snapshot then simply has no assistant turns.
            LOG.debug("The assistant turns of attempt {} could not be read: {}", attemptId,
                    unavailable.getMessage());
            return List.of();
        }
    }

    private List<TutorEvaluationSnapshot.Turn> build(String attemptId, Instant cutoff) {
        List<AttemptEvent> serverEvents = events.findAiServerEvents(attemptId).stream()
                .filter(event -> !event.serverTs().isAfter(cutoff)).toList();
        Map<String, AttemptEvent> answers = new HashMap<>();
        Set<String> requested = new HashSet<>();
        for (AttemptEvent event : serverEvents) {
            JsonNode payload = read(event.payload());
            if (payload == null) {
                continue;
            }
            if (AiEvidenceTypes.AI_RESPONSE.equals(event.type())) {
                answers.put(payload.path(INTERACTION_KEY).asString(""), event);
            } else if (AiEvidenceTypes.AI_REQUEST.equals(event.type())) {
                requested.add(payload.path(INTERACTION_KEY).asString(""));
            }
        }
        Map<UUID, String> classes = new HashMap<>();
        agentEdits.analyze(attemptId).matches()
                .forEach(match -> classes.put(match.call().eventId(), match.classification().name()));
        List<AgentEditAnalysis.ToolCall> calls = agentEdits.toolCalls(serverEvents);
        // The steps in order: every request, and every response of a step that wrote no request (a continuation
        // of the slim format).
        List<AttemptEvent> steps = serverEvents.stream().filter(event -> isRequest(event)
                || isAnswerWithoutRequest(event, requested)).toList();
        List<TutorEvaluationSnapshot.Turn> turns = new ArrayList<>();
        for (int index = 0; index < steps.size(); index++) {
            AttemptEvent step = steps.get(index);
            JsonNode payload = read(step.payload());
            boolean request = isRequest(step);
            String profile = request ? profileOf(payload) : "agent";
            if (payload == null || "tutor".equals(profile) || payload.path("erased").asBoolean(false)) {
                continue;
            }
            String key = payload.path(INTERACTION_KEY).asString("");
            UUID id = identity(key);
            Instant until = index + 1 < steps.size() ? steps.get(index + 1).serverTs() : cutoff;
            // A continuation step answers a tool result: the student text is in the first request of its turn.
            if (request && AiEventReading.isStudentRequest(payload)) {
                turns.add(new TutorEvaluationSnapshot.Turn(id, turns.size(), "student",
                        AiEventReading.questionOf(payload), step.serverTs(), "completed", profile, null, null));
            }
            AttemptEvent answer = request ? answers.get(key) : step;
            if (answer != null) {
                JsonNode answerPayload = read(answer.payload());
                String text = answerPayload == null ? "" : answerPayload.path("message").asString("");
                List<TutorEvaluationSnapshot.ReturnedBlock> blocks = blocks(answerPayload);
                List<TutorEvaluationSnapshot.Action> actions = actions(calls, classes, step.serverTs(), until);
                // A step that only called tools has no text; it is kept only when it did something.
                if (!text.isBlank() || blocks != null || actions != null) {
                    turns.add(new TutorEvaluationSnapshot.Turn(id, turns.size(), "tutor", text, answer.serverTs(),
                            "completed", profile, blocks, actions));
                }
            }
        }
        return turns;
    }

    private static boolean isRequest(AttemptEvent event) {
        return AiEvidenceTypes.AI_REQUEST.equals(event.type());
    }

    private boolean isAnswerWithoutRequest(AttemptEvent event, Set<String> requested) {
        if (!AiEvidenceTypes.AI_RESPONSE.equals(event.type())) {
            return false;
        }
        JsonNode payload = read(event.payload());
        return payload != null && payload.has("turnId") && !requested.contains(payload.path(INTERACTION_KEY).asString(""));
    }

    private List<TutorEvaluationSnapshot.ReturnedBlock> blocks(JsonNode answer) {
        List<TutorEvaluationSnapshot.ReturnedBlock> blocks = new ArrayList<>();
        if (answer != null) {
            for (JsonNode fragment : answer.path("codeFragments")) {
                blocks.add(new TutorEvaluationSnapshot.ReturnedBlock(fragment.path("fingerprint").asString(""),
                        fragment.path("normalizedFingerprint").asString(null), fragment.path("lines").asInt(0)));
            }
        }
        return blocks.isEmpty() ? null : blocks;
    }

    private List<TutorEvaluationSnapshot.Action> actions(List<AgentEditAnalysis.ToolCall> calls,
            Map<UUID, String> classes, Instant from, Instant until) {
        List<TutorEvaluationSnapshot.Action> actions = new ArrayList<>();
        for (AgentEditAnalysis.ToolCall call : calls) {
            if (!call.at().isBefore(from) && call.at().isBefore(until)) {
                actions.add(new TutorEvaluationSnapshot.Action(call.toolName(), blankToNull(call.path()), call.at(),
                        call.allowed(), classes.get(call.eventId())));
            }
        }
        return actions.isEmpty() ? null : actions;
    }

    private static String profileOf(JsonNode payload) {
        if (payload == null) {
            return "tutor";
        }
        String explicit = payload.path("profile").asString("");
        String policy = payload.path("aiPolicy").asString("");
        if (!explicit.isBlank()) {
            return explicit;
        }
        return "AGENT".equals(policy) ? "agent" : "ASSISTED".equals(policy) ? "ask" : "tutor";
    }

    private static UUID identity(String key) {
        try {
            return UUID.fromString(key);
        } catch (IllegalArgumentException notUuid) {
            return UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8));
        }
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
