package ar.edu.utn.frc.tup.p4.assessment.retest.web.dto;

import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestLlmPolicy;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestRubricMode;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * Asks to run again the submitted attempts of a challenge whose tests changed.
 *
 * @param attemptIds the attempts to run again; absent to run every eligible attempt graded with older tests
 * @param reason why the tests changed and the attempts are run again
 * @param llmPolicy what happens to the scores the AI evaluator already gave to an attempt graded by a plan;
 *        absent for {@code KEEP}, which keeps them and costs no tokens
 * @param rubricMode which rubric the attempts are graded with; absent for the one pinned to each attempt
 */
@SuppressWarnings("PMD.CommentSize")
public record CreateRetestRequest(@JsonProperty("attempt_ids") List<String> attemptIds,
        @JsonProperty("reason") String reason, @JsonProperty("llm_policy") RetestLlmPolicy llmPolicy,
        @JsonProperty("rubric_mode") RetestRubricMode rubricMode) {
}
