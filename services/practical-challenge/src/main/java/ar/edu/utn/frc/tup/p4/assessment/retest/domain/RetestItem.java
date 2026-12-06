package ar.edu.utn.frc.tup.p4.assessment.retest.domain;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * One attempt of a batch.
 *
 * @param itemId the item
 * @param batchId the batch
 * @param organizationId the organization of the batch
 * @param attemptId the attempt
 * @param gradingKind who owns the grade of the attempt
 * @param status where the item is in its life
 * @param reasonCode why it was skipped, failed or left out, or null
 * @param previousQuality the grade the attempt had when the batch was asked, or null when it was skipped
 * @param previousRevision the grade revision the attempt had then, or null when it was skipped
 * @param regradeId the re-correction row that runs the attempt, or null before it is dispatched
 * @param correctionId the partial correction that gives a first grade, or null
 * @param adjustmentId the grade adjustment that applied the new grade, or null
 * @param planRunId the run that scores the AI criteria of an attempt graded by a plan again, or null
 * @param aiAuthorized whether a professor authorized the spend of that reinference
 */
@SuppressWarnings("PMD.CommentSize")
public record RetestItem(UUID itemId, UUID batchId, UUID organizationId, String attemptId, RetestGradingKind gradingKind,
        RetestItemStatus status, RetestReasonCode reasonCode, BigDecimal previousQuality, Integer previousRevision, UUID regradeId,
        UUID correctionId, UUID adjustmentId, UUID planRunId, boolean aiAuthorized) {

    /**
     * A new item waiting for the worker.
     * @param batch the batch
     * @param attemptId the attempt
     * @param kind who owns the grade of the attempt
     * @param quality the grade the attempt has now
     * @param revision the revision of that grade
     * @return the queued item
     */
    public static RetestItem queued(RetestBatch batch, String attemptId, RetestGradingKind kind, BigDecimal quality,
            int revision) {
        return new RetestItem(UUID.randomUUID(), batch.batchId(), batch.organizationId(), attemptId, kind,
                RetestItemStatus.QUEUED, null, quality, revision, null, null, null, null, false);
    }

    /**
     * A new item for an attempt that has no grade yet.
     * @param batch the batch
     * @param attemptId the attempt
     * @return the queued item, with no previous grade
     */
    public static RetestItem queuedFirst(RetestBatch batch, String attemptId) {
        return new RetestItem(UUID.randomUUID(), batch.batchId(), batch.organizationId(), attemptId,
                RetestGradingKind.FIRST, RetestItemStatus.QUEUED, null, null, null, null, null, null, null, false);
    }

    /**
     * A new item that will not run.
     * @param batch the batch
     * @param attemptId the attempt
     * @param kind who owns the grade of the attempt
     * @param reason why it will not run
     * @return the skipped item
     */
    public static RetestItem skipped(RetestBatch batch, String attemptId, RetestGradingKind kind,
            RetestReasonCode reason) {
        return new RetestItem(UUID.randomUUID(), batch.batchId(), batch.organizationId(), attemptId, kind,
                RetestItemStatus.SKIPPED, reason, null, null, null, null, null, null, false);
    }
}
