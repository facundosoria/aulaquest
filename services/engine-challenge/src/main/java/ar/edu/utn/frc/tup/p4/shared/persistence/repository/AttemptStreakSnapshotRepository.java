package ar.edu.utn.frc.tup.p4.shared.persistence.repository;

import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptStreakSnapshotEntity;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Persistence of the streak counters frozen when an attempt closed. */
public interface AttemptStreakSnapshotRepository
        extends JpaRepository<AttemptStreakSnapshotEntity, UUID> {

    /**
     * Inserts or replaces the snapshot of an attempt.
     *
     * @param snapshot counters to store
     * @return one when the row was inserted or updated
     */
    @Modifying
    @Query(value = "INSERT INTO attempt_streak_snapshot (attempt_id, daily_passed_count, "
            + "daily_streak_days, challenge_streak_count, daily_boost_percent, "
            + "challenge_boost_percent, computed_at) VALUES (:#{#snapshot.attemptId}, "
            + ":#{#snapshot.dailyPassedCount}, :#{#snapshot.dailyStreakDays}, "
            + ":#{#snapshot.challengeStreakCount}, :#{#snapshot.dailyBoostPercent}, "
            + ":#{#snapshot.challengeBoostPercent}, CURRENT_TIMESTAMP) "
            + "ON CONFLICT (attempt_id) DO UPDATE SET "
            + "daily_passed_count = EXCLUDED.daily_passed_count, "
            + "daily_streak_days = EXCLUDED.daily_streak_days, "
            + "challenge_streak_count = EXCLUDED.challenge_streak_count, "
            + "daily_boost_percent = EXCLUDED.daily_boost_percent, "
            + "challenge_boost_percent = EXCLUDED.challenge_boost_percent, "
            + "computed_at = EXCLUDED.computed_at",
            nativeQuery = true)
    int upsert(@Param("snapshot") AttemptStreakSnapshotEntity snapshot);
}
