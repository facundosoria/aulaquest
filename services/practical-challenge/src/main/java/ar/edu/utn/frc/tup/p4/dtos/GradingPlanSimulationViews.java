package ar.edu.utn.frc.tup.p4.dtos;

import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanLimits;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;

/**
 * Wire views of the side-effect-free grading plan simulation. The simulation never receives source
 * code: every case states, per plan item, the outcome as if that criterion had already been evaluated.
 */
@SuppressWarnings({"PMD.MissingStaticMethodInNonInstantiatableClass", "PMD.CommentSize"})
public final class GradingPlanSimulationViews {
    /** Namespace only. */
    private GradingPlanSimulationViews() { }

    /** Item states a caller may supply; the only ones the calculator accepts as resolved. */
    @Schema(name = "GradingPlanSimulatedState")
    public enum SimulatedState {
        /** The criterion was measured and carries a score. */
        EVALUATED,
        /** The criterion leaves the calculation and its weight is redistributed. */
        NOT_APPLICABLE
    }

    /** Stable machine code derived only from the calculator's real outcome. */
    @Schema(name = "GradingPlanSimulationReason")
    public enum Reason {
        /** The grade reaches the threshold and every enforced minimum is met. */
        PASSED,
        /** The grade is below the threshold; all enforced minimums are met. */
        BELOW_THRESHOLD,
        /** The grade reaches the threshold but at least one enforced minimum is not met. */
        MINIMUM_NOT_MET,
        /** The grade is below the threshold and at least one enforced minimum is not met. */
        BELOW_THRESHOLD_AND_MINIMUM_NOT_MET,
        /** Every item is not applicable, so there is no grade and no verdict. */
        ALL_NOT_APPLICABLE
    }

    /**
     * Plan being edited (possibly unsaved) plus hypothetical results.
     * @param document complete authored content, validated exactly like the save request
     * @param cases one to the configured maximum of hypothetical result sets
     */
    @Schema(name = "GradingPlanSimulationRequest")
    public record Request(
            @JsonProperty("document") @NotNull @Valid GradingPlanDocument document,
            @JsonProperty("cases") @NotNull @Size(min = 1, max = GradingPlanLimits.MAX_SIMULATION_CASES)
            @Valid List<@NotNull CaseInput> cases) { }

    /**
     * One hypothetical evaluation of the whole plan.
     * @param caseId client identity, unique within the request
     * @param label optional client label, echoed back
     * @param items exactly one entry per plan item
     */
    @Schema(name = "GradingPlanSimulationCaseInput")
    public record CaseInput(
            @JsonProperty("case_id") @NotBlank @Size(max = GradingPlanLimits.ITEM_ID_LENGTH) String caseId,
            @JsonProperty("label") @Size(max = GradingPlanLimits.MAX_LABEL_LENGTH) String label,
            @JsonProperty("items") @NotNull @Size(max = GradingPlanLimits.MAX_ITEMS)
            @Valid List<@NotNull ItemInput> items) { }

    /**
     * Hypothetical state of one plan item.
     * @param itemId plan item identity
     * @param state resolved state
     * @param score 0 to 100; required for EVALUATED and forbidden for NOT_APPLICABLE; integer for AI criteria
     */
    @Schema(name = "GradingPlanSimulationItemInput")
    public record ItemInput(
            @JsonProperty("item_id") @NotBlank @Size(max = GradingPlanLimits.ITEM_ID_LENGTH) String itemId,
            @JsonProperty("state") @NotNull SimulatedState state,
            @JsonProperty("score") @DecimalMin("0") @DecimalMax("100")
            @Digits(integer = GradingPlanLimits.PERCENTAGE_DIGITS, fraction = GradingPlanLimits.SCORE_SCALE)
            BigDecimal score) { }

    /**
     * Calculator outcome for every requested case, in request order.
     * @param passingThreshold normalized threshold of the simulated document
     * @param cases one result per request case
     * @param mandatoryCondition {@code UNVERIFIED} for the challenge types that have a mandatory condition (bug
     *        fixing, refactoring): a weights-only simulation proves nothing about it. Absent for every other type
     */
    @Schema(name = "GradingPlanSimulationResponse")
    public record Response(
            @JsonProperty("passing_threshold") BigDecimal passingThreshold,
            @JsonProperty("cases") List<CaseResult> cases,
            @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
            @Schema(nullable = true, description = "UNVERIFIED when the challenge type has a mandatory condition that a"
                    + " weights-only simulation cannot check; absent otherwise")
            @JsonProperty("mandatory_condition") String mandatoryCondition) {
        /** Value of the mandatory condition of a simulation, which never fakes a pass. */
        public static final String UNVERIFIED = "UNVERIFIED";
    }

    /**
     * Outcome of one case; grade and verdict are null when no item applies.
     * @param caseId echoed client identity
     * @param label echoed client label
     * @param items per-item breakdown in plan order
     * @param automaticGrade final grade, rounded once HALF_UP; null when every item is not applicable
     * @param suggestedPass grade at or above the threshold and every enforced minimum met; null without a grade
     * @param failedMinimumItemIds applicable items below their minimum
     * @param reason stable machine code of the outcome
     */
    @Schema(name = "GradingPlanSimulationCaseResult")
    public record CaseResult(
            @JsonProperty("case_id") String caseId,
            @JsonProperty("label") String label,
            @JsonProperty("items") List<ItemOutcome> items,
            @Schema(nullable = true, description = "Null when every item is not applicable")
            @JsonProperty("automatic_grade") BigDecimal automaticGrade,
            @Schema(nullable = true, description = "Null when every item is not applicable")
            @JsonProperty("suggested_pass") Boolean suggestedPass,
            @JsonProperty("failed_minimum_item_ids") List<String> failedMinimumItemIds,
            @JsonProperty("reason") Reason reason) { }

    /**
     * Calculator view of one item.
     * @param itemId plan item identity
     * @param source score owner
     * @param state supplied state
     * @param score supplied score; null when not applicable
     * @param weight configured percentage
     * @param effectiveWeight percentage after redistribution; null when there is no grade
     * @param contribution reconciled contribution to the grade, as the real result publishes it
     * @param exactContribution unrounded audit contribution
     * @param minimum configured minimum, if any
     * @param minimumMet whether the minimum is met; null without a minimum or when not applicable
     */
    @Schema(name = "GradingPlanSimulationItemOutcome")
    public record ItemOutcome(
            @JsonProperty("item_id") String itemId,
            @JsonProperty("source") GradingPlan.Source source,
            @JsonProperty("state") SimulatedState state,
            @Schema(nullable = true, description = "Null when the item is not applicable")
            @JsonProperty("score") BigDecimal score,
            @JsonProperty("weight") BigDecimal weight,
            @Schema(nullable = true, description = "Null when there is no grade")
            @JsonProperty("effective_weight") BigDecimal effectiveWeight,
            @Schema(nullable = true, description = "Null when there is no grade")
            @JsonProperty("contribution") BigDecimal contribution,
            @Schema(nullable = true, description = "Null when there is no grade")
            @JsonProperty("exact_contribution") BigDecimal exactContribution,
            @Schema(nullable = true, description = "Null when the item has no minimum")
            @JsonProperty("minimum") BigDecimal minimum,
            @Schema(nullable = true, description = "Null without a minimum or when not applicable")
            @JsonProperty("minimum_met") Boolean minimumMet) { }
}
