package ar.edu.utn.frc.tup.p4.engine.rubric.inference;

import ar.edu.utn.frc.tup.p4.engine.rubric.GradingScoreCalculator.CriterionScore;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;
import java.util.UUID;

/**
 * Local inference-only boundary. No HTTP path, scope, vendor schema or automatic retry is prescribed here.
 * A future adapter translates the confirmed peer contract and must not compute or publish a grade.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.NullAssignment"})
public interface GradingInferencePort {

    /**
     * Invokes or replays a previously retained request without substituting new input.
     * Callers must reserve identity and spending durably before dispatch, and recheck current eligibility.
     * @param request exact retained input
     * @return completed untrusted output, known non-dispatch, or unknown outcome
     */
    Outcome infer(GradingInferenceRequest request);

    /** Outcomes distinguish a confirmed non-dispatch from uncertain execution and spending. */
    sealed interface Outcome permits Completed, NotDispatched, Failed, Unknown {
    }

    /**
     * Untrusted model output, without model-supplied weights or a final grade.
     * Identity echoes do not prove provider authenticity or feedback confidentiality.
     * @param inferenceId retained invocation identity
     * @param payloadHash fingerprint of the input this output belongs to
     * @param scores untrusted criterion scores and feedback
     * @param summary untrusted overall feedback
     * @param comments optional untrusted explanatory comments, never suggested replacement code
     * @param discardedCommentCount number of comments discarded without retaining their invalid text
     * @param notesForTeacher untrusted private notes for the teacher (v6), never student-visible; null when absent
     * @param credential which key graded this attempt, as the receipt reported it; null when it did not say
     */
    @SuppressWarnings("PMD.UnusedAssignment")
    record Completed(UUID inferenceId, String payloadHash, List<CriterionScore> scores, String summary,
                     List<GradingCodeComment> comments, int discardedCommentCount,
                     @JsonInclude(JsonInclude.Include.NON_NULL) String notesForTeacher,
                     @JsonInclude(JsonInclude.Include.NON_NULL) Credential credential) implements Outcome {

        /**
         * Output with private teacher notes and no credential information.
         * @param inferenceId original identity
         * @param payloadHash retained input fingerprint
         * @param scores untrusted scores
         * @param summary untrusted general feedback
         * @param comments optional untrusted explanatory comments
         * @param discardedCommentCount number of comments discarded without retaining their invalid text
         * @param notesForTeacher untrusted private notes for the teacher, or null
         */
        public Completed(UUID inferenceId, String payloadHash, List<CriterionScore> scores, String summary,
                         List<GradingCodeComment> comments, int discardedCommentCount, String notesForTeacher) {
            this(inferenceId, payloadHash, scores, summary, comments, discardedCommentCount, notesForTeacher, null);
        }

        /**
         * Copy of this output that says which key graded it.
         * @param used credential reported by the receipt, or null
         * @return the same output with the credential
         */
        public Completed withCredential(Credential used) {
            return new Completed(inferenceId, payloadHash, scores, summary, comments, discardedCommentCount,
                    notesForTeacher, used);
        }

        /**
         * Output without private teacher notes (v1-v5).
         * @param inferenceId original identity
         * @param payloadHash retained input fingerprint
         * @param scores untrusted scores
         * @param summary untrusted general feedback
         * @param comments optional untrusted explanatory comments
         * @param discardedCommentCount number of comments discarded without retaining their invalid text
         */
        public Completed(UUID inferenceId, String payloadHash, List<CriterionScore> scores, String summary,
                         List<GradingCodeComment> comments, int discardedCommentCount) {
            this(inferenceId, payloadHash, scores, summary, comments, discardedCommentCount, null);
        }

        /**
         * Preserves the original score-only adapter contract and historical output snapshots.
         * @param inferenceId original identity
         * @param payloadHash retained input fingerprint
         * @param scores untrusted scores
         * @param summary untrusted general feedback
         */
        public Completed(UUID inferenceId, String payloadHash, List<CriterionScore> scores, String summary) {
            this(inferenceId, payloadHash, scores, summary, List.of(), 0);
        }

        /** Copies output before further checks; malformed content is rejected by validation, not published. */
        public Completed {
            scores = scores == null ? null : List.copyOf(scores);
            comments = comments == null ? List.of() : List.copyOf(comments);
            if (discardedCommentCount < 0 || discardedCommentCount > GradingCodeCommentValidator.MAX_COMMENTS
                    || comments.size() > GradingCodeCommentValidator.MAX_COMMENTS - discardedCommentCount) {
                throw new IllegalArgumentException("The grading comment collection is invalid");
            }
        }

        @Override
        public String toString() {
            return "Completed[inferenceId=" + inferenceId + "]";
        }
    }

    /**
     * Which key graded an attempt, as the receipt of the peer reported it.
     * @param scope {@code PERSONAL} when the teacher's own key graded, {@code ORGANIZATION} when the organization's did
     * @param fallbackReason why the teacher's key was skipped when the organization graded instead, or null
     * @param modelId identity of the model that answered, or null when the receipt did not say
     */
    record Credential(String scope, String fallbackReason, String modelId) {
    }

    /** Adapter confirms that no inference was dispatched; a retry still needs eligibility and budget checks. */
    record NotDispatched() implements Outcome {
    }

    /**
     * Execution or spending may already have happened. Reconcile or replay the same operation through an agreed
     * idempotent mechanism; never turn uncertainty into a new blind model invocation.
     * @param peerAccepted true when the peer reported the operation as accepted or still running: the answer
     *        is only pending, so a read-only lookup can be polled soon instead of waiting for the slow cadence
     * @param waitingReason policy cause the peer gave for holding the operation (WAITING only), or null
     * @param aiHoldUntil instant until which the peer holds the operation for that cause; null with no waitingReason
     */
    record Unknown(boolean peerAccepted, String waitingReason, java.time.Instant aiHoldUntil) implements Outcome {

        /** A policy wait carries its reason and its limit together, or neither. */
        public Unknown {
            if (waitingReason == null || aiHoldUntil == null) {
                waitingReason = null;
                aiHoldUntil = null;
            }
        }

        /**
         * Pending or uncertain outcome without a policy wait.
         * @param peerAccepted whether the peer reported the operation as accepted or still running
         */
        public Unknown(boolean peerAccepted) {
            this(peerAccepted, null, null);
        }

        /** Uncertain outcome without evidence that the peer accepted the operation. */
        public Unknown() {
            this(false);
        }
    }

    /**
     * Terminal peer failure with no usable output. Execution may have happened and spending is
     * reported separately; no automatic regeneration is allowed.
     * @param reason sanitized, bounded peer reason such as {@code OUTPUT_TRUNCATED}
     * @param schemaErrors sanitized {@code pointer: message} schema violations of a {@code SCHEMA_INVALID} failure,
     *        empty otherwise; never model output
     */
    record Failed(String reason, List<String> schemaErrors) implements Outcome {

        /** Maximum stored length of a peer reason. */
        private static final int MAX_REASON_LENGTH = 32;

        /**
         * Failure without schema violations.
         * @param reason sanitized, bounded peer reason
         */
        public Failed(String reason) {
            this(reason, List.of());
        }

        /**
         * Keeps the stored code short and free of peer prose.
         * @param reason sanitized, bounded peer reason
         * @param schemaErrors schema violations, null for none
         */
        public Failed(String reason, List<String> schemaErrors) {
            if (reason == null || reason.isBlank() || reason.length() > MAX_REASON_LENGTH || !reason.matches("[A-Z_]+")) {
                throw new IllegalArgumentException("A bounded uppercase failure reason is required");
            }
            this.reason = reason;
            this.schemaErrors = schemaErrors == null ? List.of() : List.copyOf(schemaErrors);
        }

        @Override
        public String toString() {
            return "Failed[reason=" + reason + "]";
        }
    }
}
