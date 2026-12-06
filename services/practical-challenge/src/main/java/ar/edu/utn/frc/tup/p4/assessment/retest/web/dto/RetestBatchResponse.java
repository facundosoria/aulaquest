package ar.edu.utn.frc.tup.p4.assessment.retest.web.dto;

import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.RegradeStatus;
import ar.edu.utn.frc.tup.p4.assessment.retest.application.ChallengeRetestService.BatchView;
import ar.edu.utn.frc.tup.p4.assessment.retest.application.RetestSummary;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestBatch;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.AiReinference;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestChange;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestGradingKind;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestItemStage;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestItemStatus;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestItemView;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestLlmPolicy;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestReasonCode;
import ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestRubricMode;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A retest batch as the professor who owns the challenge reads it. The list of batches carries only the
 * header; reading one batch adds the summary and the attempts. The header always carries
 * {@code confirmed_by_user_id} and {@code confirmed_at}, null while the batch is open: a client tells an
 * open batch from a confirmed one by their null value, so they are never omitted.
 *
 * @param batchId the batch
 * @param challengeId the challenge
 * @param testsSha the tests commit every attempt of the batch is run against
 * @param reason why the professor asked
 * @param llmPolicy what happens to the scores the AI evaluator already gave
 * @param rubricMode which rubric the attempts are graded with
 * @param requestedByUserId the professor who asked
 * @param requestedAt when it was asked
 * @param confirmedByUserId the professor who confirmed the grades, or null while the batch is open
 * @param confirmedAt when the grades were confirmed, or null while the batch is open
 * @param summary the counts the professor decides on, absent in a list
 * @param items the attempts with the outcome of their runs, absent in a list
 */
@SuppressWarnings("PMD.CommentSize")
public record RetestBatchResponse(@JsonProperty("batch_id") UUID batchId,
        @JsonProperty("challenge_id") String challengeId,
        @JsonProperty("tests_sha") String testsSha,
        @JsonProperty("reason") String reason,
        @JsonProperty("llm_policy") RetestLlmPolicy llmPolicy,
        @JsonProperty("rubric_mode") RetestRubricMode rubricMode,
        @JsonProperty("requested_by_user_id") String requestedByUserId,
        @JsonProperty("requested_at") Instant requestedAt,
        @JsonProperty("confirmed_by_user_id") String confirmedByUserId,
        @JsonProperty("confirmed_at") Instant confirmedAt,
        @JsonProperty("summary") @JsonInclude(JsonInclude.Include.NON_NULL) Summary summary,
        @JsonProperty("items") @JsonInclude(JsonInclude.Include.NON_NULL) List<Item> items) {

    /**
     * The header of a batch, for a list.
     * @param batch the batch
     * @return the answer without summary or items
     */
    public static RetestBatchResponse header(RetestBatch batch) {
        return new RetestBatchResponse(batch.batchId(), batch.challengeId(), batch.testsSha(), batch.reason(),
                batch.llmPolicy(), batch.rubricMode(), batch.requestedBy(), batch.requestedAt(),
                batch.confirmedBy(), batch.confirmedAt(), null, null);
    }

    /**
     * A batch with its summary and attempts.
     * @param view the batch as the service read it
     * @return the full answer
     */
    public static RetestBatchResponse from(BatchView view) {
        RetestBatch batch = view.batch();
        return new RetestBatchResponse(batch.batchId(), batch.challengeId(), batch.testsSha(), batch.reason(),
                batch.llmPolicy(), batch.rubricMode(), batch.requestedBy(), batch.requestedAt(),
                batch.confirmedBy(), batch.confirmedAt(), Summary.from(view.summary()), view.items().stream().map(Item::from).toList());
    }

    /**
     * The counts a professor decides on before confirming.
     *
     * @param total attempts in the batch
     * @param waiting attempts not handed to the runner yet
     * @param running attempts handed to the runner that have no result yet
     * @param ready attempts with a proposed grade that can still be applied
     * @param rising attempts whose grade would go up
     * @param falling attempts whose grade would go down
     * @param unchanged attempts whose grade would stay the same
     * @param noLongerCompiling attempts that compiled and, against the new tests, do not
     * @param failed attempts that could not be run or ended without a grade
     * @param skipped attempts that were not run
     * @param firstGraded attempts that had no grade and got their first one from the ordinary pipeline
     * @param awaitingAi attempts whose AI criteria must be scored again and wait for the spend to be authorized
     * @param aiCalls how many calls to the AI evaluator those attempts take in all
     * @param applied attempts whose confirmation appended a new grade revision
     * @param unchangedConfirmed attempts whose confirmed grade equals the one they already had
     * @param excluded attempts the professor left out of the confirmation
     * @param superseded attempts whose grade changed before the confirmation, so nothing was applied
     * @param conflict attempts whose grade adjustment refused the change
     * @param finished whether nothing is waiting or running, so the batch can be confirmed
     */
    public record Summary(@JsonProperty("total") int total, @JsonProperty("waiting") int waiting,
            @JsonProperty("running") int running, @JsonProperty("ready") int ready,
            @JsonProperty("rising") int rising, @JsonProperty("falling") int falling,
            @JsonProperty("unchanged") int unchanged,
            @JsonProperty("no_longer_compiling") int noLongerCompiling, @JsonProperty("failed") int failed,
            @JsonProperty("skipped") int skipped, @JsonProperty("first_graded") int firstGraded,
            @JsonProperty("awaiting_ai") int awaitingAi, @JsonProperty("ai_calls") int aiCalls,
            @JsonProperty("applied") int applied, @JsonProperty("unchanged_confirmed") int unchangedConfirmed,
            @JsonProperty("excluded") int excluded, @JsonProperty("superseded") int superseded,
            @JsonProperty("conflict") int conflict, @JsonProperty("finished") boolean finished) {

        static Summary from(RetestSummary summary) {
            return new Summary(summary.total(), summary.waiting(), summary.running(), summary.ready(),
                    summary.rising(), summary.falling(), summary.unchanged(), summary.noLongerCompiling(),
                    summary.failed(), summary.skipped(), summary.firstGraded(), summary.awaitingAi(), summary.aiCalls(),
                    summary.applied(), summary.unchangedConfirmed(), summary.excluded(), summary.superseded(),
                    summary.conflict(), summary.finished());
        }
    }

    /**
     * One attempt of the batch.
     *
     * @param attemptId the attempt
     * @param attemptOrdinal the ordinal of the attempt among the attempts of its student in the challenge, or null
     * @param submittedAt when the attempt was submitted, or null when it has no submission instant
     * @param gradingKind who owns the grade of the attempt
     * @param status where the attempt is in its life in the batch
     * @param stage where the attempt stands for the professor who watches the batch, the classification the
     *        summary counts
     * @param reasonCode why it was skipped, failed or left out, or null
     * @param previousQuality the grade the attempt had when the batch was asked, or null
     * @param previousRevision the grade revision the attempt had then, or null
     * @param runStatus the state of its run, or null before it is dispatched
     * @param proposedQuality the grade the run gave, 0.00 when it does not compile, or null while it has none
     * @param change how the grade would move if applied
     * @param regradeId the re-correction row that runs it, or null
     * @param adjustmentId the grade adjustment that applied the grade, or null
     * @param aiState where the reinference of the AI criteria stands, or null when the attempt has none
     * @param aiCalls how many calls to the AI evaluator the reinference takes, or null when it has none
     * @param failureDetail the bounded explanation of a failure or a conflict, or null
     */
    public record Item(@JsonProperty("attempt_id") String attemptId,
            @JsonProperty("attempt_ordinal") Integer attemptOrdinal,
            @JsonProperty("submitted_at") Instant submittedAt,
            @JsonProperty("grading_kind") RetestGradingKind gradingKind,
            @JsonProperty("status") RetestItemStatus status,
            @JsonProperty("stage") RetestItemStage stage,
            @JsonProperty("reason_code") RetestReasonCode reasonCode,
            @JsonProperty("previous_quality") BigDecimal previousQuality,
            @JsonProperty("previous_revision") Integer previousRevision,
            @JsonProperty("run_status") RegradeStatus runStatus,
            @JsonProperty("proposed_quality") BigDecimal proposedQuality,
            @JsonProperty("change") RetestChange change,
            @JsonProperty("regrade_id") UUID regradeId,
            @JsonProperty("adjustment_id") UUID adjustmentId,
            @JsonProperty("ai_state") AiReinference.State aiState, @JsonProperty("ai_calls") Integer aiCalls,
            @JsonProperty("failure_detail") String failureDetail) {

        static Item from(RetestItemView view) {
            var item = view.item();
            return new Item(item.attemptId(), view.attemptOrdinal(), view.submittedAt(), item.gradingKind(),
                    item.status(), RetestSummary.stageOf(view), item.reasonCode(), item.previousQuality(), item.previousRevision(),
                    view.regradeStatus(), view.proposedQuality(), view.change(), item.regradeId(),
                    item.adjustmentId(), view.ai() == null ? null : view.ai().state(),
                    view.ai() == null ? null : view.ai().calls(), view.failureDetail());
        }
    }
}
