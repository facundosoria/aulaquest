package ar.edu.utn.frc.tup.p4.dtos;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.UUID;
import java.util.List;
import java.math.BigDecimal;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanCalculator;

/** Explicit creator-only authoring wire views. */
@SuppressWarnings({"PMD.MissingStaticMethodInNonInstantiatableClass", "PMD.CommentSize"})
public final class GradingPlanViews {
    /** Namespace only. */
    private GradingPlanViews() { }

    /**
     * Complete conditional replacement, separate from activation.
     * @param expectedCandidateVersionId original candidate; null requires none
     * @param document complete authored content
     * @param approvePrompts true when saving also approves the prompt of every AI criterion this exact content
     *                       renders; absent, null or false leaves them pending, as before
     */
    @Schema(name = "GradingPlanWriteRequest")
    public record WriteRequest(
            @JsonProperty("expected_candidate_version_id") UUID expectedCandidateVersionId,
            @JsonProperty("document") @NotNull @Valid GradingPlanDocument document,
            @JsonProperty("approve_prompts") Boolean approvePrompts) {
        /**
         * Save without approving: the prompts of the AI criteria stay pending.
         * @param expectedCandidate original candidate; null requires none
         * @param content complete authored content
         */
        public WriteRequest(UUID expectedCandidate, GradingPlanDocument content) {
            this(expectedCandidate, content, false);
        }
    }

    /**
     * An immutable version and its full creator-only content.
     * @param planVersionId stable version identity
     * @param version challenge-local sequence
     * @param createdAt original creation instant
     * @param document normalized complete content
     */
    @Schema(name = "GradingPlanVersion")
    public record Version(
            @JsonProperty("plan_version_id") UUID planVersionId,
            @JsonProperty("version") int version,
            @JsonProperty("created_at") Instant createdAt,
            @JsonProperty("document") GradingPlanDocument document) { }

    /**
     * Candidate and active are never conflated; reading does not create either.
     * @param candidate editable selection, possibly absent
     * @param active version used by new attempts, possibly absent; saving or approving the last
     *               pending prompt of a candidate makes it active
     * @param pendingPromptItemIds AI criteria of the candidate whose prompt still awaits approval;
     *                             the candidate only becomes active once this list is empty
     */
    @Schema(name = "GradingPlanAuthoring")
    public record Authoring(
            @JsonProperty("candidate") Version candidate,
            @JsonProperty("active") Version active,
            @JsonProperty("pending_prompt_item_ids") List<String> pendingPromptItemIds) { }

    /**
     * Unsaved plan whose AI prompts the professor wants to read before saving.
     * @param document the draft; only its AI criteria and instruction sections are rendered
     */
    @Schema(name = "GradingPlanPromptDraftRequest")
    public record PromptDraftRequest(
            @JsonProperty("document") @NotNull @Valid GradingPlanDocument document) { }

    /**
     * The part of an AI criterion's prompt the teacher may rewrite, without any approval state. The fixed
     * contract with the model (sandbox, score and answer format), the data sent and the response schema are
     * never part of it.
     * @param itemId criterion of the draft
     * @param editableInstructions the base instructions in force, the part the teacher may rewrite
     * @param defaultInstructions the base instructions the platform ships, to restore
     */
    @Schema(name = "GradingPlanPromptDraft")
    public record PromptDraft(
            @JsonProperty("item_id") String itemId,
            @JsonProperty("editable_instructions") String editableInstructions,
            @JsonProperty("default_instructions") String defaultInstructions) { }

    /**
     * Private exact-item prompt, using the existing acknowledgement contract.
     * @param planVersionId original plan
     * @param itemId original criterion
     * @param prompt rendered preview and approval state
     */
    @Schema(name = "GradingPlanPrompt")
    public record Prompt(
            @JsonProperty("plan_version_id") UUID planVersionId,
            @JsonProperty("item_id") String itemId,
            @JsonProperty("prompt") LlmGradingPromptResponse prompt) { }

    /**
     * Which key graded the attempt, shown to the teacher only.
     * @param credentialScope {@code PERSONAL} when the teacher's own key graded, {@code ORGANIZATION} otherwise
     * @param modelId model that answered, when the receipt said
     * @param fallbackReason why the teacher's key was skipped when the organization graded instead
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @Schema(name = "GradingPlanGradedWith")
    public record GradedWith(
            @JsonProperty("credential_scope") String credentialScope,
            @JsonProperty("model_id") String modelId,
            @JsonProperty("fallback_reason") String fallbackReason) { }

    /**
     * Original global explanation, separate from the effective rectified grade.
     * @param planVersionId original policy
     * @param automaticGrade original global grade
     * @param suggestedPass suggestion, not institutional approval
     * @param failedMinimumItemIds original unmet minima
     * @param items reconciled original contributions
     * @param typeGateMet whether the mandatory condition of the challenge type held; absent when none was recorded.
     *        When it is false the contributions here are the weighted explanation and the published grade is zero
     * @param provisional whether the published grade still leaves out an AI criterion that is pending or waits for
     *        the teacher; it changes by itself when that criterion is graded
     */
    @Schema(name = "GradingPlanResult")
    public record Result(
            @JsonProperty("plan_version_id") UUID planVersionId,
            @JsonProperty("automatic_grade") BigDecimal automaticGrade,
            @JsonProperty("suggested_pass") boolean suggestedPass,
            @JsonProperty("failed_minimum_item_ids") List<String> failedMinimumItemIds,
            @JsonProperty("items") List<ItemResult> items,
            @JsonInclude(JsonInclude.Include.NON_NULL)
            @Schema(nullable = true, description = "Whether the mandatory condition of the challenge type held;"
                    + " absent when none was recorded")
            @JsonProperty("type_gate_met") Boolean typeGateMet,
            @Schema(description = "Whether the grade still leaves out an AI criterion that is pending or waits for the"
                    + " teacher; it is updated by itself when that criterion is graded")
            @JsonProperty("provisional") Boolean provisional) {
        /**
         * Reads a result stored before the provisional flag existed as one that is not provisional.
         */
        public Result {
            provisional = Boolean.TRUE.equals(provisional);
        }

        /**
         * Creates a result that is not provisional.
         * @param version original policy
         * @param grade original global grade
         * @param pass suggestion
         * @param unmetMinima original unmet minima
         * @param contributions reconciled original contributions
         * @param typeGate recorded mandatory condition, or null
         */
        public Result(UUID version, BigDecimal grade, boolean pass,
                List<String> unmetMinima, List<ItemResult> contributions, Boolean typeGate) {
            this(version, grade, pass, unmetMinima, contributions, typeGate, false);
        }

        /**
         * Maps only safe numeric data, never the private authoring document.
         * @param plan original policy identity
         * @param grade complete calculated result
         * @return public original explanation
         */
        public static Result from(UUID plan, GradingPlanCalculator.CalculatedGrade grade) {
            return from(plan, grade, null);
        }

        /**
         * Maps the weighted explanation together with the recorded gate.
         * @param plan original policy
         * @param grade the weighted result, which explains the published one
         * @param typeGateMet whether the mandatory condition held, or null when none was recorded
         * @return public original explanation
         */
        public static Result from(UUID plan, GradingPlanCalculator.CalculatedGrade grade, Boolean typeGateMet) {
            // A failed mandatory condition means a pass cannot be suggested, whatever the weights computed.
            boolean suggestedPass = grade.suggestedPass() && !Boolean.FALSE.equals(typeGateMet);
            return new Result(plan, grade.automaticGrade(), suggestedPass, grade.failedMinimumItemIds(),
                    grade.items().stream().map(item -> ItemResult.from(item)).toList(), typeGateMet);
        }
    }

    /**
     * One resolved original item, without private instructions or hidden tests.
     * @param itemId logical criterion
     * @param refId optional pinned reference identity for deterministic localization
     * @param source score owner
     * @param weight original global percentage
     * @param effectiveWeight percentage applied after redistributing not-applicable items; null in results
     *                        created before this field existed
     * @param notApplicable whether the item left the calculation and its weight was redistributed
     * @param priority original tier
     * @param minimum optional minimum
     * @param score accepted original measurement
     * @param exactContribution exact numeric audit
     * @param contribution reconciled displayed contribution
     * @param label optional localized criterion label, populated on read for deterministic criteria
     * @param description optional localized criterion description, populated on read for deterministic criteria
     * @param feedback optional student-visible criterion explanation
     * @param scoringGuidance optional scoring guidance (localized for deterministic, stored LLM text for non-deterministic)
     * @param feedbackLanguage optional stored feedback language ({@code es|en|pt}) for non-deterministic criteria
     * @param aiPending whether the AI criterion is still being graded in the background and left the grade
     * @param nextAttemptAt instant of the next background attempt of a pending criterion; absent otherwise
     */
    @Schema(name = "GradingPlanItemResult")
    public record ItemResult(
            @JsonProperty("item_id") String itemId,
            @JsonInclude(JsonInclude.Include.NON_NULL)
            @JsonProperty("ref_id") String refId,
            @JsonProperty("source") GradingPlan.Source source,
            @JsonProperty("weight") BigDecimal weight,
            @Schema(nullable = true, description = "Percentage applied after redistributing not-applicable items;"
                    + " null in results created before this field existed")
            @JsonProperty("effective_weight") BigDecimal effectiveWeight,
            @JsonProperty("not_applicable") boolean notApplicable,
            @JsonProperty("priority") int priority,
            @JsonProperty("minimum") BigDecimal minimum,
            @JsonProperty("score") BigDecimal score,
            @JsonProperty("exact_contribution") BigDecimal exactContribution,
            @JsonProperty("contribution") BigDecimal contribution,
            @JsonInclude(JsonInclude.Include.NON_NULL)
            @JsonProperty("label") String label,
            @JsonInclude(JsonInclude.Include.NON_NULL)
            @JsonProperty("description") String description,
            @JsonInclude(JsonInclude.Include.NON_NULL)
            @JsonProperty("feedback") String feedback,
            @JsonInclude(JsonInclude.Include.NON_NULL)
            @JsonProperty("scoring_guidance") String scoringGuidance,
            @JsonInclude(JsonInclude.Include.NON_NULL)
            @JsonProperty("feedback_language") String feedbackLanguage,
            @JsonProperty("ai_pending") Boolean aiPending,
            @JsonInclude(JsonInclude.Include.NON_NULL)
            @JsonProperty("next_attempt_at") Instant nextAttemptAt) {
        /**
         * Reads an item stored before the pending state existed as one that is not pending.
         */
        public ItemResult {
            aiPending = Boolean.TRUE.equals(aiPending);
        }

        /**
         * Copy of this item that says whether the AI criterion is pending.
         * @param pending whether the criterion is still being graded in the background
         * @param next instant of its next background attempt, or null
         * @return the same item with the pending state
         */
        public ItemResult withPending(boolean pending, Instant next) {
            return new ItemResult(itemId, refId, source, weight, effectiveWeight, notApplicable, priority, minimum,
                    score, exactContribution, contribution, label, description, feedback, scoringGuidance,
                    feedbackLanguage, pending, next);
        }

        /**
         * The same item with another description, so a read can fill a default without rebuilding every
         * member by hand.
         * @param value the description to show
         * @return a copy carrying the given description
         */
        public ItemResult withDescription(String value) {
            return new ItemResult(itemId, refId, source, weight, effectiveWeight, notApplicable, priority, minimum,
                    score, exactContribution, contribution, label, value, feedback, scoringGuidance, feedbackLanguage,
                    aiPending, nextAttemptAt);
        }

        private static ItemResult from(GradingPlanCalculator.WeightedItem value) {
            var policy = value.item();
            return new ItemResult(policy.itemId(), value.refId(), policy.source(), policy.weight(),
                    value.effectiveWeight(), !value.applicable(), policy.priority(), policy.minimum(),
                    value.score(), value.exactContribution(), value.contribution(), value.label(),
                    value.description(), value.feedback(), value.scoringGuidance(), null, false, null);
        }
    }
}
