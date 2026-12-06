package ar.edu.utn.frc.tup.p4.shared.persistence.repository;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptExperienceModifierEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.StudentStreakClaimEntity;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;

/**
 * Behaviour of the streak claim and modifier persistence on the H2 schema generated from the
 * entities. The partial unique index, the check constraints and the snapshot upsert are
 * PostgreSQL-specific and are proven by {@code DualStreaksMigrationTest}.
 */
@SpringBootTest
@Transactional
@TestPropertySource(properties =
        "spring.datasource.url=jdbc:h2:mem:streak-claims;MODE=PostgreSQL;DB_CLOSE_ON_EXIT=FALSE")
class StudentStreakClaimRepositoryTest {

    private static final LocalDate DAY = LocalDate.of(2026, 10, 22);
    private static final int XP = 20;
    private static final int COINS = 5;
    private static final int LENGTH = 4;

    @Autowired
    private StudentStreakClaimRepository claims;
    @Autowired
    private AttemptExperienceModifierRepository modifiers;
    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void insertsOneClaimPerAttemptAndTypeAndReadsItBack() {
        UUID attempt = UUID.randomUUID();
        UUID cohort = UUID.randomUUID();
        UUID student = UUID.randomUUID();

        int first = claims.insertIfAbsent(claim(attempt, cohort, student, "DAILY_GOAL", DAY));
        int duplicate = claims.insertIfAbsent(claim(attempt, cohort, student, "DAILY_GOAL", DAY));
        int otherType = claims.insertIfAbsent(claim(attempt, cohort, student, "CHALLENGE_STREAK", null));

        assertThat(first).isEqualTo(1);
        assertThat(duplicate).isZero();
        assertThat(otherType).isEqualTo(1);
        assertThat(claims.findByAttemptId(attempt))
                .extracting(StudentStreakClaimEntity::getType)
                .containsExactlyInAnyOrder("DAILY_GOAL", "CHALLENGE_STREAK");
        StudentStreakClaimEntity goal = claims.findByAttemptId(attempt).stream()
                .filter(claim -> "DAILY_GOAL".equals(claim.getType())).findFirst().orElseThrow();
        assertThat(goal.getClaimDate()).isEqualTo(DAY);
        assertThat(goal.getStreakLength()).isEqualTo(LENGTH);
        assertThat(goal.getBonusXp()).isEqualTo(XP);
        assertThat(goal.getBonusCoins()).isEqualTo(COINS);
    }

    @Test
    void tellsWhetherADailyClaimTypeIsTakenForTheDay() {
        UUID cohort = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        claims.insertIfAbsent(claim(UUID.randomUUID(), cohort, student, "DAILY_STREAK", DAY));

        assertThat(claims.existsByCourseCohortIdAndUserIdAndTypeAndClaimDate(
                cohort, student, "DAILY_STREAK", DAY)).isTrue();
        assertThat(claims.existsByCourseCohortIdAndUserIdAndTypeAndClaimDate(
                cohort, student, "DAILY_GOAL", DAY)).isFalse();
        assertThat(claims.existsByCourseCohortIdAndUserIdAndTypeAndClaimDate(
                cohort, student, "DAILY_STREAK", DAY.plusDays(1))).isFalse();
    }

    @Test
    void deletesOnlyTheClaimsOfTheRectifiedAttempt() {
        UUID cohort = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        UUID rectified = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        claims.insertIfAbsent(claim(rectified, cohort, student, "DAILY_GOAL", DAY));
        claims.insertIfAbsent(claim(other, cohort, student, "DAILY_STREAK", DAY));

        claims.deleteByAttemptId(rectified);

        assertThat(claims.findByAttemptId(rectified)).isEmpty();
        assertThat(claims.findByAttemptId(other)).hasSize(1);
    }

    @Test
    void persistsTheStreakColumnsOfAModifier() {
        UUID attempt = UUID.randomUUID();
        modifiers.saveAndFlush(AttemptExperienceModifierEntity.builder()
                .id(UUID.randomUUID()).attemptId(attempt).type("DAILY_STREAK_BOOST")
                .bonusXp(7).streakLength(12).boostPercent(10).position(1).build());
        modifiers.saveAndFlush(AttemptExperienceModifierEntity.builder()
                .id(UUID.randomUUID()).attemptId(attempt).type("DAILY_STREAK")
                .bonusXp(XP).streakLength(LENGTH).bonusCoins(BigDecimal.valueOf(COINS)).position(2).build());

        var stored = modifiers.findByAttemptIdOrderByPosition(attempt);

        assertThat(stored).hasSize(2);
        assertThat(stored.get(0).getBoostPercent()).isEqualTo(10);
        assertThat(stored.get(0).getStreakLength()).isEqualTo(12);
        assertThat(stored.get(0).getBonusCoins()).isNull();
        assertThat(stored.get(1).getBonusCoins()).isEqualByComparingTo(BigDecimal.valueOf(COINS));
        assertThat(stored.get(1).getBoostPercent()).isNull();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM attempt_experience_modifier "
                + "WHERE attempt_id = ?", Integer.class, attempt)).isEqualTo(2);
    }

    private static StudentStreakClaimEntity claim(UUID attempt, UUID cohort, UUID student,
            String type, LocalDate day) {
        return StudentStreakClaimEntity.builder()
                .id(UUID.randomUUID())
                .courseCohortId(cohort)
                .userId(student)
                .attemptId(attempt)
                .type(type)
                .claimDate(day)
                .streakLength(LENGTH)
                .bonusXp(XP)
                .bonusCoins(COINS)
                .build();
    }
}
