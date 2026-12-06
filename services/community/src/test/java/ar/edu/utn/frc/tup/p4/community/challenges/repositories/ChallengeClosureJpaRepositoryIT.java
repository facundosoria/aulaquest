package ar.edu.utn.frc.tup.p4.community.challenges.repositories;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.community.challenges.entities.ChallengeClosureEntity;
import ar.edu.utn.frc.tup.p4.community.challenges.entities.ChallengeClosureId;
import ar.edu.utn.frc.tup.p4.community.support.AbstractIntegrationTest;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

class ChallengeClosureJpaRepositoryIT extends AbstractIntegrationTest {

    private static final UUID ORGANIZATION_ID = TestOrganizations.ORGANIZATION_ID;

    @Autowired
    private ChallengeClosureJpaRepository repository;

    @Autowired
    private TransactionTemplate transactionTemplate;

    private UUID cohortId;
    private UUID challengeId;
    private UUID userId;

    @BeforeEach
    void setUpCohort() {
        cohortId = UUID.randomUUID();
        challengeId = UUID.randomUUID();
        userId = UUID.randomUUID();

        jdbc.update("INSERT INTO cohort_communities (cohort_id, organization_id, course_base_id, name, status) "
                + "VALUES (?, ?, ?, 'Cohorte Retos', 'ACTIVE')",
                cohortId, ORGANIZATION_ID, UUID.randomUUID());
    }

    @Test
    @DisplayName("insertIfAbsent inserts new closure and is idempotent on duplicate key")
    void insertIfAbsent_idempotency() {
        final Instant t1 = Instant.parse("2026-10-25T10:00:00Z");
        final Instant t2 = Instant.parse("2026-10-25T11:00:00Z");

        final int inserted1 = transactionTemplate.execute(status ->
                repository.insertIfAbsent(userId, challengeId, cohortId, ORGANIZATION_ID, t1, "CHALLENGE_COMPLETED")
        );
        assertThat(inserted1).isEqualTo(1);

        // Second attempt with different timestamp should be ignored by ON CONFLICT DO NOTHING
        final int inserted2 = transactionTemplate.execute(status ->
                repository.insertIfAbsent(userId, challengeId, cohortId, ORGANIZATION_ID, t2, "CHALLENGE_COMPLETED")
        );
        assertThat(inserted2).isZero();

        final Optional<ChallengeClosureEntity> closure = repository.findById(
                new ChallengeClosureId(userId, challengeId, cohortId, ORGANIZATION_ID));
        assertThat(closure).isPresent();
        assertThat(closure.get().getClosedAt()).isEqualTo(t1);
        assertThat(closure.get().getSourceEventType()).isEqualTo("CHALLENGE_COMPLETED");
    }

    @Test
    @DisplayName("insertIfAbsent treats a different user or challenge as a distinct closure")
    void insertIfAbsent_distinctKeysAreIndependent() {
        final Instant now = Instant.parse("2026-10-25T10:00:00Z");
        final UUID otherUser = UUID.randomUUID();
        final UUID otherChallenge = UUID.randomUUID();

        final int first = transactionTemplate.execute(status ->
                repository.insertIfAbsent(userId, challengeId, cohortId, ORGANIZATION_ID, now, "CHALLENGE_COMPLETED"));
        final int otherUserInsert = transactionTemplate.execute(status ->
                repository.insertIfAbsent(otherUser, challengeId, cohortId, ORGANIZATION_ID, now, "CHALLENGE_COMPLETED"));
        final int otherChallengeInsert = transactionTemplate.execute(status ->
                repository.insertIfAbsent(userId, otherChallenge, cohortId, ORGANIZATION_ID, now, "CHALLENGE_COMPLETED"));

        assertThat(first).isEqualTo(1);
        assertThat(otherUserInsert).isEqualTo(1);
        assertThat(otherChallengeInsert).isEqualTo(1);
        assertThat(repository.findById(new ChallengeClosureId(userId, otherChallenge, cohortId, ORGANIZATION_ID)))
                .get().extracting(ChallengeClosureEntity::getSourceEventType).isEqualTo("CHALLENGE_COMPLETED");
    }

    @Test
    @DisplayName("existsByUserIdAndChallengeIdAndCohortIdAndOrganizationIdAndSourceEventTypeIn filters by allowed event types")
    void existsByUserIdAndChallengeId_eventTypesFiltering() {
        final Instant now = Instant.now();
        transactionTemplate.execute(status ->
                repository.insertIfAbsent(userId, challengeId, cohortId, ORGANIZATION_ID, now, "CHALLENGE_COMPLETED")
        );

        final boolean existsCompleted = repository.existsByUserIdAndChallengeIdAndCohortIdAndOrganizationIdAndSourceEventTypeIn(
                userId, challengeId, cohortId, ORGANIZATION_ID, List.of("CHALLENGE_COMPLETED"));
        assertThat(existsCompleted).isTrue();

        final boolean existsOther = repository.existsByUserIdAndChallengeIdAndCohortIdAndOrganizationIdAndSourceEventTypeIn(
                userId, challengeId, cohortId, ORGANIZATION_ID, List.of("CHALLENGE_EXPIRED", "CHALLENGE_FAILED"));
        assertThat(existsOther).isFalse();

        final boolean existsDifferentUser = repository.existsByUserIdAndChallengeIdAndCohortIdAndOrganizationIdAndSourceEventTypeIn(
                UUID.randomUUID(), challengeId, cohortId, ORGANIZATION_ID, List.of("CHALLENGE_COMPLETED"));
        assertThat(existsDifferentUser).isFalse();
    }
}
