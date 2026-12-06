package ar.edu.utn.frc.tup.p4.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;
import java.util.UUID;

/**
 * Creator-only authoring projection with private guidance and exact version identity.
 * @param rubricVersionId immutable selected version UUID
 * @param challengeId owning challenge
 * @param rubricVersion challenge-local version number
 * @param promptTemplateVersion pinned platform template identity
 * @param criteria public grading expectations
 * @param instructionSections private teacher guidance
 */
@SuppressWarnings("PMD.CommentSize")
public record LlmGradingRubricResponse(
        @JsonProperty("rubric_version_id") UUID rubricVersionId,
        @JsonProperty("challenge_id") String challengeId,
        @JsonProperty("rubric_version") int rubricVersion,
        @JsonProperty("prompt_template_version") String promptTemplateVersion,
        @JsonProperty("criteria") List<LlmGradingRubricRequest.Criterion> criteria,
        @JsonProperty("instruction_sections") List<LlmGradingRubricRequest.InstructionSection> instructionSections) {
}
