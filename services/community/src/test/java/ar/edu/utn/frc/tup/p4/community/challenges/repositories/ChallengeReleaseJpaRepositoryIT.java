package ar.edu.utn.frc.tup.p4.community.challenges.repositories;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class ChallengeReleaseJpaRepositoryIT extends AbstractIntegrationTest {

    private static final Instant FIRST = Instant.parse("2026-10-21T12:00:00Z");

    @Autowired
    private ChallengeReleaseJpaRepository repository;

    @Test
    void insertIfAbsent_isIdempotentAndKeepsTheFirstReleaseInstant() {
        final UUID cohortId = UUID.randomUUID();
        final UUID challengeId = UUID.randomUUID();
        assertThat(repository.existsByCohortIdAndChallengeId(cohortId, challengeId)).isFalse();

        assertThat(repository.insertIfAbsent(cohortId, challengeId, FIRST)).isEqualTo(1);
        assertThat(repository.insertIfAbsent(cohortId, challengeId, FIRST.plusSeconds(60))).isZero();

        assertThat(repository.existsByCohortIdAndChallengeId(cohortId, challengeId)).isTrue();
        assertThat(repository.count()).isEqualTo(1);
        assertThat(repository.findAll().get(0).getReleasedAt()).isEqualTo(FIRST);
    }

    @Test
    void release_isPerCohortAndChallenge() {
        final UUID cohortId = UUID.randomUUID();
        final UUID challengeId = UUID.randomUUID();
        repository.insertIfAbsent(cohortId, challengeId, FIRST);

        assertThat(repository.existsByCohortIdAndChallengeId(UUID.randomUUID(), challengeId)).isFalse();
        assertThat(repository.existsByCohortIdAndChallengeId(cohortId, UUID.randomUUID())).isFalse();
    }
}
