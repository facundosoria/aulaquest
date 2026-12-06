package ar.edu.utn.frc.tup.p4.engine.rubric.feedback;

import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferencePort;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceRequest;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.LlmInferenceTransport;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.UUID;

import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Independent review performed by a second inference over the same peer call.
 *
 * <p>It sends the fixed review prompt and its own schema, with a new inference identity so
 * the review has its own idempotency and audit trail. The verdict is all-or-nothing: either
 * the whole feedback may be published or none of it. A missing transport, an unavailable
 * peer or an unreadable verdict all reject, never approve. A completed answer that breaks the reader rules of
 * {@link GradingReviewContract} is terminal with its bounded code, because the peer replays it unchanged.
 */
@Component
@SuppressWarnings({"PMD.CommentSize", "PMD.PreserveStackTrace"})
public final class LlmSemanticFeedbackReviewer implements SemanticFeedbackReviewer {

    /** Successful peer answer. */
    private static final int HTTP_OK = 200;
    /** Peer answer meaning no review was recorded yet. */
    private static final int HTTP_NOT_FOUND = 404;
    /**
     * Output bound of the review answer. The verdict is short, but the default model of the platform reasons
     * before it answers and spends part of the cap on that: the LLM service already had to raise the evaluator cap
     * from 512 because the JSON came back truncated. 2048 is the current cap of the LLM service; per the LLM team
     * (2026-10-23) it trims a request above it, while older builds rejected it with a 400, so this value must follow
     * the service cap if that changes.
     */
    private static final int REVIEW_MAX_TOKENS = 2048;
    /** Deadline of the review call. */
    private static final int REVIEW_TIMEOUT_MS = 30000;
    /** Only a completed peer operation carries a usable verdict. */
    private static final String COMPLETED = "COMPLETED";
    /** A finished peer operation that produced no verdict and never will. */
    private static final String FAILED = "FAILED";
    /** Fallback code when the peer gives no usable failure reason. */
    private static final String PEER_FAILED = "PEER_FAILED";
    /** Code of a completed review whose answer did not satisfy the review schema. */
    private static final String INVALID_RESPONSE = "INVALID_RESPONSE";
    /** Closed codec for the peer receipt. */
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY).build();
    /** Peer transport, absent until the endpoint is configured. */
    private final ObjectProvider<LlmInferenceTransport> transport;

    /** Sampling decision; absent means review every correction. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private ReviewDecisionPort decision;

    /**
     * Creates the reviewer.
     * @param transport peer transport
     */
    public LlmSemanticFeedbackReviewer(ObjectProvider<LlmInferenceTransport> transport) {
        this.transport = transport;
    }

    @Override
    public Review review(GradingInferenceRequest request, GradingInferencePort.Completed output) {
        return review(request, output, 1);
    }

    @Override
    public Review review(GradingInferenceRequest request, GradingInferencePort.Completed output, int attemptNo) {
        if (decision != null && !decision.requiresReview(request.selection().rubric().versionId(),
                request.inferenceId())) {
            return new Review(true, allComments(output));
        }
        var peer = transport.getIfAvailable();
        if (peer == null) {
            throw new IllegalStateException("The semantic review transport is not configured");
        }
        // The first attempt travels under the ledger identity, so its review id is the one it always had.
        UUID wireId = ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingWireRequest
                .wireInferenceId(request.inferenceId(), attemptNo);
        UUID reviewId = UUID.nameUUIDFromBytes((wireId + ":" + GradingReviewContract.TEMPLATE)
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        String body = reviewBody(reviewId, request, output);
        var response = peer.get(request.submission().courseCohortId(), reviewId);
        if (response.status() == HTTP_NOT_FOUND) {
            response = peer.post(request.submission().courseCohortId(), reviewId, body);
        }
        if (response.status() != HTTP_OK) {
            throw new IllegalStateException("The semantic review did not complete");
        }
        var receipt = JSON.readTree(response.body());
        boolean ours = receipt.path("contract_version").isIntegralNumber()
                && receipt.path("contract_version").asInt() == 1
                && reviewId.toString().equals(receipt.path("inference_id").asText())
                && ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingWireRequest.sha256(body)
                        .equals(receipt.path("request_sha256").asText());
        if (ours && FAILED.equals(receipt.path("status").asText())) {
            // The peer replays this stored failure on every lookup: waiting and asking again cannot change it.
            throw new SemanticReviewFailedException(failureReason(receipt));
        }
        var schemaValid = receipt.path("output").path("schema_valid");
        if (ours && COMPLETED.equals(receipt.path("status").asText()) && schemaValid.isBoolean()
                && !schemaValid.asBoolean()) {
            // A finished operation whose answer broke the schema is replayed as is: asking again cannot fix it.
            throw new SemanticReviewFailedException(INVALID_RESPONSE);
        }
        if (!COMPLETED.equals(receipt.path("status").asText()) || !ours || !schemaValid.asBoolean()) {
            throw new IllegalStateException("The semantic review did not complete");
        }
        String raw = receipt.path("output").path("raw_text").isTextual()
                ? receipt.path("output").path("raw_text").asText() : null;
        var verdict = readVerdict(raw, request);
        if (!verdict.approved()) {
            return new Review(false, Set.of(), verdict.violation());
        }
        return new Review(true, allComments(output));
    }

    /**
     * Reads a completed answer of this review.
     * @param raw exact generated text
     * @param request retained trusted input the evidence is checked against
     * @return the verdict and the violation it named
     * @throws SemanticReviewFailedException when the answer is not a usable verdict
     */
    private static GradingReviewContract.Verdict readVerdict(String raw, GradingInferenceRequest request) {
        try {
            return GradingReviewContract.verdict(raw, request);
        } catch (GradingReviewContract.ReviewAnswerException unusable) {
            // The stored answer is replayed as is on every lookup: asking again cannot turn it into a verdict.
            throw new SemanticReviewFailedException(unusable.getCode());
        }
    }

    private static String failureReason(tools.jackson.databind.JsonNode receipt) {
        var reason = receipt.path("failure").path("reason");
        String text = reason.isTextual() ? reason.asText() : null;
        return text == null || !text.matches("[A-Z_]{1,32}") ? PEER_FAILED : text;
    }

    private static Set<Integer> allComments(GradingInferencePort.Completed output) {
        Set<Integer> indexes = new java.util.HashSet<>();
        for (int index = 0; index < output.comments().size(); index++) {
            indexes.add(index);
        }
        return indexes;
    }

    private static String reviewBody(UUID reviewId, GradingInferenceRequest request,
            GradingInferencePort.Completed output) {
        var root = JSON.createObjectNode();
        root.put("contract_version", 1);
        root.put("inference_id", reviewId.toString());
        root.put("purpose", "PRACTICAL_GRADER");
        root.put("evaluator_enabled", true);
        root.put("external_reference", request.submission().attemptId() + ":review");
        var messages = root.putArray("messages");
        messages.addObject().put("role", "system").put("content", GradingReviewContract.systemInstructions());
        messages.addObject().put("role", "user").put("content", GradingReviewContract.userMessage(request, output));
        var format = root.putObject("response_format").put("type", "JSON_SCHEMA");
        format.set("schema", JSON.readTree(GradingReviewContract.schemaJson(request)));
        root.putObject("execution").put("max_output_tokens", REVIEW_MAX_TOKENS).put("timeout_ms", REVIEW_TIMEOUT_MS);
        return JSON.writeValueAsString(root);
    }
}
