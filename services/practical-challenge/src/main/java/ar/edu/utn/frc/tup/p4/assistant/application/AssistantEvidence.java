package ar.edu.utn.frc.tup.p4.assistant.application;

import ar.edu.utn.frc.tup.p4.assessment.contract.AiEvidenceTypes;
import ar.edu.utn.frc.tup.p4.assistant.domain.AssistantStepStore;
import ar.edu.utn.frc.tup.p4.tutor.domain.AiRequestEvidence;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorAiEventSink;

import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Component;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Writes the server events of the assistant flow that are not {@code AI_REQUEST}/{@code AI_RESPONSE} (those go
 * through {@code TutorAiEvidenceRecorder}): {@code AI_POLICY_DENIED}, {@code AI_TOOL_CALL} and
 * {@code AI_TURN_FINISHED}, with the payloads of contract 08. Payload keys are camelCase, the event convention. A
 * failed append is logged and never hides the decision that was taken.
 */
@Slf4j
@Component
@SuppressWarnings("PMD.CommentSize")
public class AssistantEvidence {

    /** Event type: the policy refused a request, a tool or an argument. */
    public static final String AI_POLICY_DENIED = "AI_POLICY_DENIED";

    /** Event type: a tool the model asked for. */
    public static final String AI_TOOL_CALL = "AI_TOOL_CALL";

    /** Event type: an agent turn ended. */
    public static final String AI_TURN_FINISHED = "AI_TURN_FINISHED";

    /** Payload key of the name of the tool. */
    private static final String TOOL_NAME = "toolName";

    /** Reason of a step cut by the token cap of its level. */
    public static final String TOKEN_CAP = "TOKEN_CAP";

    /** Reason of a SOCRATIC_TUTOR step cut because the intent classifier was unavailable. */
    public static final String CLASSIFIER_UNAVAILABLE = "ASSISTANT_CLASSIFIER_UNAVAILABLE";

    /** Reason of a turn that ended normally. */
    public static final String END = "end";

    /** Reason of a turn that reached its token or time cap. */
    public static final String CAP = "cap";

    /** Reason of a turn the client cancelled. */
    public static final String CANCELLED = "cancelled";

    /** Reason of a turn that failed. */
    public static final String ERROR = "error";

    /** Attested record of the AI events. */
    private final TutorAiEventSink sink;

    /**
     * Creates the recorder.
     * @param eventSink attested record of the AI events
     */
    public AssistantEvidence(TutorAiEventSink eventSink) {
        this.sink = eventSink;
    }

    /**
     * Records that the policy refused something.
     * @param sessionId session
     * @param aiPolicy policy of the attempt
     * @param reason POLICY_NONE, POLICY_SOCRATIC, TOOL_NOT_ALLOWED, ARGUMENT_REJECTED, TURN_CAP or
     *     TURN_BUDGET (the last one when the turn budget of the attempt is used up)
     * @param toolName the tool involved, or null
     */
    public void denied(UUID sessionId, String aiPolicy, String reason, String toolName) {
        ObjectNode payload = JsonNodeFactory.instance.objectNode().put("aiPolicy", aiPolicy).put("reason", reason)
                .put("client", AiRequestEvidence.CLIENT_ASSISTANT);
        if (toolName == null) {
            payload.putNull(TOOL_NAME);
        } else {
            payload.put(TOOL_NAME, toolName);
        }
        append(sessionId, AI_POLICY_DENIED, payload);
    }

    /**
     * Records that a step was cut: the token cap of the level was reached ({@code TOKEN_CAP}) or the classifier of
     * the SOCRATIC_TUTOR level was unavailable ({@code ASSISTANT_CLASSIFIER_UNAVAILABLE}). Nothing else is stored.
     * @param sessionId session
     * @param block what cut the step
     */
    public void blocked(UUID sessionId, Block block) {
        ObjectNode payload = JsonNodeFactory.instance.objectNode().put("aiPolicy", block.assistance())
                .put("reason", block.reason()).put("client", AiRequestEvidence.CLIENT_ASSISTANT);
        payload.putNull(TOOL_NAME);
        payload.put("assistance", block.assistance());
        if (block.usedTokens() != null) {
            payload.put("usedTokens", block.usedTokens().longValue());
        }
        if (block.capTokens() != null) {
            payload.put("capTokens", block.capTokens().longValue());
        }
        if (block.classifierStatus() != null) {
            payload.put("classifierStatus", block.classifierStatus());
        }
        append(sessionId, AI_POLICY_DENIED, payload);
    }

    /**
     * Records a tool the model asked for.
     * @param sessionId session
     * @param stepId step
     * @param turnId turn, or null
     * @param tool what was asked
     * @param allowed whether the policy let it through
     */
    public void toolCall(UUID sessionId, String stepId, UUID turnId, ToolEvidence tool, boolean allowed) {
        ObjectNode payload = JsonNodeFactory.instance.objectNode().put("stepId", stepId);
        if (turnId != null) {
            payload.put("turnId", turnId.toString());
        }
        putText(payload, "toolCallId", tool.toolCallId());
        String kind = kindOf(tool.toolName());
        payload.put(TOOL_NAME, tool.toolName()).put("kind", kind).put("allowed", allowed);
        switch (kind) {
            case AiEvidenceTypes.KIND_READ, AiEvidenceTypes.KIND_LIST -> putText(payload, "path", tool.path());
            case AiEvidenceTypes.KIND_EDIT -> {
                putText(payload, "path", tool.path());
                putText(payload, "patchSha256", tool.patchSha256());
                payload.put("linesAdded", tool.linesAdded()).put("linesRemoved", tool.linesRemoved());
                putText(payload, "patch", tool.patch());
                if (tool.patchTruncated()) {
                    payload.put("patchTruncated", true);
                }
                ArrayNode fingerprints = payload.putArray("fingerprints");
                tool.fingerprints().forEach(fingerprints::add);
            }
            case AiEvidenceTypes.KIND_COMMAND -> putText(payload, "command", tool.command());
            default -> {
                // The other tools carry no fact beyond their name.
            }
        }
        append(sessionId, AI_TOOL_CALL, payload);
    }

    /**
     * What a tool does, from its name.
     * @param toolName name the model used
     * @return {@code READ}, {@code LIST}, {@code EDIT}, {@code COMMAND} or {@code OTHER}
     */
    public static String kindOf(String toolName) {
        return AiEvidenceTypes.kindOf(toolName);
    }

    /**
     * Records the end of an agent turn, from the counters stored for it.
     * @param sessionId session
     * @param turnId turn
     * @param turn counters of the turn
     * @param now the moment it ended
     * @param reason end, cap, cancelled or error
     */
    public void turnFinished(UUID sessionId, UUID turnId, AssistantStepStore.Turn turn, Instant now,
            String reason) {
        ObjectNode payload = JsonNodeFactory.instance.objectNode().put("turnId", turnId.toString())
                .put("steps", turn.steps()).put("toolCalls", turn.toolCalls())
                .put("promptTokens", turn.promptTokens() + turn.completionTokens() == 0 ? turn.tokens()
                        : turn.promptTokens())
                .put("completionTokens", turn.completionTokens())
                .put("durationMs", Math.max(0L, Duration.between(turn.startedAt(), now).toMillis()))
                .put("reason", reason);
        if (turn.cachedTokens() > 0) {
            payload.put("cachedTokens", turn.cachedTokens());
        }
        append(sessionId, AI_TURN_FINISHED, payload);
    }

    private static void putText(ObjectNode payload, String key, String value) {
        if (value != null && !value.isEmpty()) {
            payload.put(key, value);
        }
    }

    private void append(UUID sessionId, String type, ObjectNode payload) {
        try {
            sink.append(sessionId, type, payload);
        } catch (RuntimeException failure) {
            log.error("AI evidence {} of session {} could not be appended: {}", type, sessionId,
                    failure.getClass().getSimpleName());
        }
    }

    /**
     * What stopped a step before an answer.
     *
     * @param reason {@code TOKEN_CAP} or {@code ASSISTANT_CLASSIFIER_UNAVAILABLE}
     * @param assistance level of the step: SOCRATIC_TUTOR, ASSISTED or AGENT
     * @param usedTokens tokens the attempt had spent when the cap cut it, or null
     * @param capTokens token cap of the level, or null
     * @param classifierStatus classifier status the block implies, or null
     */
    public record Block(String reason, String assistance, Long usedTokens, Long capTokens, String classifierStatus) {
    }

    /**
     * What an {@code AI_TOOL_CALL} records about a tool call.
     *
     * @param toolCallId identity the model gave the call, or null
     * @param toolName tool
     * @param path file involved, or null
     * @param patchSha256 hash of the patch text, or null
     * @param linesAdded lines the patch adds
     * @param linesRemoved lines the patch removes
     * @param fingerprints hashes of the text the call writes
     * @param patch unified diff of {@code apply_patch} or content of {@code create_file}, with secrets redacted and
     *     cut to the configured length; null for the other tools
     * @param patchTruncated whether {@code patch} was cut
     * @param command command of {@code run_in_terminal}, with secrets redacted; null for the other tools
     */
    public record ToolEvidence(String toolCallId, String toolName, String path, String patchSha256, int linesAdded, int linesRemoved,
            List<String> fingerprints, String patch, boolean patchTruncated, String command) {
    }
}
