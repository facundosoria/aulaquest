package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

/**
 * Read side of the deadline freeze job (SES-015): the attempts whose recorded deadline passed and
 * that nobody froze yet. It is a separate repository so the job adds no query to the shared
 * attempt repository.
 */
@SuppressWarnings("PMD.CommentSize")
public interface OverdueAttemptRepository extends Repository<AttemptEntity, String> {

    /**
     * Lists the attempts whose effective close (the late close of an attempt that accepts a late delivery,
     * otherwise the deadline) passed and that are not frozen, in a stable order and
     * strictly after a cursor, so a run walks the backlog in bounded batches and never reads the
     * same attempt twice.
     * @param now the current moment: a deadline at or before it is overdue
     * @param afterDeadline deadline of the last attempt of the previous batch
     * @param afterId id of the last attempt of the previous batch, empty for the first batch
     * @param page the size of the batch
     * @return the overdue attempts, oldest deadline first
     */
    @Query("select a.id as id, coalesce(a.lateCloseAt, a.deadline) as deadline from AttemptEntity a "
            + "where coalesce(a.lateCloseAt, a.deadline) is not null "
            + "and coalesce(a.lateCloseAt, a.deadline) <= :now and a.submissionDatetime is null "
            + "and (coalesce(a.lateCloseAt, a.deadline) > :afterDeadline "
            + "or (coalesce(a.lateCloseAt, a.deadline) = :afterDeadline and a.id > :afterId)) "
            + "order by coalesce(a.lateCloseAt, a.deadline) asc, a.id asc")
    List<OverdueAttempt> findOverdue(@Param("now") Instant now, @Param("afterDeadline") Instant afterDeadline,
            @Param("afterId") String afterId, Pageable page);

    /** An overdue attempt: its id and the recorded deadline, which is the cursor of the walk. */
    interface OverdueAttempt {

        /**
         * Gives the attempt id.
         * @return the id
         */
        String getId();

        /**
         * Gives the recorded deadline.
         * @return the deadline
         */
        Instant getDeadline();
    }
}
