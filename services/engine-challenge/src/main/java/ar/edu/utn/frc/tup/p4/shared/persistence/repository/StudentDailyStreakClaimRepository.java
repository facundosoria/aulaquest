package ar.edu.utn.frc.tup.p4.shared.persistence.repository;

import ar.edu.utn.frc.tup.p4.shared.persistence.entity.StudentDailyStreakClaimEntity;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Persistence for daily-streak claims earned by students in course cohorts. */
public interface StudentDailyStreakClaimRepository
        extends JpaRepository<StudentDailyStreakClaimEntity, UUID> {

    /** Finds the claim earned by one attempt, supported by the unique attempt index.
     * @param attemptId attempt whose completion triggered the claim
     * @return the stored claim when the attempt was already claimed
     */
    Optional<StudentDailyStreakClaimEntity> findByAttemptId(UUID attemptId);

    /** Tells whether a student already claimed the streak in a cohort on a day.
     * @param organizationId organization owning the claim
     * @param courseCohortId course cohort identity
     * @param userId student identity
     * @param claimDate cohort-local day covered by the claim
     * @return true when a claim row already exists for that cohort, student and day
     */
    boolean existsByOrganizationIdAndCourseCohortIdAndUserIdAndClaimDate(
            UUID organizationId, UUID courseCohortId, UUID userId, LocalDate claimDate);

    /** Inserts the claim, ignoring an existing unique key.
     * @param claim claim row to insert
     * @return one if inserted, zero on conflict
     */
    @Modifying
    @Query(value = "INSERT INTO student_daily_streak_claim "
            + "(id, organization_id, course_cohort_id, user_id, claim_date, attempt_id, bonus_xp, bonus_coins, "
            + "created_at) VALUES (:#{#claim.id}, :#{#claim.organizationId}, :#{#claim.courseCohortId}, :#{#claim.userId}, "
            + ":#{#claim.claimDate}, :#{#claim.attempt.id}, :#{#claim.bonusXp}, "
            + ":#{#claim.bonusCoins}, CURRENT_TIMESTAMP) ON CONFLICT DO NOTHING",
            nativeQuery = true)
    int insertIfAbsent(@Param("claim") StudentDailyStreakClaimEntity claim);
}
