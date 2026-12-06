package ar.edu.utn.frc.tup.p4.assessment.session.web.dto;

import ar.edu.utn.frc.tup.p4.assessment.session.application.AssessmentSubmitResult;
import ar.edu.utn.frc.tup.p4.assistant.application.AiBudget;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;

/**
 * Answer of the submit route (CON-208): the freeze of the attempt. The client never sends
 * the sha; this is the one the server read from the delivery branch.
 *
 * @param attemptId the attempt that was frozen
 * @param submittedSha the frozen head of the delivery branch
 * @param mode how the attempt was frozen
 * @param frozenAt the instant of the freeze
 * @param alreadyFrozen true when the attempt was frozen before this call and nothing was done again
 * @param dispatchStatus status of the Sandbox hand-over of this call, absent on a repeated call
 * @param aiBudget what the attempt used of its assistant usage budget (turns with their limit, steps as a
 *        metric); absent when the attempt has no budget
 * @param late true when the delivery was recorded after the academic deadline (a late delivery)
 */
@Schema(description = "Freeze of the attempt")
@JsonInclude(JsonInclude.Include.NON_NULL)
@SuppressWarnings("PMD.CommentSize")
public record AssessmentSubmitResponse(
        @JsonProperty("attempt_id") String attemptId,
        @JsonProperty("submitted_sha") String submittedSha,
        @JsonProperty("mode") String mode,
        @JsonProperty("frozen_at") Instant frozenAt,
        @JsonProperty("already_frozen") boolean alreadyFrozen,
        @Schema(description = "Evaluation status of this call's hand-over to the Sandbox, or DISPATCH_FAILED when "
                + "it could not be handed over (the attempt stays frozen); absent when already_frozen is true")
        @JsonProperty("dispatch_status") String dispatchStatus,
        @Schema(description = "Turns and steps the attempt used of its assistant usage budget; absent when the "
                + "attempt has no budget")
        @JsonProperty("ai_budget") AiBudget aiBudget,
        @Schema(description = "True when the delivery was recorded after the academic deadline: a late delivery the "
                + "challenge accepted (MARK_LATE). Motor decides whether it is penalized.")
        @JsonProperty("late") boolean late) {

    /**
     * Builds a response of an attempt without usage budget.
     * @param attemptId the attempt that was frozen
     * @param submittedSha the frozen head of the delivery branch
     * @param mode how the attempt was frozen
     * @param frozenAt the instant of the freeze
     * @param alreadyFrozen true when the attempt was frozen before this call
     * @param dispatchStatus status of the Sandbox hand-over, or null
     */
    public AssessmentSubmitResponse(String attemptId, String submittedSha, String mode, Instant frozenAt,
            boolean alreadyFrozen, String dispatchStatus) {
        this(attemptId, submittedSha, mode, frozenAt, alreadyFrozen, dispatchStatus, null, false);
    }

    /**
     * Builds a response of an attempt with its usage budget, delivered on time.
     * @param attemptId the attempt that was frozen
     * @param submittedSha the frozen head of the delivery branch
     * @param mode how the attempt was frozen
     * @param frozenAt the instant of the freeze
     * @param alreadyFrozen true when the attempt was frozen before this call
     * @param dispatchStatus status of the Sandbox hand-over, or null
     * @param aiBudget the usage budget, or null
     */
    public AssessmentSubmitResponse(String attemptId, String submittedSha, String mode, Instant frozenAt,
            boolean alreadyFrozen, String dispatchStatus, AiBudget aiBudget) {
        this(attemptId, submittedSha, mode, frozenAt, alreadyFrozen, dispatchStatus, aiBudget, false);
    }

    /**
     * Gives the response for a freeze.
     * @param result what the submit produced
     * @return the response
     */
    public static AssessmentSubmitResponse from(AssessmentSubmitResult result) {
        return new AssessmentSubmitResponse(result.attemptId(), result.submittedSha(), result.mode(),
                result.frozenAt(), result.alreadyFrozen(), result.dispatchStatus(), result.aiBudget(), result.late());
    }
}
