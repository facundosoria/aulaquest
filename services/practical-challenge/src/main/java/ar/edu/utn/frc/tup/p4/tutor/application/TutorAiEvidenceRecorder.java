package ar.edu.utn.frc.tup.p4.tutor.application;

import ar.edu.utn.frc.tup.p4.tutor.domain.AiIntentClassifier;
import ar.edu.utn.frc.tup.p4.tutor.domain.AiRequestEvidence;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorAiEventSink;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorInteractionOutcome;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessage;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorState;

import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Component;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.util.List;
import java.util.UUID;

/**
 * Records the tutor and assistant exchange as attested AI events (AIP-004, AIP-005, CON-106): the
 * request before the upstream call and its single outcome after. The request is
 * fail-closed — a caller must not reach the provider when it cannot be stored — while
 * an outcome that cannot be stored is logged and never hides a delivered answer. A
 * request without an assessment session (legacy flow) records nothing.
 *
 * <p>{@code AI_REQUEST} and {@code AI_RESPONSE} are payload version 2 (contract 08): the request carries the
 * policy, the attempt mode, the hint step, the intent, the client and, for the assistant, the initiator and
 * the context files as path and hash; the response carries the client and, for the assistant, the code
 * fingerprints and the token counts. Payload keys keep the camelCase event convention.
 */
@Slf4j
@Component
@SuppressWarnings({"PMD.AvoidDuplicateLiterals", "PMD.CommentSize"})
public class TutorAiEvidenceRecorder {

    /** Request event type. */
    public static final String AI_REQUEST = "AI_REQUEST";

    /** Response event type. */
    public static final String AI_RESPONSE = "AI_RESPONSE";

    /** Rejection event type. */
    static final String AI_REJECTED = "AI_REJECTED";

    /** Reason code of a quota rejection (CON-106). */
    static final String LIMIT = "LIMIT";

    /** Reason code of every other upstream failure (CON-106). */
    static final String UPSTREAM_ERROR = "UPSTREAM_ERROR";

    /** Payload schema version of {@code AI_REQUEST} and {@code AI_RESPONSE} since the levelled assistance. */
    public static final int AI_PAYLOAD_VERSION = 2;

    /** State of an assistant answer, as contract 08 spells it. */
    private static final String ANSWERED = "ANSWERED";

    /** Value of {@code handledBy} for an answer the platform guard gave without calling a model. */
    private static final String LOCAL_GUARD = "LOCAL_GUARD";

    /** Payload schema version of the rejection, which did not change. */
    private static final int FIRST_VERSION = 1;

    /** Attested record of the AI events. */
    private final TutorAiEventSink sink;

    /**
     * Creates the recorder.
     * @param eventSink attested record of the AI events
     */
    public TutorAiEvidenceRecorder(TutorAiEventSink eventSink) {
        this.sink = eventSink;
    }

    /**
     * Appends the request evidence before the upstream call (AIP-004). A failure
     * propagates: the provider must not be reached without stored request evidence.
     * @param sessionId the assessment session, or null for a legacy request
     * @param interactionKey the stable identity shared with the outcome
     * @param clientRequestId the desktop request identity, or null
     * @param message the question sent upstream
     * @param meta policy, mode, hint step, intent, client and, for the assistant, initiator and context files
     */
    public void recordRequest(UUID sessionId, UUID interactionKey, UUID clientRequestId, String message,
            AiRequestEvidence meta) {
        if (sessionId == null) {
            return;
        }
        ObjectNode payload = JsonNodeFactory.instance.objectNode();
        if (clientRequestId != null) {
            payload.put("clientRequestId", clientRequestId.toString());
        }
        payload.put("interactionKey", interactionKey.toString());
        putIfPresent(payload, "message", message);
        payload.put("aiPolicy", meta.aiPolicy());
        payload.put("attemptMode", meta.attemptMode());
        if (meta.hintStep() != null) {
            payload.put("hintStep", meta.hintStep().intValue());
        }
        payload.put("intentLabel", meta.intentLabel());
        payload.put("client", meta.client());
        if (meta.initiator() != null) {
            payload.put("initiator", meta.initiator());
        }
        if (meta.contextFiles() != null && !meta.contextFiles().isEmpty()) {
            ArrayNode files = payload.putArray("contextFiles");
            for (AiRequestEvidence.ContextFile file : meta.contextFiles()) {
                files.addObject().put("path", file.path()).put("sha256", file.sha256());
            }
        }
        putEditorContext(payload, meta.editorContext());
        if (meta.continuation() != null) {
            if (meta.turnId() == null) {
                payload.putNull("turnId");
            } else {
                payload.put("turnId", meta.turnId().toString());
            }
            payload.put("continuation", meta.continuation().booleanValue());
        }
        sink.append(sessionId, AI_REQUEST, AI_PAYLOAD_VERSION, payload);
    }

    /**
     * Appends the validated provider outcome (AIP-005). A failure is logged, never
     * thrown: the answer and the ledger row are already final.
     * @param sessionId the assessment session, or null for a legacy request
     * @param interactionKey the stable identity shared with the request
     * @param state the provider state
     * @param message the provider text
     * @param conversationId the provider conversation
     * @param latencyMs the upstream call duration in milliseconds
     * @param client {@code tutor-extension} or {@code copilot}
     */
    public void recordResponse(UUID sessionId, UUID interactionKey, TutorState state, String message,
            String conversationId, long latencyMs, String client) {
        recordResponse(sessionId, interactionKey, new TutorMessage(message, state, conversationId), latencyMs, client);
    }

    /**
     * Appends the validated provider outcome with the tokens the model spent (AIP-005).
     * A failure is logged, never thrown.
     * @param sessionId the assessment session, or null for a legacy request
     * @param interactionKey the stable identity shared with the request
     * @param response the provider answer: state, text, conversation and the tokens of the turn, if reported
     * @param latencyMs the upstream call duration in milliseconds
     * @param client {@code tutor-extension} or {@code copilot}
     */
    public void recordResponse(UUID sessionId, UUID interactionKey, TutorMessage response, long latencyMs,
            String client) {
        if (sessionId == null) {
            return;
        }
        ObjectNode payload = JsonNodeFactory.instance.objectNode()
                .put("interactionKey", interactionKey.toString())
                .put("state", response.state().toWire())
                .put("message", response.message())
                .put("conversationId", response.conversationId())
                .put("latencyMs", latencyMs)
                .put("client", client);
        TutorMessage.Usage usage = response.usage();
        if (usage != null) {
            payload.put("promptTokens", usage.promptTokens()).put("completionTokens", usage.completionTokens());
        }
        appendOutcome(sessionId, AI_RESPONSE, AI_PAYLOAD_VERSION, payload);
    }

    /**
     * Appends the outcome of an assistant step: the answer with the fingerprints of its code and the tokens,
     * plus what the llm service reported about the step: the intent it classified and the cut its output filter
     * made, who answered, the keys it skipped to decide the turn and the status of the intent classifier. Each is
     * stored only when it came; {@code skippedKeys} holds the provider and the reason of each key, never the key
     * nor its mask. A failure is logged, never thrown.
     * @param sessionId the assessment session
     * @param interactionKey the stable identity shared with the request
     * @param answer the text of the answer, its latency and the fingerprints of its code
     * @param usage the tokens of the step
     * @param labels intent and guard action reported by the llm service
     * @param answerer who answered and how the turn was decided
     */
    public void recordAssistantResponse(UUID sessionId, UUID interactionKey, AssistantAnswer answer,
            TokenUsage usage, ResponseLabels labels, Answerer answerer) {
        recordAssistantResponse(sessionId, interactionKey, null, answer, usage, labels, answerer);
    }

    /**
     * Appends the outcome of an assistant step of an agent turn, naming the turn it belongs to. A failure is
     * logged, never thrown.
     * @param sessionId the assessment session
     * @param interactionKey the stable identity shared with the request
     * @param turnId the turn the step belongs to, or null
     * @param answer the text of the answer, its latency and the fingerprints of its code
     * @param usage the tokens of the step
     * @param labels intent and guard action reported by the llm service
     * @param answerer who answered and how the turn was decided
     */
    public void recordAssistantResponse(UUID sessionId, UUID interactionKey, UUID turnId, AssistantAnswer answer,
            TokenUsage usage, ResponseLabels labels, Answerer answerer) {
        ObjectNode payload = JsonNodeFactory.instance.objectNode()
                .put("interactionKey", interactionKey.toString())
                .put("state", ANSWERED)
                .put("conversationId", sessionId.toString())
                .put("latencyMs", answer.latencyMs())
                .put("client", AiRequestEvidence.CLIENT_ASSISTANT);
        putIfPresent(payload, "message", answer.message());
        if (!answer.fragments().isEmpty()) {
            ArrayNode array = payload.putArray("codeFragments");
            for (CodeFragment fragment : answer.fragments()) {
                array.addObject().put("fingerprint", fragment.fingerprint())
                        .put("normalizedFingerprint", fragment.normalizedFingerprint()).put("lines", fragment.lines());
            }
        }
        payload.put("promptTokens", usage.promptTokens()).put("completionTokens", usage.completionTokens());
        if (turnId != null) {
            payload.put("turnId", turnId.toString());
            putIfPresent(payload, "stepId", answer.stepId());
            if (answer.continuation()) {
                payload.put("continuation", true);
            }
        }
        if (usage.cachedTokens() > 0) {
            payload.put("cachedTokens", usage.cachedTokens());
        }
        labels.applyTo(payload);
        putIfPresent(payload, "provider", answerer.provider());
        putIfPresent(payload, "model", answerer.model());
        putIfPresent(payload, "credentialScope", answerer.credentialScope());
        if (answerer.skippedKeys() != null && !answerer.skippedKeys().isEmpty()) {
            ArrayNode skipped = payload.putArray("skippedKeys");
            for (SkippedKey key : answerer.skippedKeys()) {
                skipped.addObject().put("provider", key.provider()).put("reason", key.reason());
            }
        }
        putIfPresent(payload, "classifierStatus", answerer.classifierStatus());
        if (isLocalGuard(labels, answerer)) {
            payload.put("handledBy", LOCAL_GUARD);
        }
        appendOutcome(sessionId, AI_RESPONSE, AI_PAYLOAD_VERSION, payload);
    }

    /**
     * Appends the local rejection of an attempted exchange (AIP-005): {@code LIMIT}
     * for a quota rejection and {@code UPSTREAM_ERROR} for every other failure. A
     * failure is logged, never thrown.
     * @param sessionId the assessment session, or null for a legacy request
     * @param interactionKey the stable identity shared with the request
     * @param outcome the local failure classification
     */
    public void recordRejected(UUID sessionId, UUID interactionKey, TutorInteractionOutcome outcome) {
        if (sessionId == null) {
            return;
        }
        ObjectNode payload = JsonNodeFactory.instance.objectNode()
                .put("interactionKey", interactionKey.toString())
                .put("reasonCode", outcome == TutorInteractionOutcome.QUOTA_REJECTED ? LIMIT : UPSTREAM_ERROR);
        appendOutcome(sessionId, AI_REJECTED, FIRST_VERSION, payload);
    }

    /**
     * Appends the rejection of an assistant step with its reason code. A failure is logged, never thrown.
     * @param sessionId the assessment session
     * @param interactionKey the stable identity shared with the request
     * @param quota true for a quota rejection, false for every other upstream failure
     */
    public void recordAssistantRejected(UUID sessionId, UUID interactionKey, boolean quota) {
        ObjectNode payload = JsonNodeFactory.instance.objectNode()
                .put("interactionKey", interactionKey.toString())
                .put("reasonCode", quota ? LIMIT : UPSTREAM_ERROR);
        appendOutcome(sessionId, AI_REJECTED, FIRST_VERSION, payload);
    }

    // The facts of the editor block, never its content; nothing is written when the message had none.
    private static void putEditorContext(ObjectNode payload, AiRequestEvidence.EditorContext editor) {
        if (editor == null) {
            return;
        }
        ObjectNode node = payload.putObject("editorContext").put("activePath", editor.activePath());
        if (editor.line() != null) {
            node.put("line", editor.line().intValue());
        }
        node.put("neighbourFiles", editor.neighbourFiles());
        if (editor.contentSha256() != null) {
            node.put("contentSha256", editor.contentSha256()).put("contentLines", editor.contentLines().intValue());
        }
    }

    // An off-topic answer comes from the own guard of the platform, so no provider or model answered it.
    private static boolean isLocalGuard(ResponseLabels labels, Answerer answerer) {
        return AiIntentClassifier.OFF_TOPIC.equals(labels.intentLabel())
                && (answerer.provider() == null || answerer.provider().isBlank())
                && (answerer.model() == null || answerer.model().isBlank());
    }

    private static void putIfPresent(ObjectNode payload, String name, String value) {
        if (value != null && !value.isBlank()) {
            payload.put(name, value);
        }
    }

    private void appendOutcome(UUID sessionId, String type, int version, ObjectNode payload) {
        try {
            sink.append(sessionId, type, version, payload);
        } catch (RuntimeException failure) {
            log.error("AI evidence {} of session {} could not be appended: {}", type, sessionId,
                    failure.getClass().getSimpleName());
        }
    }

    /**
     * Fingerprints of one code block of an assistant answer. The code itself is never stored.
     * @param fingerprint hash of the block
     * @param normalizedFingerprint hash of the block after whitespace and identifier normalisation
     * @param lines number of lines
     */
    public record CodeFragment(String fingerprint, String normalizedFingerprint, int lines) {
    }

    /**
     * Tokens an assistant step spent.
     * @param promptTokens tokens of the prompt
     * @param completionTokens tokens of the completion
     * @param cachedTokens tokens of the prompt served from the provider cache, 0 when unknown
     */
    public record TokenUsage(long promptTokens, long completionTokens, long cachedTokens) {
    }

    /**
     * The answer of an assistant step as it is recorded.
     * @param message the assistant text
     * @param latencyMs the upstream call duration in milliseconds
     * @param stepId step the answer belongs to, or null
     * @param continuation true for a step after the first of a turn, which has no request of its own
     * @param fragments fingerprints of the code blocks of the answer
     */
    public record AssistantAnswer(String message, long latencyMs, String stepId, boolean continuation,
            List<CodeFragment> fragments) {

        /**
         * Creates the answer of a step that is not part of a turn.
         * @param text the assistant text
         * @param latency the upstream call duration in milliseconds
         * @param blocks fingerprints of the code blocks of the answer
         */
        public AssistantAnswer(String text, long latency, List<CodeFragment> blocks) {
            this(text, latency, null, false, blocks);
        }
    }

    /**
     * Who answered an assistant step and how the turn was decided. Every member is optional: a member the llm
     * service did not report is not recorded.
     * @param provider provider that answered, or null
     * @param model model that answered, or null
     * @param credentialScope {@code SYSTEM}, {@code COURSE} or {@code STUDENT}, or null
     * @param skippedKeys keys skipped for this turn, or null
     * @param classifierStatus {@code OK}, {@code UNAVAILABLE} or {@code UNREADABLE}, or null
     */
    public record Answerer(String provider, String model, String credentialScope, List<SkippedKey> skippedKeys,
            String classifierStatus) {
    }

    /**
     * A student key the llm service skipped. Only the provider and the reason are recorded.
     * @param provider provider of the skipped key
     * @param reason why it was skipped
     */
    public record SkippedKey(String provider, String reason) {
    }

    /**
     * What the llm service reported about a step besides its text; each value is null when it did not come.
     * @param intentLabel the intent the llm service classified
     * @param guardAction the cut the output filter made: NONE, TRIMMED or SOLUTION_HIDDEN
     */
    public record ResponseLabels(String intentLabel, String guardAction) {

        /** No label reported. */
        public static final ResponseLabels NONE = new ResponseLabels(null, null);

        /**
         * Writes the labels that came into an AI_RESPONSE payload.
         * @param payload the payload being built
         */
        void applyTo(ObjectNode payload) {
            if (intentLabel != null && !intentLabel.isBlank()) {
                payload.put("intentLabel", intentLabel);
            }
            if (guardAction != null && !guardAction.isBlank()) {
                payload.put("guardAction", guardAction);
            }
        }
    }
}
