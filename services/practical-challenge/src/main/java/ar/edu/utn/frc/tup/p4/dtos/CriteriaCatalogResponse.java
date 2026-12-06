package ar.edu.utn.frc.tup.p4.dtos;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.util.List;

/**
 * The closed catalog of criteria a rubric can include, grouped by category, with the typed
 * parameters of each one and what each language can do with it. Every text is in Spanish and every
 * id is stable, so a client can translate by id.
 *
 * @param language the language the catalog was filtered for, or absent for the whole catalog
 * @param categories the categories, in display order
 */
@Schema(description = "Catalog of configurable criteria")
@SuppressWarnings("PMD.CommentSize")
public record CriteriaCatalogResponse(
        @JsonProperty("language") @JsonInclude(JsonInclude.Include.NON_NULL) String language,
        @JsonProperty("categories") List<Category> categories) {

    /**
     * A group of criteria.
     *
     * @param id stable id
     * @param name name shown to a person
     * @param criteria the criteria of the category
     */
    public record Category(
            @JsonProperty("id") String id,
            @JsonProperty("name") String name,
            @JsonProperty("criteria") List<Criterion> criteria) {
    }

    /**
     * One criterion.
     *
     * @param id stable id
     * @param name short name
     * @param description what it measures and how it scores
     * @param defaultImportance importance used when the rubric does not choose one
     * @param params the parameters, in display order
     * @param applicability for the requested language; absent for the whole catalog
     * @param reason why the criterion is partial or not applicable for the requested language
     * @param support what every language can do with it
     */
    public record Criterion(
            @JsonProperty("id") String id,
            @JsonProperty("name") String name,
            @JsonProperty("description") String description,
            @JsonProperty("default_importance") String defaultImportance,
            @JsonProperty("params") List<Param> params,
            @JsonProperty("applicability") @JsonInclude(JsonInclude.Include.NON_NULL) String applicability,
            @JsonProperty("reason") @JsonInclude(JsonInclude.Include.NON_EMPTY) String reason,
            @JsonProperty("support") List<Support> support) {
    }

    /**
     * One parameter of a criterion.
     *
     * @param id key in the rubric
     * @param type INTEGER, DECIMAL, BOOLEAN, TEXT or TEXT_LIST
     * @param name short name
     * @param help one sentence that explains it
     * @param example an example value
     * @param min lowest value, shortest text or fewest items
     * @param max highest value, longest text or most items
     * @param fallback value used when the rubric leaves it out
     * @param allowed the only values a text may take
     */
    public record Param(
            @JsonProperty("id") String id,
            @JsonProperty("type") String type,
            @JsonProperty("name") String name,
            @JsonProperty("help") String help,
            @JsonProperty("example") String example,
            @JsonProperty("min") @JsonInclude(JsonInclude.Include.NON_NULL) BigDecimal min,
            @JsonProperty("max") @JsonInclude(JsonInclude.Include.NON_NULL) BigDecimal max,
            @JsonProperty("default") Object fallback,
            @JsonProperty("allowed") @JsonInclude(JsonInclude.Include.NON_EMPTY) List<String> allowed) {
    }

    /**
     * What a language can do with a criterion.
     *
     * @param language the language
     * @param applicability APPLICABLE, PARTIAL or NOT_APPLICABLE
     * @param reason readable explanation of a partial or missing support
     */
    public record Support(
            @JsonProperty("language") String language,
            @JsonProperty("applicability") String applicability,
            @JsonProperty("reason") @JsonInclude(JsonInclude.Include.NON_EMPTY) String reason) {
    }
}
