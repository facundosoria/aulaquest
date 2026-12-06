package ar.edu.utn.frc.tup.p4.shared.persistence.repository;

import ar.edu.utn.frc.tup.p4.shared.persistence.entity.StudentStreakClaimEntity;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Persistence for streak bonuses claimed by students in course cohorts. */
@SuppressWarnings("PMD.CommentSize")
public interface StudentStreakClaimRepository extends JpaRepository<StudentStreakClaimEntity, UUID> {

    /**
     * Lists the claims earned by one attempt.
     *
     * @param attemptId attempt whose closure triggered the claims
     * @return stored claims, possibly empty, never null
     */
    List<StudentStreakClaimEntity> findByAttemptId(UUID attemptId);

    /** Tells whether a daily claim type is taken for a student on a day.
     * @param courseCohortId cohort
     * @param userId student
     * @param type claim type
     * @param claimDate cohort-local day
     * @return true when already claimed
     */
    boolean existsByCourseCohortIdAndUserIdAndTypeAndClaimDate(
            UUID courseCohortId, UUID userId, String type, LocalDate claimDate);

    /** Finds the claim that covers a daily type for a student on a day.
     * The partial unique index allows at most one row, so the result is optional.
     * @param courseCohortId cohort
     * @param userId student
     * @param type claim type
     * @param claimDate cohort-local day
     * @return the claim already stored for that day, if any
     */
    Optional<StudentStreakClaimEntity> findByCourseCohortIdAndUserIdAndTypeAndClaimDate(
            UUID courseCohortId, UUID userId, String type, LocalDate claimDate);

    /**
     * Inserts the claim, ignoring an existing unique key.
     *
     * @param claim claim row to insert
     * @return one if inserted, zero on conflict
     */
    @Modifying
    @Query(value = "INSERT INTO student_streak_claim (id, course_cohort_id, user_id, attempt_id, "
            + "type, claim_date, streak_length, bonus_xp, bonus_coins, created_at) VALUES ("
            + ":#{#claim.id}, :#{#claim.courseCohortId}, :#{#claim.userId}, "
            + ":#{#claim.attemptId}, :#{#claim.type}, :#{#claim.claimDate}, "
            + ":#{#claim.streakLength}, :#{#claim.bonusXp}, :#{#claim.bonusCoins}, "
            + "CURRENT_TIMESTAMP) ON CONFLICT DO NOTHING",
            nativeQuery = true)
    int insertIfAbsent(@Param("claim") StudentStreakClaimEntity claim);

    /**
     * Removes the claims of one attempt, used when a rectification replaces them.
     *
     * @param attemptId attempt identifier
     */
    @Modifying
    @Query("delete from StudentStreakClaimEntity claim where claim.attemptId = :attemptId")
    void deleteByAttemptId(@Param("attemptId") UUID attemptId);
}
