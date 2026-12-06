package ar.edu.utn.frc.tup.p4.dtos;

import ar.edu.utn.frc.tup.p4.engine.rubric.GradingRubric;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanLimits;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.dtos.LlmGradingRubricRequest.InstructionSection;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * Complete canonical authoring document; private instructions are never public criteria.
 * @param schemaVersion supported document schema
 * @param language expected solution language
 * @param passingThreshold global suggested-pass threshold
 * @param items independently weighted criteria
 * @param instructionSections explicitly supplied private guidance
 * @param promptInstructions base instructions of the AI prompt written by the teacher in place of the platform's;
 *                           null keeps the platform's
 * @param applicabilityRevision revision of the catalog applicability the plan was saved with; null for a plan stored
 *                              before the field, which keeps the applicability it had then
 */
@SuppressWarnings("PMD.CommentSize")
public record GradingPlanDocument(
        @JsonProperty("schema_version") @NotNull @Min(1) @Max(1) Integer schemaVersion,
        @JsonProperty("language") @NotNull ProgrammingLanguage language,
        @JsonProperty("passing_threshold") @NotNull @DecimalMin("0") @DecimalMax("100")
        @Digits(integer = GradingPlanLimits.PERCENTAGE_DIGITS, fraction = 2) BigDecimal passingThreshold,
        @JsonProperty("items") @NotEmpty @Size(max = GradingPlanLimits.MAX_ITEMS) @Valid List<@NotNull Item> items,
        @JsonProperty("instruction_sections") @NotNull @Size(max = GradingPlanLimits.MAX_SECTIONS) @Valid
        List<@NotNull InstructionSection> instructionSections,
        @JsonProperty("prompt_instructions") @JsonInclude(JsonInclude.Include.NON_NULL)
        @Size(max = GradingRubric.MAX_PLATFORM_INSTRUCTIONS) String promptInstructions,
        @JsonProperty("applicability_revision") @JsonInclude(JsonInclude.Include.NON_NULL)
        @Min(1) @Max(2) Integer applicabilityRevision) {
    /**
     * Creates a document stored before the applicability revision existed.
     * @param schema supported document schema
     * @param solutionLanguage expected solution language
     * @param threshold global suggested-pass threshold
     * @param criteria independently weighted criteria
     * @param guidance explicitly supplied private guidance
     * @param instructions base instructions of the AI prompt, or null
     */
    public GradingPlanDocument(Integer schema, ProgrammingLanguage solutionLanguage, BigDecimal threshold,
            List<Item> criteria, List<InstructionSection> guidance, String instructions) {
        this(schema, solutionLanguage, threshold, criteria, guidance, instructions, null);
    }

    /**
     * Creates a document whose AI criteria keep the platform's base instructions.
     * @param schema supported document schema
     * @param solutionLanguage expected solution language
     * @param threshold global suggested-pass threshold
     * @param criteria independently weighted criteria
     * @param guidance explicitly supplied private guidance
     */
    public GradingPlanDocument(Integer schema, ProgrammingLanguage solutionLanguage, BigDecimal threshold,
            List<Item> criteria, List<InstructionSection> guidance) {
        this(schema, solutionLanguage, threshold, criteria, guidance, null);
    }

    /**
     * Extracts the scoring policy without treating LLM criteria as another weight pool.
     * @return validated immutable mathematical policy
     */
    public GradingPlan policy() {
        return new GradingPlan(passingThreshold, items.stream().map(item -> new GradingPlan.Item(
                item.itemId(), item.source(), item.weight(), item.priority(), item.minimum())).toList());
    }

    @Override
    public String toString() {
        return "GradingPlanDocument[private content omitted]";
    }

    /** Closed reference kinds; a model-owned criterion is not a separately weighted block. */
    public enum ReferenceType {
        /** An existing engine dimension. */
        DIMENSION,
        /** An existing deterministic catalog check. */
        CATALOG_CRITERION,
        /** One independently configured LLM criterion. */
        LLM_CRITERION
    }

    /**
     * One global criterion with its exact adapter reference and normalized parameters.
     * @param itemId logical identity within the version
     * @param source exclusive score owner
     * @param refType compatible reference kind
     * @param refId dimension/catalog identity, or the LLM logical identity
     * @param weight positive global percentage
     * @param priority higher executes first, without minimum-triggered skipping
     * @param minimum optional required accepted score
     * @param configuration adapter parameters or LLM expectations
     */
    @Schema(name = "GradingPlanItem")
    public record Item(
            @JsonProperty("item_id") @NotBlank @Size(max = GradingPlanLimits.ITEM_ID_LENGTH) String itemId,
            @JsonProperty("source") @NotNull GradingPlan.Source source,
            @JsonProperty("ref_type") @NotNull ReferenceType refType,
            @JsonProperty("ref_id") @NotBlank @Size(max = GradingPlanLimits.ITEM_ID_LENGTH) String refId,
            @JsonProperty("weight") @NotNull @DecimalMin(value = "0", inclusive = false) @DecimalMax("100")
            @Digits(integer = GradingPlanLimits.PERCENTAGE_DIGITS, fraction = 2) BigDecimal weight,
            @JsonProperty("priority") @NotNull @Min(1) Integer priority,
            @JsonProperty("minimum") @DecimalMin("0") @DecimalMax("100")
            @Digits(integer = GradingPlanLimits.PERCENTAGE_DIGITS, fraction = 2) BigDecimal minimum,
            @JsonProperty("configuration") @NotNull @Valid Configuration configuration) { }

    /**
     * Public expectations and deterministic adapter parameters, never executable uploaded rules.
     * @param label public label; filled from the catalog for deterministic references
     * @param description public expectations; required for LLM criteria
     * @param params criterion parameters, filled with server defaults when omitted
     */
    @Schema(name = "GradingPlanItemConfiguration")
    public record Configuration(
            @JsonProperty("label") @Size(max = GradingPlanLimits.MAX_LABEL_LENGTH) String label,
            @JsonProperty("description") @Size(max = GradingPlanLimits.MAX_DESCRIPTION_LENGTH) String description,
            @JsonProperty("params") @Size(max = GradingPlanLimits.MAX_PARAMS) Map<String, Object> params) { }
}
