package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.attempts.model.StreakRewards;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.StudentDailyStreakClaimEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.StudentDailyStreakClaimRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;

/**
 * Reads daily-streak claims stored before dual streaks (V64) so recalculations
 * can reproduce stored rewards without writing to that table.
 */
@RequiredArgsConstructor
public class LegacyDailyStreakClaims {

    /** Legacy claim repository. */
    private final StudentDailyStreakClaimRepository claims;

    /**
     * Adds the legacy claim to the stored rewards unless a daily-streak claim
     * is already present, so a dual-streak reward is never counted twice.
     *
     * @param attemptId attempt whose legacy claim is read
     * @param stored rewards frozen at closure, or {@code null}
     * @return stored rewards including the legacy claim when it is missing
     */
    public StreakRewards mergeInto(UUID attemptId, StreakRewards stored) {
        if (attemptId == null) {
            return stored;
        }
        Optional<StudentDailyStreakClaimEntity> legacy = claims.findByAttemptId(attemptId);
        if (legacy.isEmpty()) {
            return stored;
        }
        StreakRewards base = stored == null ? StreakRewards.none() : stored;
        if (base.findClaim(StreakRewards.TYPE_DAILY_STREAK).isPresent()) {
            return base;
        }
        List<StreakRewards.Claim> merged = new ArrayList<>(base.claims());
        merged.add(new StreakRewards.Claim(
                StreakRewards.TYPE_DAILY_STREAK, 0, legacy.get().getBonusXp(), legacy.get().getBonusCoins()));
        return new StreakRewards(base.counters(), merged);
    }
}
