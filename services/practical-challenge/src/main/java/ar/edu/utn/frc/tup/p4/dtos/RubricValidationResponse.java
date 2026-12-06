package ar.edu.utn.frc.tup.p4.dtos;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * Answer of the dry run of a rubric: the rubric normalized, with every default filled in, and the
 * weights the engine will really use. Nothing was saved.
 *
 * @param valid always true; an invalid rubric is answered with a 422 problem
 * @param rubric the normalized rubric, in the same schema the client sends
 * @param effectiveWeights the real share of every dimension and criterion
 * @param warnings things that do not make the rubric invalid but that the author should know
 */
@Schema(description = "Normalized rubric and effective weights; nothing is saved")
@SuppressWarnings("PMD.CommentSize")
public record RubricValidationResponse(
        @JsonProperty("valid") boolean valid,
        @JsonProperty("rubric") Map<String, Object> rubric,
        @JsonProperty("effective_weights") EffectiveWeights effectiveWeights,
        @JsonProperty("warnings") List<Warning> warnings) {

    /**
     * Real weights.
     *
     * @param dimensions share of the final grade of every dimension, adding up to 100.00
     * @param items share of every criterion
     */
    public record EffectiveWeights(
            @JsonProperty("dimensions") Map<String, BigDecimal> dimensions,
            @JsonProperty("items") List<Item> items) {
    }

    /**
     * Real share of one criterion.
     *
     * @param criterionId id of the criterion
     * @param enabled whether the rubric enabled it
     * @param applicability whether it applies to the language
     * @param weightInBlock percentage of the criteria block
     * @param weightOfTotal percentage of the final grade
     * @param applicabilityReason what a partial criterion leaves out, or why a criterion does not apply; absent
     *        when it applies fully
     */
    public record Item(
            @JsonProperty("criterion_id") String criterionId,
            @JsonProperty("enabled") boolean enabled,
            @JsonProperty("applicability") String applicability,
            @JsonProperty("weight_in_block") BigDecimal weightInBlock,
            @JsonProperty("weight_of_total") BigDecimal weightOfTotal,
            @JsonProperty("applicability_reason") @JsonInclude(JsonInclude.Include.NON_EMPTY)
            String applicabilityReason) {

        /**
         * A share without the reason of its applicability.
         * @param id id of the criterion
         * @param counts whether the rubric enabled it
         * @param coverage whether it applies to the language
         * @param inBlock percentage of the criteria block
         * @param ofTotal percentage of the final grade
         */
        public Item(String id, boolean counts, String coverage, BigDecimal inBlock, BigDecimal ofTotal) {
            this(id, counts, coverage, inBlock, ofTotal, null);
        }
    }

    /**
     * A warning, located by the path of the field.
     *
     * @param path path of the field
     * @param code stable code
     * @param message explanation in Spanish
     * @param params machine-readable details
     */
    public record Warning(
            @JsonProperty("path") String path,
            @JsonProperty("code") String code,
            @JsonProperty("message") String message,
            @JsonProperty("params") Map<String, Object> params) {
    }
}
