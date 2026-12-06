package ar.edu.utn.frc.tup.p4.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;
import java.util.UUID;

/**
 * Student-visible projection; private sections and platform prompts are absent by construction.
 * @param rubricVersionId exact version whose expectations are shown
 * @param challengeId owning challenge
 * @param rubricVersion challenge-local version number
 * @param criteria public labels, descriptions and percentage weights in rubric order
 */
@SuppressWarnings("PMD.CommentSize")
public record LlmGradingCriteriaResponse(
        @JsonProperty("rubric_version_id") UUID rubricVersionId,
        @JsonProperty("challenge_id") String challengeId,
        @JsonProperty("rubric_version") int rubricVersion,
        @JsonProperty("criteria") List<LlmGradingRubricRequest.Criterion> criteria) {
}
