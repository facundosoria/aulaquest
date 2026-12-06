package ar.edu.utn.frc.tup.p4.shared.persistence.repository;

import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptXpPenaltySourceEntity;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Retry penalty sources frozen at opening, and the series queries that find them. */
@SuppressWarnings("PMD.CommentSize")
public interface AttemptXpPenaltySourceRepository extends JpaRepository<AttemptXpPenaltySourceEntity, UUID> {

    /** Frozen sources of one attempt in display order.
     * @param attemptId attempt the sources count against
     * @return failures and recoveries, each kind by position
     */
    List<AttemptXpPenaltySourceEntity> findByAttemptIdOrderByKindAscPositionAsc(UUID attemptId);

    /** Earlier NORMAL attempts of a series that ended without passing: a FAILED verdict, an
     * abandonment, or an expiration. Cancelled attempts and attempts outside the budget never count.
     * @param organizationId owning organization
     * @param studentId student of the series
     * @param challengeId challenge of the series
     * @param courseId cohort of the series
     * @param attemptId attempt being opened, excluded
     * @return failures in attempt order
     */
    @Query("SELECT a FROM AttemptEntity a LEFT JOIN AttemptResultEntity r "
            + "ON r.attemptId = a.id AND r.deletedAt IS NULL "
            + "WHERE a.organizationId = :organizationId AND a.studentId = :studentId "
            + "AND a.challengeId = :challengeId AND a.courseId = :courseId AND a.id <> :attemptId "
            + "AND a.deletedAt IS NULL "
            + "AND a.category = ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory.NORMAL "
            + "AND (a.countsTowardBudget IS NULL OR a.countsTowardBudget = TRUE) "
            + "AND ((a.status = ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus.COMPLETED "
            + "AND r.status = ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus.FAILED) "
            + "OR (a.status = ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus.FAILED "
            + "AND a.closureReason IN ('ABANDONED', 'EXPIRED'))) "
            + "ORDER BY a.attemptNumber ASC, a.createdAt ASC")
    List<AttemptEntity> findSeriesFailures(@Param("organizationId") UUID organizationId,
            @Param("studentId") UUID studentId, @Param("challengeId") UUID challengeId,
            @Param("courseId") UUID courseId, @Param("attemptId") UUID attemptId);

    /** Passed recoveries linked to a depletion still in force that one of the given failures caused.
     * @param organizationId owning organization
     * @param studentId student of the series
     * @param courseId cohort of the series
     * @param failureIds failures of the series
     * @return recoveries in completion order
     */
    @Query("SELECT a FROM AttemptEntity a JOIN AttemptResultEntity r "
            + "ON r.attemptId = a.id AND r.deletedAt IS NULL "
            + "JOIN AttemptLifeDepletionEntity d ON d.eventId = a.depletionId "
            + "WHERE a.organizationId = :organizationId AND a.studentId = :studentId "
            + "AND a.courseId = :courseId AND a.deletedAt IS NULL "
            + "AND a.category = ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory.RECOVERY "
            + "AND a.status = ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus.COMPLETED "
            + "AND r.status = ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus.PASSED "
            + "AND d.reversed = FALSE AND d.attemptId IN :failureIds "
            + "ORDER BY a.completedAt ASC, a.createdAt ASC")
    List<AttemptEntity> findSeriesRecoveries(@Param("organizationId") UUID organizationId,
            @Param("studentId") UUID studentId, @Param("courseId") UUID courseId,
            @Param("failureIds") Collection<UUID> failureIds);
}
