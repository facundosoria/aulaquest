package ar.edu.utn.frc.tup.p4.attempts;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.PostgresTestDatabase;
import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.service.PracticalProvisioningTransactions;
import ar.edu.utn.frc.tup.p4.challenges.ChallengeWebFixture;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.integration.market.client.ReservationOutcome;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** PostgreSQL row-lock evidence for late reservation replies. */
@SpringBootTest(classes = ChallengeWebFixture.class)
@Import(PracticalProvisioningTransactions.class)
class ReservationRejectionPostgresTest {
    private static final PostgresTestDatabase DATABASE = PostgresTestDatabase.forClass(ReservationRejectionPostgresTest.class);

    @Autowired private ChallengeRepository challenges;
    @Autowired private ChallengeVersionRepository versions;
    @Autowired private AttemptRepository attempts;
    @Autowired private PracticalProvisioningTransactions checkpoints;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", DATABASE::getJdbcUrl);
        properties.add("spring.datasource.username", DATABASE::getUsername);
        properties.add("spring.datasource.password", DATABASE::getPassword);
        properties.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        properties.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        properties.add("spring.flyway.enabled", () -> "true");
    }

    @Test
    void rejectionFencesConcurrentLateSuccessAndLeavesCompensationOwed() throws Exception {
        UUID id = pending();
        checkpoints.beginReservation(id, true);
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch answer = new CountDownLatch(1);
        try (var executor = Executors.newSingleThreadExecutor()) {
            var lateSuccess = executor.submit(() -> {
                entered.countDown();
                if (!answer.await(10, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("Timed out waiting for rejection");
                }
                return checkpoints.confirmReservation(id, new ReservationOutcome("late-hold", List.of()),
                        ChallengeCategory.NORMAL, 1);
            });
            try {
                assertThat(entered.await(10, TimeUnit.SECONDS)).isTrue();
                assertThat(checkpoints.rejectReservation(id, 1, false, UUID.randomUUID())).isNotNull();
            } finally {
                answer.countDown();
            }
            lateSuccess.get(20, TimeUnit.SECONDS);
        }
        AttemptEntity stored = attempts.findById(id).orElseThrow();
        assertThat(stored.getStatus()).isEqualTo(AttemptStatus.PROVISIONING);
        assertThat(stored.getReservationRequestedAt()).isNotNull();
        assertThat(stored.getReservationConfirmedAt()).isNull();
        assertThat(stored.getLifeHoldId()).isNull();
        assertThat(stored.getReleaseRequestedAt()).isNotNull();
        assertThat(stored.getReleaseConfirmedAt()).isNull();
        assertThat(stored.getPracticalAbortRequestedAt()).isNotNull();
    }

    @Test
    void previousRoundRejectionAndReleaseResponsesCannotChangeNewRound() {
        UUID id = pending();
        checkpoints.beginReservation(id, true);
        UUID firstKey = UUID.randomUUID();
        checkpoints.beginRelease(id, firstKey);
        checkpoints.confirmRelease(id, 1, firstKey);
        checkpoints.beginReservation(id, true);
        UUID secondKey = UUID.randomUUID();
        checkpoints.beginRelease(id, secondKey);

        assertThat(checkpoints.rejectReservation(id, 1, false, UUID.randomUUID())).isNull();
        checkpoints.confirmRelease(id, 1, firstKey);
        checkpoints.requireReleaseReconciliation(id, 1, firstKey);

        AttemptEntity stored = attempts.findById(id).orElseThrow();
        assertThat(stored.getReservationGeneration()).isEqualTo(2);
        assertThat(stored.getReleaseKey()).isEqualTo(secondKey);
        assertThat(stored.getReleaseRequestedAt()).isNotNull();
        assertThat(stored.getReleaseConfirmedAt()).isNull();
        assertThat(stored.isReleaseReconciliationRequired()).isFalse();
        assertThat(stored.getPracticalAbortRequestedAt()).isNull();
    }

    private UUID pending() {
        UUID student = UUID.randomUUID();
        UUID challenge = UUID.randomUUID();
        UUID version = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now();
        challenges.saveAndFlush(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challenge).authorId(student).type(ChallengeType.PRACTICAL).status(ChallengeStatus.PUBLISHED)
                .currentVersion(1).createdBy(student).createdAt(now).build());
        versions.saveAndFlush(ChallengeVersionEntity.builder().id(version).challengeId(challenge).versionNumber(1)
                .title("Reservation race").difficulty(ChallengeDifficulty.MEDIUM).mandatory(true).retries(2)
                .approvalThreshold(60).createdBy(student).createdAt(now).build());
        UUID id = UUID.randomUUID();
        attempts.saveAndFlush(AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(id).studentId(student).challengeId(challenge).challengeVersionId(version).courseId(UUID.randomUUID())
                .category(ChallengeCategory.NORMAL).attemptNumber(1).status(AttemptStatus.PROVISIONING)
                .countsTowardBudget(false).reservationGeneration(1).createdBy(student).createdAt(now).build());
        return id;
    }
}
