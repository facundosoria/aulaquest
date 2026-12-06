package ar.edu.utn.frc.tup.p4.dtos;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * The configurable criteria block of a rubric, as the front shows and edits it, with the weights
 * the engine really uses once the criteria that do not apply to the language are left out.
 *
 * @param blockWeight points of the final grade that the whole block takes
 * @param pendingPolicy what the block does when a criterion could not be evaluated: HOLD or EXCLUDE
 * @param items the criteria, in display order
 */
@Schema(description = "Configurable criteria block of a rubric")
@SuppressWarnings("PMD.CommentSize")
public record CriteriaView(
        @JsonProperty("block_weight") int blockWeight,
        @JsonProperty("pending_policy") String pendingPolicy,
        @JsonProperty("items") List<Item> items) {

    /**
     * One criterion of the block.
     *
     * @param criterionId stable id in the catalog
     * @param name short name, in Spanish
     * @param enabled whether it counts
     * @param importance LOW, MEDIUM or HIGH; absent when the weight is exact
     * @param exactWeight exact percentage of the block; absent when an importance is used
     * @param params the parameters, with the defaults filled in
     * @param applicability APPLICABLE, PARTIAL or NOT_APPLICABLE for the language of the rubric
     * @param effectiveWeightInBlock percentage of the block it really takes
     * @param effectiveWeightOfTotal percentage of the final grade it really takes
     * @param component component of the challenge the criterion measures, absent when it measures everything
     * @param componentLanguage language of that component
     * @param applicabilityReason what a partial criterion leaves out, or why it does not apply; absent when it
     *        applies fully
     */
    public record Item(
            @JsonProperty("criterion_id") String criterionId,
            @JsonProperty("name") String name,
            @JsonProperty("enabled") boolean enabled,
            @JsonProperty("importance") @JsonInclude(JsonInclude.Include.NON_NULL) String importance,
            @JsonProperty("exact_weight") @JsonInclude(JsonInclude.Include.NON_NULL) BigDecimal exactWeight,
            @JsonProperty("params") Map<String, Object> params,
            @JsonProperty("applicability") String applicability,
            @JsonProperty("effective_weight_in_block") @JsonInclude(JsonInclude.Include.NON_NULL)
            BigDecimal effectiveWeightInBlock,
            @JsonProperty("effective_weight_of_total") @JsonInclude(JsonInclude.Include.NON_NULL)
            BigDecimal effectiveWeightOfTotal,
            @JsonProperty("component") @JsonInclude(JsonInclude.Include.NON_NULL) String component,
            @JsonProperty("component_language") @JsonInclude(JsonInclude.Include.NON_NULL) String componentLanguage,
            @JsonProperty("applicability_reason") @JsonInclude(JsonInclude.Include.NON_EMPTY)
            String applicabilityReason) {


    }
}
