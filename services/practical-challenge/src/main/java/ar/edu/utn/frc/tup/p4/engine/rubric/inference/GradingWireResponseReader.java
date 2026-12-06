package ar.edu.utn.frc.tup.p4.engine.rubric.inference;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Maps one peer answer to a local inference outcome.
 *
 * <p>The mapping is deliberately conservative: only an explicit completion is parsed as
 * usable output, only explicitly predispatch failures are reported as "not dispatched", and
 * everything else stays uncertain so the same operation is reconciled instead of re-sent.
 * Peer states are read as data, never as an authorization to grade or publish.
 */
@org.springframework.stereotype.Component
@SuppressWarnings({"PMD.CommentSize", "PMD.PreserveStackTrace",
        "PMD.AvoidThrowingNewInstanceOfSameException", "PMD.AvoidLiteralsInIfCondition",
        "PMD.CognitiveComplexity"})
public final class GradingWireResponseReader {

    /** Strict codec: unknown members are not silently ignored at the top level. */
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY).build();

    /** Peer states that mean the operation exists but no result is available yet. */
    private static final Set<String> PENDING_STATES = Set.of("ACCEPTED", "RUNNING", "WAITING", "DISPATCHED");

    /** Peer failure reason of an answer that did not satisfy the response schema. */
    public static final String SCHEMA_INVALID = "SCHEMA_INVALID";

    /** Policy causes for which the peer holds an operation in WAITING until {@code ai_hold_until}. */
    private static final Set<String> WAITING_REASONS = Set.of("TEACHER_KEY_UNAVAILABLE",
            "FUNCTION_REQUIRES_TEACHER_KEY", "FUNCTION_OFF");

    /** Outcome code of a request the peer refused as too large; the same bytes can never succeed. */
    public static final String REQUEST_TOO_LARGE = "REQUEST_TOO_LARGE";

    /** States that explicitly mean no provider call happened. */
    private static final Set<String> NOT_DISPATCHED_ERRORS = Set.of("validation_error", "unauthorized", "forbidden",
            "ai_disabled", "evaluator_disabled", "unsupported_response_schema", "model_unavailable",
            "course_mode_unavailable");

    /** Peer refusal of an exhausted budget: no provider call happened, but sending the same request cannot help soon. */
    private static final String BUDGET_EXHAUSTED_ERROR = "budget_exhausted";

    /** Outcome code of an exhausted budget, whether refused on accept or reported by the receipt. */
    public static final String BUDGET_EXHAUSTED = "BUDGET_EXHAUSTED";

    /**
     * Documented size refusals of the inference contract (413 {@code payload_too_large}, 422
     * {@code context_limit_exceeded}): an explicit failure, never a reason to send the same bytes again.
     */
    private static final Set<String> TOO_LARGE_ERRORS = Set.of("payload_too_large", "context_limit_exceeded");

    /** Successful completion. */
    private static final int HTTP_OK = 200;
    /** Accepted or still running operation. */
    private static final int HTTP_ACCEPTED = 202;
    /** Conflict, including an operation already in progress. */
    private static final int HTTP_CONFLICT = 409;
    /** Too many requests. */
    private static final int HTTP_TOO_MANY_REQUESTS = 429;
    /** Server-side error range start. */
    private static final int SERVER_ERROR = 500;

    /** Credential scopes the peer reports. */
    private static final Set<String> CREDENTIAL_SCOPES = Set.of("PERSONAL", "ORGANIZATION");
    /** Longest model identity retained. */
    private static final int MODEL_ID_LENGTH = 128;

    /** Existing strict reader for the generated text, not a transport concern. */
    private final GradingModelOutputReader outputReader;
    /** Receives each cosmetic fix the tolerant v6 reader applied to an answer that was read, to count it. */
    private final Consumer<GradingOutputNormalizer.Normalization> onNormalized;

    /** Creates a reader over the strict output parser that does not report normalizations. */
    public GradingWireResponseReader() {
        this(new GradingModelOutputReader());
    }

    /**
     * Creates the production reader, which counts every normalization of the tolerant v6 reader.
     * @param metrics bounded counters of the AI grading resilience
     */
    @org.springframework.beans.factory.annotation.Autowired
    public GradingWireResponseReader(GradingAiMetrics metrics) {
        this(new GradingModelOutputReader(), fix -> metrics.normalized(fix.name()));
    }

    /**
     * Creates a reader over an explicit output parser that does not report normalizations.
     * @param outputs strict model-output parser
     */
    public GradingWireResponseReader(GradingModelOutputReader outputs) {
        this(outputs, fix -> { });
    }

    /**
     * Creates a reader over an explicit output parser and a listener of the normalizations it applies.
     * @param outputs strict model-output parser
     * @param normalized listener called once per fix of an answer that was read, never with model text
     */
    public GradingWireResponseReader(GradingModelOutputReader outputs,
            Consumer<GradingOutputNormalizer.Normalization> normalized) {
        this.outputReader = outputs;
        this.onNormalized = normalized;
    }

    /**
     * Maps a transport answer for a retained request.
     * @param request original retained input
     * @param requestSha256 hash of the exact request bytes sent
     * @param response transport answer
     * @return a completed output, a confirmed non-dispatch, or an uncertain outcome
     */
    public GradingInferencePort.Outcome read(GradingInferenceRequest request, String requestSha256,
            LlmInferenceTransport.Response response) {
        return read(request, request == null ? null : request.inferenceId(), requestSha256, response);
    }

    /**
     * Maps a transport answer for a retained request sent under an explicit wire identity.
     * @param request original retained input
     * @param wireInferenceId identity the call travelled under, equal to the ledger one on the first attempt
     * @param requestSha256 hash of the exact request bytes sent
     * @param response transport answer
     * @return a completed output, a confirmed non-dispatch, or an uncertain outcome
     */
    public GradingInferencePort.Outcome read(GradingInferenceRequest request, UUID wireInferenceId, String requestSha256,
            LlmInferenceTransport.Response response) {
        if (request == null || response == null) {
            throw new IllegalArgumentException("A retained request and a transport response are required");
        }
        if (response.status() == HTTP_OK) {
            return completed(request, wireInferenceId, requestSha256, response.body());
        }
        if (response.status() == HTTP_ACCEPTED) {
            return new GradingInferencePort.Unknown(true);
        }
        String error = errorOf(response.body());
        if (error != null && TOO_LARGE_ERRORS.contains(error)) {
            return new GradingInferencePort.Failed(REQUEST_TOO_LARGE);
        }
        if (BUDGET_EXHAUSTED_ERROR.equals(error)) {
            return new GradingInferencePort.Failed(BUDGET_EXHAUSTED);
        }
        if (error != null && NOT_DISPATCHED_ERRORS.contains(error)) {
            return new GradingInferencePort.NotDispatched();
        }
        if (response.status() == HTTP_CONFLICT || response.status() == HTTP_TOO_MANY_REQUESTS || response.status() >= SERVER_ERROR) {
            return new GradingInferencePort.Unknown();
        }
        return new GradingInferencePort.Unknown();
    }

    private GradingInferencePort.Outcome completed(GradingInferenceRequest request, UUID wireInferenceId,
            String requestSha256, String body) {
        if (body == null || body.isBlank()) {
            throw new IllegalArgumentException("A completed answer must carry a receipt");
        }
        JsonNode root = JSON.readTree(body);
        UUID inferenceId = uuid(root.path("inference_id"));
        if (!root.path("contract_version").isIntegralNumber() || root.path("contract_version").asInt() != 1
                || !wireInferenceId.equals(inferenceId)
                || requestSha256 == null || !requestSha256.equals(text(root.path("request_sha256")))) {
            throw new IllegalArgumentException("The receipt does not belong to the retained inference");
        }
        String status = text(root.path("status"));
        if ("WAITING".equals(status)) {
            return waiting(root);
        }
        if (status != null && PENDING_STATES.contains(status)) {
            return new GradingInferencePort.Unknown(true);
        }
        if ("CANCELLED".equals(status)) {
            return new GradingInferencePort.Failed("PEER_CANCELLED");
        }
        if ("FAILED".equals(status)) {
            String reason = failureReason(root);
            if (SCHEMA_INVALID.equals(reason)) {
                var tolerant = tolerantRead(request, root);
                return tolerant != null ? tolerant : new GradingInferencePort.Failed(reason,
                        GradingSchemaRepair.sanitize(output(root).path("schema_errors")));
            }
            return new GradingInferencePort.Failed(reason);
        }
        if (!"COMPLETED".equals(status)) {
            return new GradingInferencePort.Unknown();
        }
        String output = text(output(root).path("raw_text"));
        if (!output(root).path("schema_valid").isBoolean()) {
            throw new IllegalArgumentException("The receipt does not describe its schema validation");
        }
        if (!output(root).path("schema_valid").asBoolean()) {
            var tolerant = tolerantRead(request, root);
            return tolerant != null ? tolerant : new GradingInferencePort.Failed("INVALID_RESPONSE");
        }
        try {
            return readOutput(request, output).withCredential(credentialOf(root));
        } catch (IllegalArgumentException invalidOutput) {
            return new GradingInferencePort.Failed("INVALID_RESPONSE");
        }
    }

    private static JsonNode output(JsonNode root) {
        return root.path("output");
    }

    /**
     * Gives the tolerant v6 reader a chance on an answer the peer flagged as schema-invalid. The peer validates the
     * reply before this service sees it, so a cosmetic difference it rejects (text around the JSON, a decimal or
     * quoted score, a criterion identifier in another case) would otherwise never reach the tolerant reader. Earlier
     * templates keep their strict behavior, and an answer that is really broken stays a failure.
     * @param request original retained input
     * @param root receipt of the operation
     * @return the completed output with its credential, or null when the template is not v6 or the answer is unreadable
     */
    private GradingInferencePort.Completed tolerantRead(GradingInferenceRequest request, JsonNode root) {
        String raw = text(output(root).path("raw_text"));
        if (raw == null || !GradingPromptRenderer.STRUCTURED_FEEDBACK_TEMPLATE
                .equals(request.selection().rubric().promptTemplateVersion())) {
            return null;
        }
        try {
            return readOutput(request, raw).withCredential(credentialOf(root));
        } catch (IllegalArgumentException unreadable) {
            return null;
        }
    }

    /**
     * Reads the generated text and, only when it was read, reports the normalizations that were applied to it.
     * @param request original retained input
     * @param text generated text of the receipt
     * @return the checked output
     * @throws IllegalArgumentException when the text cannot be read
     */
    private GradingInferencePort.Completed readOutput(GradingInferenceRequest request, String text) {
        List<GradingOutputNormalizer.Normalization> fixes = new ArrayList<>();
        var read = outputReader.read(request, request.inferenceId(), request.payloadHash(), text, fixes::add);
        fixes.forEach(onNormalized);
        return read;
    }

    /**
     * Reads a WAITING receipt; a known policy cause with a valid limit is a wait by policy, anything else is plain pending.
     * @param root receipt of the operation
     * @return pending outcome, with the policy cause and its limit when the peer reported both
     */
    private static GradingInferencePort.Outcome waiting(JsonNode root) {
        String reason = text(root.path("waiting_reason"));
        String until = text(root.path("ai_hold_until"));
        if (reason == null || until == null || !WAITING_REASONS.contains(reason)) {
            return new GradingInferencePort.Unknown(true);
        }
        try {
            return new GradingInferencePort.Unknown(true, reason, java.time.OffsetDateTime.parse(until).toInstant());
        } catch (java.time.format.DateTimeParseException invalid) {
            return new GradingInferencePort.Unknown(true);
        }
    }

    /**
     * Reads which key graded the attempt. A receipt that does not say, or says something unknown, leaves it empty:
     * the grade never depends on it.
     * @param root receipt of the operation
     * @return the credential, or null when the receipt does not carry a known one
     */
    private static GradingInferencePort.Credential credentialOf(JsonNode root) {
        String scope = text(root.path("credential").path("scope"));
        if (scope == null || !CREDENTIAL_SCOPES.contains(scope)) {
            return null;
        }
        String reason = text(root.path("credential").path("fallback_reason"));
        String model = text(root.path("model").path("model_id"));
        return new GradingInferencePort.Credential(scope,
                reason != null && reason.matches("[A-Z_]{1,32}") ? reason : null,
                model != null && model.length() <= MODEL_ID_LENGTH ? model : null);
    }

    private static String failureReason(JsonNode root) {
        String reason = text(root.path("failure").path("reason"));
        return reason == null || !reason.matches("[A-Z_]{1,32}") ? "PEER_FAILED" : reason;
    }

    private static String errorOf(String body) {
        if (body == null || body.isBlank()) {
            return null;
        }
        try {
            return text(JSON.readTree(body).path("error"));
        } catch (RuntimeException unreadable) {
            return null;
        }
    }

    private static String text(JsonNode node) {
        return node != null && node.isTextual() ? node.asText() : null;
    }

    private static UUID uuid(JsonNode node) {
        String value = text(node);
        if (value == null) {
            throw new IllegalArgumentException("The receipt has no inference identity");
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException invalid) {
            throw new IllegalArgumentException("The receipt has an invalid inference identity");
        }
    }
}
