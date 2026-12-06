package ar.edu.utn.frc.tup.p4.engine.rubric.inference;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Transport envelope for one inference request.
 *
 * <p>The exact bytes produced here are retained before dispatch: a retry reuses them
 * instead of rebuilding the body from mutable state. The envelope never contains provider
 * credentials, and the route/authorization are owned by the transport implementation.
 *
 * @param inferenceId retained inference identity, also used as the idempotency key
 * @param payloadHash Practical-owned input fingerprint, never the HTTP-body hash
 * @param templateVersion pinned prompt template identity
 * @param systemInstructions exact retained platform instructions
 * @param inputJson exact retained grading data
 * @param outputSchemaJson exact retained structural schema
 * @param externalReference opaque attempt reference, never student content
 * @param maxOutputTokens requested upper bound, never permission to exceed server policy
 * @param timeoutMillis requested operation deadline
 */
@SuppressWarnings("PMD.CommentSize")
public record GradingWireRequest(java.util.UUID inferenceId, String payloadHash, String templateVersion,
                                 String systemInstructions, String inputJson, String outputSchemaJson,
                                 String externalReference, int maxOutputTokens, int timeoutMillis) {

    /** Transport contract version implemented here. */
    public static final int CONTRACT_VERSION = 1;
    /** Purpose category agreed for solution grading. */
    public static final String PURPOSE = "PRACTICAL_GRADER";

    /** Internal codec; the envelope is data, not a serialized Java record. */
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** Validates the complete envelope before it can be retained or sent. */
    public GradingWireRequest {
        if (inferenceId == null || blank(payloadHash) || blank(templateVersion) || blank(systemInstructions)
                || blank(inputJson) || blank(outputSchemaJson) || maxOutputTokens <= 0 || timeoutMillis <= 0) {
            throw new IllegalArgumentException("A complete inference envelope is required");
        }
    }

    /**
     * Renders the exact entity body. The same request instance always yields the same bytes.
     * @return UTF-8 JSON entity body
     */
    public String toJson() {
        ObjectNode root = JSON.createObjectNode();
        root.put("contract_version", CONTRACT_VERSION);
        root.put("inference_id", inferenceId.toString());
        root.put("purpose", PURPOSE);
        root.put("evaluator_enabled", true);
        if (externalReference != null && !externalReference.isBlank()) {
            root.put("external_reference", externalReference);
        }
        var messages = root.putArray("messages");
        messages.addObject().put("role", "system").put("content", systemInstructions);
        messages.addObject().put("role", "user").put("content", inputJson);
        var format = root.putObject("response_format").put("type", "JSON_SCHEMA");
        format.set("schema", JSON.readTree(outputSchemaJson));
        root.putObject("execution").put("max_output_tokens", maxOutputTokens).put("timeout_ms", timeoutMillis);
        return JSON.writeValueAsString(root);
    }

    /**
     * Hashes the exact UTF-8 bytes of the entity body.
     * @return lowercase SHA-256
     */
    public String bodySha256() {
        return sha256(toJson());
    }

    /**
     * Builds the envelope from the retained prompt of one inference.
     * @param prompt retained rendered prompt
     * @param maxOutputTokens requested output bound
     * @param timeoutMillis requested deadline
     * @return envelope ready for retention
     */
    public static GradingWireRequest from(GradingPromptRenderer.RenderedPrompt prompt, int maxOutputTokens, int timeoutMillis) {
        return from(prompt, null, maxOutputTokens, timeoutMillis);
    }

    /**
     * Builds the envelope with an opaque caller reference.
     * @param prompt retained rendered prompt
     * @param externalReference opaque attempt reference, never student content
     * @param maxOutputTokens requested output bound
     * @param timeoutMillis requested deadline
     * @return envelope ready for retention
     */
    public static GradingWireRequest from(GradingPromptRenderer.RenderedPrompt prompt, String externalReference,
            int maxOutputTokens, int timeoutMillis) {
        return from(prompt, prompt.inferenceId(), externalReference, maxOutputTokens, timeoutMillis);
    }

    /**
     * Identity a call travels under. The first attempt keeps the ledger identity, so every row sent before
     * retries existed stays reachable; a later attempt gets its own deterministic identity, because the peer
     * answers a repeated identity with the receipt it already holds.
     * @param inferenceId ledger identity
     * @param attemptNo number of the call, starting at 1
     * @return the identity of that call on the wire
     */
    public static java.util.UUID wireInferenceId(java.util.UUID inferenceId, int attemptNo) {
        return attemptNo <= 1 ? inferenceId : java.util.UUID.nameUUIDFromBytes(
                (inferenceId + ":attempt:" + attemptNo).getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Builds the envelope of one call under an explicit wire identity.
     * @param prompt retained rendered prompt
     * @param wireInferenceId identity this call travels under
     * @param externalReference opaque caller reference
     * @param maxOutputTokens requested output bound
     * @param timeoutMillis requested deadline
     * @return envelope ready for retention
     */
    public static GradingWireRequest from(GradingPromptRenderer.RenderedPrompt prompt, java.util.UUID wireInferenceId,
            String externalReference, int maxOutputTokens, int timeoutMillis) {
        return new GradingWireRequest(wireInferenceId, prompt.payloadHash(),
                prompt.templateVersion(), prompt.systemInstructions(), prompt.inputJson(),
                prompt.outputSchemaJson(), externalReference, maxOutputTokens, timeoutMillis);
    }

    /**
     * Hashes exact UTF-8 bytes.
     * @param body entity body
     * @return lowercase SHA-256
     */
    public static String sha256(String body) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(body.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("SHA-256 is unavailable", unavailable);
        }
    }

    /** Messages of this envelope; the model never echoes orchestration identity. */
    public List<String> messageContents() {
        return List.of(systemInstructions, inputJson);
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
