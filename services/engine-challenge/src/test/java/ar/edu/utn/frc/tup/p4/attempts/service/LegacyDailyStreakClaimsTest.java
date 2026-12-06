package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.attempts.model.StreakCounters;
import ar.edu.utn.frc.tup.p4.attempts.model.StreakRewards;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.StudentDailyStreakClaimEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.StudentDailyStreakClaimRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Read-only bridge between legacy V64 claims and the dual-streak rewards. */
class LegacyDailyStreakClaimsTest {

    private StudentDailyStreakClaimRepository claims;
    private LegacyDailyStreakClaims legacyClaims;

    @BeforeEach
    void setUp() {
        claims = mock(StudentDailyStreakClaimRepository.class);
        legacyClaims = new LegacyDailyStreakClaims(claims);
    }

    @Test
    void keepsTheStoredRewardsWhenTheAttemptHasNoLegacyClaim() {
        UUID attemptId = UUID.randomUUID();
        StreakRewards stored = new StreakRewards(new StreakCounters(1, 2, 3, 10, 5), List.of());

        when(claims.findByAttemptId(attemptId)).thenReturn(Optional.empty());

        assertThat(legacyClaims.mergeInto(attemptId, stored)).isSameAs(stored);
    }

    @Test
    void addsTheLegacyClaimToTheStoredRewards() {
        UUID attemptId = UUID.randomUUID();
        StreakRewards stored = new StreakRewards(new StreakCounters(1, 2, 3, 10, 5),
                List.of(new StreakRewards.Claim(StreakRewards.TYPE_DAILY_GOAL, 1, 50, 10)));
        when(claims.findByAttemptId(attemptId)).thenReturn(Optional.of(legacyClaim(30, 5)));

        StreakRewards merged = legacyClaims.mergeInto(attemptId, stored);

        assertThat(merged.counters()).isEqualTo(stored.counters());
        assertThat(merged.claims()).containsExactly(
                new StreakRewards.Claim(StreakRewards.TYPE_DAILY_GOAL, 1, 50, 10),
                new StreakRewards.Claim(StreakRewards.TYPE_DAILY_STREAK, 0, 30, 5));
    }

    @Test
    void doesNotCountADailyStreakClaimTwice() {
        UUID attemptId = UUID.randomUUID();
        StreakRewards stored = new StreakRewards(new StreakCounters(1, 2, 3, 10, 5),
                List.of(new StreakRewards.Claim(StreakRewards.TYPE_DAILY_STREAK, 2, 30, 5)));
        when(claims.findByAttemptId(attemptId)).thenReturn(Optional.of(legacyClaim(99, 99)));

        assertThat(legacyClaims.mergeInto(attemptId, stored)).isSameAs(stored);
    }

    @Test
    void usesEmptyRewardsWhenTheAttemptHasNoSnapshot() {
        UUID attemptId = UUID.randomUUID();
        when(claims.findByAttemptId(attemptId)).thenReturn(Optional.of(legacyClaim(30, 5)));

        StreakRewards merged = legacyClaims.mergeInto(attemptId, null);

        assertThat(merged.claims()).containsExactly(
                new StreakRewards.Claim(StreakRewards.TYPE_DAILY_STREAK, 0, 30, 5));
        assertThat(merged.counters()).isEqualTo(StreakRewards.none().counters());
    }

    private static StudentDailyStreakClaimEntity legacyClaim(int bonusXp, int bonusCoins) {
        return StudentDailyStreakClaimEntity.builder()
                .bonusXp(bonusXp)
                .bonusCoins(bonusCoins)
                .build();
    }
}
