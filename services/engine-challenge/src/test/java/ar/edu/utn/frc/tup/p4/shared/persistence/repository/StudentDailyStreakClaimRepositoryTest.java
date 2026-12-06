package ar.edu.utn.frc.tup.p4.shared.persistence.repository;

import static org.assertj.core.api.Assertions.assertThat;
import ar.edu.utn.frc.tup.p4.TestOrganizations;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.StudentDailyStreakClaimEntity;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;

/**
 * Behaviour of the daily-streak claim existence lookup.
 *
 * <p>The derived query has to distinguish the three dimensions of the unique key: course
 * cohort, student and local day. The rows are inserted with JDBC because the H2 schema is
 * generated from the entity, which leaves {@code created_at} without the PostgreSQL default;
 * {@code StudentDailyStreakClaimMigrationTest} proves the default and the constraints against
 * real PostgreSQL.
 */
@SpringBootTest
@Transactional
@TestPropertySource(properties =
        "spring.datasource.url=jdbc:h2:mem:daily-streak-claims;MODE=PostgreSQL;DB_CLOSE_ON_EXIT=FALSE")
class StudentDailyStreakClaimRepositoryTest {

    private static final LocalDate CLAIM_DATE = LocalDate.of(2026, 10, 22);
    private static final Instant CREATED_AT = Instant.parse("2026-10-22T15:30:00Z");
    private static final int BONUS_XP = 50;
    private static final int BONUS_COINS = 10;

    @Autowired
    private StudentDailyStreakClaimRepository claims;
    @Autowired
    private AttemptRepository attempts;
    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void findsTheClaimOnlyForTheSameCohortStudentAndDay() {
        UUID cohort = UUID.randomUUID();
        UUID otherCohort = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        UUID otherStudent = UUID.randomUUID();
        AttemptEntity attempt = saveAttempt(cohort);
        insertClaim(cohort, student, CLAIM_DATE, attempt.getId(), CREATED_AT);

        assertThat(claims.existsByOrganizationIdAndCourseCohortIdAndUserIdAndClaimDate(
                TestOrganizations.TEST_ORGANIZATION, cohort, student, CLAIM_DATE)).isTrue();
        assertThat(claims.existsByOrganizationIdAndCourseCohortIdAndUserIdAndClaimDate(
                UUID.randomUUID(), cohort, student, CLAIM_DATE)).isFalse();
        assertThat(claims.existsByOrganizationIdAndCourseCohortIdAndUserIdAndClaimDate(
                TestOrganizations.TEST_ORGANIZATION, otherCohort, student, CLAIM_DATE)).isFalse();
        assertThat(claims.existsByOrganizationIdAndCourseCohortIdAndUserIdAndClaimDate(
                TestOrganizations.TEST_ORGANIZATION, cohort, otherStudent, CLAIM_DATE)).isFalse();
        assertThat(claims.existsByOrganizationIdAndCourseCohortIdAndUserIdAndClaimDate(
                TestOrganizations.TEST_ORGANIZATION, cohort, student, CLAIM_DATE.minusDays(1))).isFalse();
        assertThat(claims.existsByOrganizationIdAndCourseCohortIdAndUserIdAndClaimDate(
                TestOrganizations.TEST_ORGANIZATION, cohort, student, CLAIM_DATE.plusDays(1))).isFalse();
    }

    @Test
    void readsTheStoredClaimWithItsTriggeringAttempt() {
        UUID cohort = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        AttemptEntity attempt = saveAttempt(cohort);
        UUID claimId = insertClaim(cohort, student, CLAIM_DATE, attempt.getId(), CREATED_AT);

        StudentDailyStreakClaimEntity claim = claims.findById(claimId).orElseThrow();

        assertThat(claim.getCourseCohortId()).isEqualTo(cohort);
        assertThat(claim.getUserId()).isEqualTo(student);
        assertThat(claim.getClaimDate()).isEqualTo(CLAIM_DATE);
        assertThat(claim.getBonusXp()).isEqualTo(BONUS_XP);
        assertThat(claim.getBonusCoins()).isEqualTo(BONUS_COINS);
        assertThat(claim.getCreatedAt()).isEqualTo(CREATED_AT);
        assertThat(claim.getAttempt().getId()).isEqualTo(attempt.getId());
        assertThat(claim.getAttempt().getCourseId())
                .as("attempt.course_id currently carries the course cohort UUID")
                .isEqualTo(cohort);
    }

    @Test
    void keepsConsecutiveDaysInTheSameCohortAsIndependentClaims() {
        UUID cohort = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        AttemptEntity firstAttempt = saveAttempt(cohort);
        AttemptEntity secondAttempt = saveAttempt(cohort);
        insertClaim(cohort, student, CLAIM_DATE, firstAttempt.getId(), CREATED_AT);
        insertClaim(cohort, student, CLAIM_DATE.plusDays(1), secondAttempt.getId(),
                CREATED_AT.plusSeconds(86_400));

        assertThat(claims.existsByOrganizationIdAndCourseCohortIdAndUserIdAndClaimDate(
                TestOrganizations.TEST_ORGANIZATION, cohort, student, CLAIM_DATE)).isTrue();
        assertThat(claims.existsByOrganizationIdAndCourseCohortIdAndUserIdAndClaimDate(
                TestOrganizations.TEST_ORGANIZATION, cohort, student, CLAIM_DATE.plusDays(1))).isTrue();
        assertThat(claims.count()).isEqualTo(2);
    }

    @Test
    void savesAClaimAndReadsTheDatabaseGeneratedCreationTime() {
        jdbc.execute("ALTER TABLE student_daily_streak_claim "
                + "ALTER COLUMN created_at SET DEFAULT CURRENT_TIMESTAMP");
        UUID cohort = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        AttemptEntity attempt = saveAttempt(cohort);
        UUID claimId = UUID.randomUUID();

        StudentDailyStreakClaimEntity saved = claims.saveAndFlush(
                StudentDailyStreakClaimEntity.builder()
                        .id(claimId)
                        .organizationId(TestOrganizations.TEST_ORGANIZATION)
                        .courseCohortId(cohort)
                        .userId(student)
                        .claimDate(CLAIM_DATE)
                        .attempt(attempt)
                        .bonusXp(BONUS_XP)
                        .bonusCoins(BONUS_COINS)
                        .build());

        assertThat(saved.getCreatedAt()).isNotNull();
        assertThat(claims.existsByOrganizationIdAndCourseCohortIdAndUserIdAndClaimDate(
                TestOrganizations.TEST_ORGANIZATION, cohort, student, CLAIM_DATE)).isTrue();
        assertThat(jdbc.queryForObject(
                "SELECT attempt_id FROM student_daily_streak_claim WHERE id = ?",
                UUID.class, claimId)).isEqualTo(attempt.getId());
    }

    @Test
    void insertsOnlyOnceWithoutFailingTheCallerTransaction() {
        UUID cohort = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        AttemptEntity firstAttempt = saveAttempt(cohort);
        AttemptEntity secondAttempt = saveAttempt(cohort);
        UUID firstClaim = UUID.randomUUID();
        UUID secondClaim = UUID.randomUUID();

        int inserted = claims.insertIfAbsent(claim(firstClaim, cohort, student, CLAIM_DATE, firstAttempt));
        int duplicateDay = claims.insertIfAbsent(claim(
                secondClaim, cohort, student, CLAIM_DATE, secondAttempt));
        int duplicateAttempt = claims.insertIfAbsent(claim(
                UUID.randomUUID(), cohort, student, CLAIM_DATE.plusDays(1), firstAttempt));

        assertThat(inserted).isEqualTo(1);
        assertThat(duplicateDay).isZero();
        assertThat(duplicateAttempt).isZero();
        assertThat(claims.findByAttemptId(firstAttempt.getId())).isPresent();
        assertThat(claims.count()).isEqualTo(1);
        assertThat(attempts.count()).isEqualTo(2);
    }

    @Test
    void findsTheClaimOwnedByAnAttemptAndItsBonusSnapshot() {
        UUID cohort = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        AttemptEntity attempt = saveAttempt(cohort);
        UUID claimId = insertClaim(cohort, student, CLAIM_DATE, attempt.getId(), CREATED_AT);

        StudentDailyStreakClaimEntity claim = claims.findByAttemptId(attempt.getId()).orElseThrow();

        assertThat(claim.getId()).isEqualTo(claimId);
        assertThat(claim.getCourseCohortId()).isEqualTo(cohort);
        assertThat(claim.getUserId()).isEqualTo(student);
        assertThat(claim.getClaimDate()).isEqualTo(CLAIM_DATE);
        assertThat(claim.getBonusXp()).isEqualTo(BONUS_XP);
        assertThat(claim.getBonusCoins()).isEqualTo(BONUS_COINS);
        assertThat(claims.findByAttemptId(UUID.randomUUID())).isEmpty();
    }

    private AttemptEntity saveAttempt(UUID cohort) {
        LocalDateTime now = LocalDateTime.now().withNano(0);
        return attempts.saveAndFlush(AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .studentId(UUID.randomUUID())
                .challengeId(UUID.randomUUID())
                .challengeVersionId(UUID.randomUUID())
                .courseId(cohort)
                .category(ChallengeCategory.NORMAL)
                .attemptNumber(1)
                .status(AttemptStatus.COMPLETED)
                .startedAt(now.minusMinutes(5))
                .createdAt(now)
                .build());
    }

    private StudentDailyStreakClaimEntity claim(UUID id, UUID cohort, UUID student,
            LocalDate claimDate, AttemptEntity attempt) {
        return StudentDailyStreakClaimEntity.builder()
                .id(id)
                .organizationId(attempt.getOrganizationId())
                .courseCohortId(cohort)
                .userId(student)
                .claimDate(claimDate)
                .attempt(attempt)
                .bonusXp(BONUS_XP)
                .bonusCoins(BONUS_COINS)
                .build();
    }

    private UUID insertClaim(UUID cohort, UUID student, LocalDate claimDate, UUID attemptId, Instant createdAt) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO student_daily_streak_claim "
                        + "(id, organization_id, course_cohort_id, user_id, claim_date, attempt_id, bonus_xp, "
                        + "bonus_coins, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                id, TestOrganizations.TEST_ORGANIZATION, cohort, student, claimDate, attemptId, BONUS_XP, BONUS_COINS,
                OffsetDateTime.ofInstant(createdAt, ZoneOffset.UTC));
        return id;
    }
}
