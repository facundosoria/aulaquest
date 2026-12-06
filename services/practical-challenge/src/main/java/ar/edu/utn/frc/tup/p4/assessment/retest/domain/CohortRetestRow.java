package ar.edu.utn.frc.tup.p4.assessment.retest.domain;

import java.util.UUID;

/**
 * The retest state of one challenge of a cohort, as the list of submissions of the cohort shows it: how many
 * submissions were graded with an older version, and the batch that is still open, if any, with how far it got.
 *
 * @param challengeId the challenge
 * @param publishedRevision its newest published revision, or null when it was never published
 * @param outdated submissions a batch for all would take now
 * @param openBatchId the open batch, or null when every batch was confirmed or there is none
 * @param openBatchPhase where the open batch stands, or null without one
 * @param done submissions of the open batch that already have an outcome, zero without one
 * @param total submissions of the open batch, zero without one
 */
@SuppressWarnings("PMD.CommentSize")
public record CohortRetestRow(String challengeId, Integer publishedRevision, int outdated, UUID openBatchId,
        RetestBatchPhase openBatchPhase, int done, int total) {
}
