package ar.edu.utn.frc.tup.p4.dtos;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * The components of a composed challenge a rubric can point a criterion at, each one with the language it is
 * measured with and the criteria that apply to it. A challenge without a composition returns an empty list.
 *
 * @param challengeId the challenge
 * @param components one entry per component that has code to measure
 */
@SuppressWarnings({"PMD.CommentSize"})
public record ChallengeComponentsResponse(
        @JsonProperty("challenge_id") String challengeId,
        @JsonProperty("components") List<Component> components) {

    /**
     * A component of the composition.
     *
     * @param id component id; it is the value of {@code component} in a rubric criterion
     * @param technologyId catalog technology it was configured with
     * @param function logical function: BACKEND or FRONTEND
     * @param root repository directory that holds its files
     * @param language language its files are measured with
     * @param criteria the catalog criteria that apply to that language
     */
    @Schema(name = "RubricComponent")
    public record Component(
            @JsonProperty("id") String id,
            @JsonProperty("technology_id") String technologyId,
            @JsonProperty("function") String function,
            @JsonProperty("root") String root,
            @JsonProperty("language") String language,
            @JsonProperty("criteria") List<Criterion> criteria) {
    }

    /**
     * A criterion that applies to the language of a component.
     *
     * @param id catalog criterion id
     * @param name short name, in Spanish
     * @param applicability APPLICABLE or PARTIAL
     * @param reason what it leaves out when it is PARTIAL; empty when it covers it fully
     */
    @Schema(name = "RubricComponentCriterion")
    public record Criterion(
            @JsonProperty("id") String id,
            @JsonProperty("name") String name,
            @JsonProperty("applicability") String applicability,
            @JsonProperty("reason") @JsonInclude(JsonInclude.Include.NON_EMPTY) String reason) {
    }
}
