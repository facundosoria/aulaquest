package ar.edu.utn.frc.tup.p4.workspace.web.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Backup answer for Motor when the content event is lost: whether the
 * challenge content is complete, with no detail of what is missing.
 * @param challengeId the challenge id
 * @param contentExists whether the content is complete
 * @param gradingPlanActive whether an active grading plan exists, or null
 */
public record ChallengeContentExistsResponse(@JsonProperty("challenge_id") String challengeId,
        @JsonProperty("content_exists") boolean contentExists,
        @JsonProperty("grading_plan_active") @JsonInclude(JsonInclude.Include.NON_NULL) Boolean gradingPlanActive) {

    /**
     * Answer that does not say anything about the grading plan.
     * @param id the challenge id
     * @param complete whether the challenge content is complete
     */
    public ChallengeContentExistsResponse(String id, boolean complete) {
        this(id, complete, null);
    }
}
