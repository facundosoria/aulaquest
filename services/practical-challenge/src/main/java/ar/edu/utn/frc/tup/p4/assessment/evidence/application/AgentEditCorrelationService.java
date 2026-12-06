package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.contract.AiEvidenceTypes;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.AgentEditAnalysis;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.AgentEditAnalysis.ClientEvent;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.AgentEditAnalysis.ToolCall;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AiEvidenceProperties;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository.AttemptEvent;

import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads the tool calls and the editor events of an attempt and classifies the agent edits among them with
 * {@link AgentEditAnalyzer}. The signals that look for text with no explanation ask it which events were the agent's own
 * work, so a patch the policy allowed is never reported as a sudden completion, a large insertion or unexplained lines.
 */
@Service
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidInstantiatingObjectsInLoops"})
public class AgentEditCorrelationService {

    /** Payload field with the file a tool call or an event refers to. */
    private static final String PATH = "path";

    /** Read access to the stored evidence. */
    private final AssessmentEventReadRepository events;

    /** Matching windows. */
    private final AiEvidenceProperties properties;

    /** JSON codec of the stored payloads. */
    private final JsonMapper json;

    /**
     * Creates the service.
     * @param eventReadRepository read access to the stored evidence
     * @param aiEvidenceProperties matching windows
     * @param jsonMapper the shared JSON mapper
     */
    public AgentEditCorrelationService(AssessmentEventReadRepository eventReadRepository,
            AiEvidenceProperties aiEvidenceProperties, JsonMapper jsonMapper) {
        this.events = eventReadRepository;
        this.properties = aiEvidenceProperties;
        this.json = jsonMapper;
    }

    /**
     * Classifies the agent edits of an attempt.
     * @param attemptId the attempt
     * @return the analysis, empty when the attempt has no write tool call
     */
    public AgentEditAnalysis analyze(String attemptId) {
        List<ToolCall> calls = toolCalls(events.findAiServerEvents(attemptId));
        if (calls.stream().noneMatch(call -> AgentEditAnalyzer.isWriteTool(call.toolName()))) {
            return AgentEditAnalysis.EMPTY;
        }
        return AgentEditAnalyzer.analyze(calls, clientEvents(events.findAgentClientEvents(attemptId)),
                properties.agentEdit());
    }

    /**
     * Extracts the tool calls from the AI server events.
     * @param serverEvents the AI server events of an attempt
     * @return the tool calls, in the order they were stored
     */
    public List<ToolCall> toolCalls(List<AttemptEvent> serverEvents) {
        List<ToolCall> calls = new ArrayList<>();
        Map<String, Integer> ordinals = new HashMap<>();
        for (AttemptEvent event : serverEvents) {
            JsonNode payload = read(event.payload());
            if (!AiEvidenceTypes.AI_TOOL_CALL.equals(event.type()) || payload == null
                    || payload.path("erased").asBoolean(false)) {
                continue;
            }
            String step = payload.path("stepId").asString("");
            int ordinal = ordinals.merge(step, 1, Integer::sum);
            String explicit = payload.path("toolCallId").asString("");
            List<String> fingerprints = new ArrayList<>();
            payload.path("fingerprints").forEach(node -> fingerprints.add(node.asString("")));
            calls.add(new ToolCall(event.eventId(), event.sessionId(), event.serverTs(), step,
                    payload.path("turnId").asString(""), explicit.isBlank() ? step + "#" + ordinal : explicit,
                    payload.path("toolName").asString(""), payload.path(PATH).asString(""),
                    payload.path("patchSha256").asString(""), payload.path("linesAdded").asInt(0),
                    payload.path("linesRemoved").asInt(0), fingerprints, payload.path("allowed").asBoolean(true),
                    AiEventReading.toolKind(payload), payload.path("command").asString("")));
        }
        return calls;
    }

    /**
     * Extracts the editor events the analysis needs.
     * @param clientEvents the client events of an attempt
     * @return the events with the fields of interest, in the order they were stored
     */
    List<ClientEvent> clientEvents(List<AttemptEvent> clientEvents) {
        List<ClientEvent> result = new ArrayList<>();
        for (AttemptEvent event : clientEvents) {
            JsonNode payload = read(event.payload());
            if (payload == null || payload.path("erased").asBoolean(false)) {
                continue;
            }
            String path = payload.has(PATH) ? payload.path(PATH).asString("") : payload.path("file").asString("");
            String hash = payload.has("textHash") ? payload.path("textHash").asString("")
                    : payload.path("fingerprint").asString("");
            result.add(new ClientEvent(event.eventId(), event.sessionId(), event.seq(), event.serverTs(),
                    event.type(), path, payload.path("op").asString(""), payload.path("linesAdded").asInt(0),
                    payload.path("linesRemoved").asInt(0), hash, payload.path("turnId").asString(null),
                    payload.path("toolCallId").asString(null), payload.path("patchSha256").asString(null),
                    payload.path("resolution").asString(null)));
        }
        return result;
    }

    private JsonNode read(String payload) {
        try {
            return json.readTree(payload);
        } catch (RuntimeException unreadable) {
            return null;
        }
    }
}
