package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.GradingPlanAttemptPinEntity;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

/** Insert-only original attempt plan references. */
@SuppressWarnings("PMD.CommentSize")
public interface GradingPlanAttemptPinJpaRepository extends JpaRepository<GradingPlanAttemptPinEntity, String> {

    /**
     * Frozen pinned deliveries without a durable outcome yet: no run and no published closure.
     *
     * <p>A published {@code NO_COMPILE} closure never gets a run, so it must leave the bounded scan
     * instead of occupying the batch forever.
     * @param page bounded scan
     * @return attempt identities in stable order
     */
    @Query("select p.attemptId from GradingPlanAttemptPinEntity p, AttemptEntity a "
            + "where a.id = p.attemptId and a.submittedSha is not null "
            + "and not exists (select 1 from GradingPlanRunEntity r where r.attemptId = p.attemptId) "
            + "and not exists (select 1 from AttemptPublishedGradeEntity g where g.attemptId = p.attemptId) "
            + "order by p.attemptId")
    List<String> findFrozenAttemptsWithoutRun(Pageable page);

    /**
     * Pinned automatic deliveries of a challenge row that already have a published grade: the attempts a bulk
     * grade recalculation selects (V111).
     * @param challengeId the challenge row
     * @return the pins, in attempt order
     */
    @Query("select p from GradingPlanAttemptPinEntity p where p.challengeId = :challengeId "
            + "and exists (select 1 from AttemptEntity a where a.id = p.attemptId and a.gradingMode = 'AUTOMATIC') "
            + "and exists (select 1 from AttemptPublishedGradeEntity g where g.attemptId = p.attemptId) "
            + "order by p.attemptId")
    List<GradingPlanAttemptPinEntity> findRecalculable(@Param("challengeId") String challengeId);
}
