package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.dtos.FieldValidationErrorCodeDto;
import ar.edu.utn.frc.tup.p4.dtos.FieldValidationErrorDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortStreakSettings;
import ar.edu.utn.frc.tup.p4.entities.StreakDayRule;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class StreakSettingsTest {

    private static final String ZONE = "America/Argentina/Cordoba";

    private static StreakSettings valid() {
        return StreakSettings.defaults(ZONE);
    }

    private static List<String> fields(StreakSettings settings) {
        return settings.violations().stream().map(FieldValidationErrorDto::getField).toList();
    }

    @Test
    void theDefaultsAreAllOffWithTheValuesOfTheContract() {
        StreakSettings defaults = valid();

        assertThat(defaults.violations()).isEmpty();
        assertThat(defaults.timezone()).isEqualTo(ZONE);
        assertThat(defaults.dailyGoal()).isEqualTo(
                new StreakSettings.DailyGoal(false, 3, new StreakSettings.Bonus(50, 100)));
        assertThat(defaults.dailyStreak()).isEqualTo(new StreakSettings.DailyStreak(false,
                StreakDayRule.ANY_PASSED, 3, new StreakSettings.Bonus(20, 40),
                new StreakSettings.Boost(10, 5, 30)));
        assertThat(defaults.challengeStreak()).isEqualTo(new StreakSettings.ChallengeStreak(false, 3,
                new StreakSettings.Bonus(5, 10), new StreakSettings.Boost(5, 1, 20)));
    }

    @Test
    void zeroIsAValidBonusAndBoostButNotATargetOrAStep() {
        StreakSettings settings = new StreakSettings(ZONE,
                new StreakSettings.DailyGoal(true, 0, new StreakSettings.Bonus(0, 0)),
                new StreakSettings.DailyStreak(true, StreakDayRule.DAILY_GOAL, 0,
                        new StreakSettings.Bonus(0, 0), new StreakSettings.Boost(0, 0, 0)),
                new StreakSettings.ChallengeStreak(true, 0,
                        new StreakSettings.Bonus(0, 0), new StreakSettings.Boost(0, 0, 0)));

        assertThat(fields(settings)).containsExactly(
                "dailyGoal.targetChallenges",
                "dailyStreak.minDays",
                "dailyStreak.boostEveryDays",
                "challengeStreak.minChallenges",
                "challengeStreak.boostEveryChallenges");
        assertThat(settings.violations()).allSatisfy(error -> {
            assertThat(error.getCode()).isEqualTo(FieldValidationErrorCodeDto.OUT_OF_RANGE);
            assertThat(error.getParams()).containsEntry("min", 1);
        });
    }

    @Test
    void aNegativeBonusOrBoostIsOutOfRange() {
        StreakSettings settings = new StreakSettings(ZONE,
                new StreakSettings.DailyGoal(true, 3, new StreakSettings.Bonus(-1, 0)),
                valid().dailyStreak(),
                new StreakSettings.ChallengeStreak(true, 3,
                        new StreakSettings.Bonus(0, -5), new StreakSettings.Boost(5, -1, -1)));

        assertThat(fields(settings)).containsExactly(
                "dailyGoal.bonusXp",
                "challengeStreak.bonusCoins",
                "challengeStreak.boostStepPercent",
                "challengeStreak.boostMaxPercent");
    }

    @Test
    void everyFieldIsRequired() {
        StreakSettings empty = new StreakSettings(null,
                new StreakSettings.DailyGoal(null, null, null),
                new StreakSettings.DailyStreak(null, null, null, null, null),
                null);

        assertThat(fields(empty)).containsExactly(
                "timezone",
                "dailyGoal.enabled",
                "dailyGoal.targetChallenges",
                "dailyGoal.bonusXp",
                "dailyGoal.bonusCoins",
                "dailyStreak.enabled",
                "dailyStreak.dayRule",
                "dailyStreak.minDays",
                "dailyStreak.bonusXp",
                "dailyStreak.bonusCoins",
                "dailyStreak.boostEveryDays",
                "dailyStreak.boostStepPercent",
                "dailyStreak.boostMaxPercent",
                "challengeStreak");
        assertThat(empty.violations()).allSatisfy(error ->
                assertThat(error.getCode()).isEqualTo(FieldValidationErrorCodeDto.REQUIRED));
    }

    @Test
    void theTimezoneIsAnIanaZone() {
        StreakSettings madeUp = new StreakSettings("Mars/Olympus",
                valid().dailyGoal(), valid().dailyStreak(), valid().challengeStreak());
        StreakSettings tooLong = new StreakSettings("America/" + "x".repeat(70),
                valid().dailyGoal(), valid().dailyStreak(), valid().challengeStreak());
        StreakSettings utc = new StreakSettings("UTC",
                valid().dailyGoal(), valid().dailyStreak(), valid().challengeStreak());

        assertThat(madeUp.violations()).singleElement().satisfies(error -> {
            assertThat(error.getField()).isEqualTo("timezone");
            assertThat(error.getCode()).isEqualTo(FieldValidationErrorCodeDto.INVALID_VALUE);
        });
        assertThat(fields(tooLong)).containsExactly("timezone");
        assertThat(utc.violations()).isEmpty();
    }

    @Test
    void theEntityKeepsEveryValueItIsGiven() {
        StreakSettings settings = new StreakSettings("UTC",
                new StreakSettings.DailyGoal(true, 4, new StreakSettings.Bonus(60, 0)),
                new StreakSettings.DailyStreak(true, StreakDayRule.DAILY_GOAL, 2,
                        new StreakSettings.Bonus(0, 15), new StreakSettings.Boost(7, 3, 21)),
                new StreakSettings.ChallengeStreak(false, 6,
                        new StreakSettings.Bonus(8, 9), new StreakSettings.Boost(4, 2, 12)));
        UUID cohortId = UUID.randomUUID();
        UUID user = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.of(2026, 10, 29, 12, 0);
        CourseCohortStreakSettings entity = new CourseCohortStreakSettings(cohortId);

        entity.apply(settings, user, now);

        assertThat(entity.toSettings()).isEqualTo(settings);
        assertThat(entity.getCourseCohortId()).isEqualTo(cohortId);
        assertThat(entity.getUpdatedBy()).isEqualTo(user);
        assertThat(entity.getUpdatedAt()).isEqualTo(now);
    }
}
