package ar.edu.utn.frc.tup.p4.attempts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import ar.edu.utn.frc.tup.p4.PostgresTestDatabase;
import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.service.XpPenaltySourceRecorder;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeDifficulty;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.OutboxEventStatus;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptLifeDepletionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptLiquidationConfirmationEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptXpPenaltySourceEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLifeDepletionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptLiquidationConfirmationRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptXpPenaltySourceRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.EnableTransactionManagement;

/** PostgreSQL scenarios for the retry penalty facts frozen when a NORMAL attempt opens (D1, D4, D5). */
@SpringBootTest(classes = XpPenaltySourceScenariosTest.Persistence.class,
        properties = "spring.kafka.listener.auto-startup=false")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class XpPenaltySourceScenariosTest {
    static final LocalDateTime BASE_TIME = LocalDateTime.of(2026, 10, 4, 12, 0);
    static final UUID STUDENT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    static final UUID COURSE_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    static final UUID AUTHOR_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");

    static final PostgresTestDatabase DATABASE = PostgresTestDatabase.forClass(XpPenaltySourceScenariosTest.class);

    @Autowired XpPenaltySourceRecorder recorder;
    @Autowired JdbcTemplate jdbc;
    @Autowired ChallengeRepository challenges;
    @Autowired ChallengeVersionRepository versions;
    @Autowired AttemptRepository attempts;
    @Autowired AttemptResultRepository results;
    @Autowired OutboxEventRepository outbox;
    @Autowired AttemptLiquidationConfirmationRepository confirmations;
    @Autowired AttemptLifeDepletionRepository depletions;
    @Autowired AttemptXpPenaltySourceRepository sources;

    private int sequence;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", DATABASE::getJdbcUrl);
        properties.add("spring.datasource.username", DATABASE::getUsername);
        properties.add("spring.datasource.password", DATABASE::getPassword);
        properties.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        properties.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        properties.add("spring.flyway.enabled", () -> "true");
    }

    @BeforeEach
    void cleanDatabase() {
        jdbc.execute("TRUNCATE attempt_xp_penalty_source, attempt_life_depletion, attempt_liquidation_confirmation, "
                + "outbox_event, attempt_result, attempt, challenge_version, challenge CASCADE");
    }

    @Test
    void countsEveryEndingWithoutAPassOfTheSameSeriesAndNothingElse() {
        Series series = series();
        Series other = series();
        AttemptEntity failed = series.closed(AttemptStatus.COMPLETED, null, AcademicResultStatus.FAILED);
        AttemptEntity abandoned = series.closed(AttemptStatus.FAILED, "ABANDONED", null);
        AttemptEntity expired = series.closed(AttemptStatus.FAILED, "EXPIRED", null);
        series.closed(AttemptStatus.FAILED, "CANCELLED", null);
        AttemptEntity outsideBudget = series.closed(AttemptStatus.COMPLETED, null, AcademicResultStatus.FAILED);
        outsideBudget.setCountsTowardBudget(Boolean.FALSE);
        attempts.saveAndFlush(outsideBudget);
        other.closed(AttemptStatus.COMPLETED, null, AcademicResultStatus.FAILED);
        AttemptEntity opening = series.opening();

        recorder.freeze(opening);

        assertThat(frozen(opening, AttemptXpPenaltySourceEntity.FAILED_ATTEMPT))
                .extracting(AttemptXpPenaltySourceEntity::getSourceAttemptId, AttemptXpPenaltySourceEntity::getOutcome)
                .containsExactly(
                        tuple(failed.getId(), "FAILED"),
                        tuple(abandoned.getId(), "ABANDONED"),
                        tuple(expired.getId(), "EXPIRED"));
        assertThat(frozen(opening, AttemptXpPenaltySourceEntity.RECOVERY)).isEmpty();
    }

    @Test
    void onlyAConfirmedDebitIsALostLife() {
        Series series = series();
        AttemptEntity confirmed = series.closed(AttemptStatus.COMPLETED, null, AcademicResultStatus.FAILED);
        series.debitRequestedAndConfirmed(confirmed);
        AttemptEntity pending = series.closed(AttemptStatus.COMPLETED, null, AcademicResultStatus.FAILED);
        pending.setLifeDebitRequested(Boolean.TRUE);
        attempts.saveAndFlush(pending);
        AttemptEntity opening = series.opening();

        recorder.freeze(opening);

        assertThat(frozen(opening, AttemptXpPenaltySourceEntity.FAILED_ATTEMPT))
                .extracting(AttemptXpPenaltySourceEntity::getLifeLost).containsExactly(true, false);
    }

    @Test
    void aRecoveryCountsOnlyForTheSeriesWhoseLossLeftTheStudentAtZero() {
        Series challengeA = series();
        Series challengeB = series();
        AttemptEntity lastLife = challengeA.closed(AttemptStatus.COMPLETED, null, AcademicResultStatus.FAILED);
        UUID depletion = depleted(lastLife, Instant.parse("2026-10-04T10:00:00Z"), false);
        AttemptEntity recovery = passedRecovery(depletion);
        challengeB.closed(AttemptStatus.COMPLETED, null, AcademicResultStatus.FAILED);
        AttemptEntity backToA = challengeA.opening();
        AttemptEntity onB = challengeB.opening();

        recorder.freeze(backToA);
        recorder.freeze(onB);

        assertThat(frozen(backToA, AttemptXpPenaltySourceEntity.RECOVERY)).singleElement().satisfies(row -> {
            assertThat(row.getSourceAttemptId()).isEqualTo(recovery.getId());
            assertThat(row.getDepletionId()).isEqualTo(depletion);
        });
        assertThat(frozen(onB, AttemptXpPenaltySourceEntity.RECOVERY)).isEmpty();
    }

    @Test
    void aRecoveryOfAReversedDepletionDoesNotCountAndTwoRecoveriesCountTwice() {
        Series reversedSeries = series();
        AttemptEntity reversedLoss = reversedSeries.closed(AttemptStatus.COMPLETED, null, AcademicResultStatus.FAILED);
        passedRecovery(depleted(reversedLoss, Instant.parse("2026-10-04T09:00:00Z"), true));
        Series twice = series();
        AttemptEntity firstLoss = twice.closed(AttemptStatus.COMPLETED, null, AcademicResultStatus.FAILED);
        passedRecovery(depleted(firstLoss, Instant.parse("2026-10-04T10:00:00Z"), false));
        AttemptEntity secondLoss = twice.closed(AttemptStatus.COMPLETED, null, AcademicResultStatus.FAILED);
        passedRecovery(depleted(secondLoss, Instant.parse("2026-10-04T11:00:00Z"), false));
        AttemptEntity reversedOpening = reversedSeries.opening();
        AttemptEntity twiceOpening = twice.opening();

        recorder.freeze(reversedOpening);
        recorder.freeze(twiceOpening);

        assertThat(frozen(reversedOpening, AttemptXpPenaltySourceEntity.RECOVERY)).isEmpty();
        assertThat(frozen(twiceOpening, AttemptXpPenaltySourceEntity.RECOVERY))
                .extracting(AttemptXpPenaltySourceEntity::getPosition).containsExactly(1, 2);
    }

    private List<AttemptXpPenaltySourceEntity> frozen(AttemptEntity opening, String kind) {
        return sources.findByAttemptIdOrderByKindAscPositionAsc(opening.getId()).stream()
                .filter(row -> row.getKind().equals(kind)).toList();
    }

    private UUID depleted(AttemptEntity failure, Instant at, boolean reversed) {
        UUID eventId = UUID.randomUUID();
        depletions.saveAndFlush(new AttemptLifeDepletionEntity(eventId, failure.getId(),
                TestOrganizations.TEST_ORGANIZATION, STUDENT_ID, COURSE_ID, at, at, reversed));
        return eventId;
    }

    private AttemptEntity passedRecovery(UUID depletionId) {
        Series recoverySeries = series();
        AttemptEntity recovery = recoverySeries.attempt(ChallengeCategory.RECOVERY, AttemptStatus.COMPLETED, null);
        recovery.setAttemptNumber(null);
        recovery.setDepletionId(depletionId);
        attempts.saveAndFlush(recovery);
        recoverySeries.result(recovery, AcademicResultStatus.PASSED);
        return recovery;
    }

    private Series series() {
        UUID challengeId = UUID.randomUUID();
        challenges.saveAndFlush(ChallengeEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(challengeId).authorId(AUTHOR_ID).type(ChallengeType.THEORETICAL).status(ChallengeStatus.PUBLISHED)
                .currentVersion(1).createdBy(AUTHOR_ID).createdAt(BASE_TIME.minusDays(1)).build());
        UUID versionId = versions.saveAndFlush(ChallengeVersionEntity.builder().id(UUID.randomUUID())
                .challengeId(challengeId).versionNumber(1).title("Penalty series")
                .difficulty(ChallengeDifficulty.MEDIUM).retries(0).approvalThreshold(60).mandatory(true)
                .createdBy(AUTHOR_ID).createdAt(BASE_TIME.minusDays(1)).build()).getId();
        return new Series(challengeId, versionId);
    }

    private final class Series {
        private final UUID challengeId;
        private final UUID versionId;
        private int number;

        Series(UUID challengeId, UUID versionId) {
            this.challengeId = challengeId;
            this.versionId = versionId;
        }

        AttemptEntity closed(AttemptStatus status, String closureReason, AcademicResultStatus verdict) {
            AttemptEntity attempt = attempt(ChallengeCategory.NORMAL, status, closureReason);
            if (verdict != null) {
                result(attempt, verdict);
            }
            return attempt;
        }

        AttemptEntity opening() {
            return attempt(ChallengeCategory.NORMAL, AttemptStatus.PROVISIONING, null);
        }

        AttemptEntity attempt(ChallengeCategory category, AttemptStatus status, String closureReason) {
            number++;
            sequence++;
            boolean closed = status == AttemptStatus.COMPLETED || status == AttemptStatus.FAILED;
            return attempts.saveAndFlush(AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                    .id(UUID.randomUUID()).studentId(STUDENT_ID).challengeId(challengeId).challengeVersionId(versionId)
                    .courseId(COURSE_ID).category(category).attemptNumber(number).effectiveRetries(0)
                    .rewardParametersSnapshot(AttemptParameterFixtures.rewardSnapshot())
                    .status(status).closureReason(closureReason)
                    .completedAt(closed ? BASE_TIME.plusMinutes(sequence) : null)
                    .createdBy(STUDENT_ID).createdAt(BASE_TIME.plusMinutes(sequence)).build());
        }

        void result(AttemptEntity attempt, AcademicResultStatus verdict) {
            results.saveAndFlush(AttemptResultEntity.builder().id(UUID.randomUUID()).attemptId(attempt.getId())
                    .status(verdict).score(new BigDecimal(verdict == AcademicResultStatus.PASSED ? "90" : "20"))
                    .idempotencyKey(attempt.getId().toString()).createdBy(STUDENT_ID)
                    .evaluatedAt(BASE_TIME).build());
        }

        void debitRequestedAndConfirmed(AttemptEntity attempt) {
            attempt.setLifeDebitRequested(Boolean.TRUE);
            attempts.saveAndFlush(attempt);
            UUID closureId = UUID.randomUUID();
            outbox.saveAndFlush(OutboxEventEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                    .id(closureId).aggregateType("Attempt").aggregateId(attempt.getId())
                    .messageKey(STUDENT_ID.toString()).eventType("CHALLENGE_COMPLETED").payload("{}")
                    .status(OutboxEventStatus.PUBLISHED).createdBy(STUDENT_ID).createdAt(BASE_TIME)
                    .attemptCount(0).build());
            confirmations.saveAndFlush(new AttemptLiquidationConfirmationEntity(UUID.randomUUID(), closureId,
                    attempt.getId(), Instant.now()));
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @EntityScan(basePackageClasses = ChallengeEntity.class)
    @EnableJpaRepositories(basePackageClasses = ChallengeRepository.class)
    @EnableTransactionManagement
    @Import(XpPenaltySourceRecorder.class)
    static class Persistence {
    }
}
