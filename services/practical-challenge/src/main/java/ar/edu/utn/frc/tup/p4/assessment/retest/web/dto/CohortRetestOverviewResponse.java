package ar.edu.utn.frc.tup.p4.assessment.retest.web.dto;

import ar.edu.utn.frc.tup.p4.assessment.retest.domain.CohortRetestRow;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * The retest state of every practical challenge of a cohort.
 *
 * @param challenges one row per challenge
 */
@SuppressWarnings("PMD.CommentSize")
public record CohortRetestOverviewResponse(@JsonProperty("challenges") List<Row> challenges) {

    /**
     * Maps the rows to their answer.
     * @param rows the rows
     * @return the answer
     */
    public static CohortRetestOverviewResponse from(List<CohortRetestRow> rows) {
        return new CohortRetestOverviewResponse(rows.stream().map(Row::from).toList());
    }

    /**
     * One challenge of the cohort.
     *
     * @param challengeId the challenge
     * @param publishedRevision its newest published revision, or null when it was never published
     * @param outdated submissions a batch for all would take now
     * @param openBatchId the open batch, or null
     * @param openBatchPhase where the open batch stands (RUNNING, AWAITING_AI or READY), or null
     * @param done submissions of the open batch that already have an outcome
     * @param total submissions of the open batch
     */
    public record Row(@JsonProperty("challenge_id") String challengeId,
            @JsonProperty("published_revision") Integer publishedRevision,
            @JsonProperty("outdated") int outdated, @JsonProperty("open_batch_id") String openBatchId,
            @JsonProperty("open_batch_phase") String openBatchPhase, @JsonProperty("done") int done,
            @JsonProperty("total") int total) {

        /**
         * Maps a row to its answer.
         * @param row the row
         * @return the answer
         */
        static Row from(CohortRetestRow row) {
            return new Row(row.challengeId(), row.publishedRevision(), row.outdated(),
                    row.openBatchId() == null ? null : row.openBatchId().toString(),
                    row.openBatchPhase() == null ? null : row.openBatchPhase().name(), row.done(), row.total());
        }
    }
}
