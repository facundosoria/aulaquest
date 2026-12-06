package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

/**
 * The durable Sandbox dispatch intent of the deadline freeze (SES-015, GIT-014): the frozen attempts
 * whose delivery was not yet acknowledged by the evaluation. It is a separate repository so the job
 * adds no query to the shared attempt repository.
 */
@SuppressWarnings("PMD.CommentSize")
public interface PendingDispatchRepository extends Repository<AttemptEntity, String> {

    /**
     * Lists the frozen attempts whose dispatch is still pending, in a stable order and strictly
     * after a cursor, so a run walks them in bounded batches and never reads one twice. An intent
     * whose freeze is older than the cutoff is left out of the result: it is not cleared, it simply
     * stops being handed over, so a permanently broken attempt cannot keep a provider read and two
     * error lines on every sweep for the life of the instance.
     * @param afterId id of the last attempt of the previous batch, empty for the first batch
     * @param notOlderThan oldest freeze instant still worth a retry, compared with the wall-clock instant the
     *        freeze was made (the submission instant of a deadline freeze can be much older)
     * @param page the size of the batch
     * @return the attempts with a pending dispatch, ordered by id
     */
    @Query("select a.id as id, a.submittedSha as submittedSha, a.submissionDatetime as frozenAt "
            + "from AttemptEntity a where a.dispatchPending = true and a.submittedSha is not null "
            + "and a.submissionDatetime is not null "
            + "and coalesce(a.frozenRecordedAt, a.submissionDatetime) >= :notOlderThan "
            + "and a.id > :afterId order by a.id asc")
    List<PendingDispatch> findPending(@Param("afterId") String afterId,
            @Param("notOlderThan") Instant notOlderThan, Pageable page);

    /**
     * Clears the intent of an attempt once its evaluation was acknowledged. It touches only that
     * flag, so it can never undo or alter the freeze itself.
     * @param attemptId the attempt
     * @return how many rows were updated
     */
    @Modifying
    @Transactional
    @Query("update AttemptEntity a set a.dispatchPending = false where a.id = :attemptId")
    int clear(@Param("attemptId") String attemptId);

    /** A frozen attempt whose delivery still has to reach the evaluation. */
    interface PendingDispatch {

        /**
         * Gives the attempt id.
         * @return the id
         */
        String getId();

        /**
         * Gives the frozen commit to evaluate.
         * @return the commit sha
         */
        String getSubmittedSha();

        /**
         * Gives the instant of the freeze.
         * @return the freeze instant
         */
        Instant getFrozenAt();
    }
}
