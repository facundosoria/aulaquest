package ar.edu.utn.frc.tup.p4.attempts.events;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptRewardRules;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.events.ChallengeClosureBonus;
import ar.edu.utn.frc.tup.p4.shared.events.ChallengeClosureResources;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The completed event says which part of its coins and XP came from daily goal and streak bonuses (#607). */
class ClosureBonusBreakdownTest {
    private static final String DAILY_GOAL = "DAILY_GOAL";
    private static final String DAILY_STREAK = "DAILY_STREAK";
    private static final String CHALLENGE_STREAK = "CHALLENGE_STREAK";

    private final AttemptClosureEventAssembler assembler = new AttemptClosureEventAssembler(
            new AttemptRewardRules(), Clock.systemUTC());

    private static AttemptEntity passedAttempt(String coins, int xp) {
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .effectiveRetries(0).id(UUID.randomUUID()).studentId(UUID.randomUUID())
                .category(ChallengeCategory.NORMAL)
                .completedAt(LocalDateTime.of(2026, 11, 22, 10, 0)).build();
        attempt.setCoins(new BigDecimal(coins));
        attempt.setExperience(xp);
        return attempt;
    }

    private static AttemptResultEntity result(AcademicResultStatus verdict) {
        return AttemptResultEntity.builder().status(verdict).score(new BigDecimal("90")).build();
    }

    private static ChallengeEntity challenge(boolean tutorial) {
        return ChallengeEntity.builder().id(UUID.randomUUID()).ideTutorial(tutorial).build();
    }

    private ChallengeClosureResources close(AttemptEntity attempt, List<ChallengeClosureBonus> bonuses) {
        return assembler.completed(attempt, null, challenge(false), result(AcademicResultStatus.PASSED), bonuses)
                .payload().resources();
    }

    @Test
    void aDailyGoalBonusIsListedAsPartOfTheTotals() {
        ChallengeClosureResources resources = close(passedAttempt("214.00", 251),
                List.of(ChallengeClosureBonus.of(DAILY_GOAL, 114, 1)));

        assertThat(resources.coins()).isEqualByComparingTo("214.00");
        assertThat(resources.xp()).isEqualTo(251);
        assertThat(resources.bonuses()).containsExactly(ChallengeClosureBonus.of(DAILY_GOAL, 114, 1));
    }

    @Test
    void theTotalsStayTheSameWithOrWithoutTheBreakdown() {
        ChallengeClosureResources plain = close(passedAttempt("214.00", 251), List.of());
        ChallengeClosureResources detailed = close(passedAttempt("214.00", 251),
                List.of(ChallengeClosureBonus.of(DAILY_GOAL, 114, 1)));

        assertThat(detailed.coins()).isEqualByComparingTo(plain.coins());
        assertThat(detailed.xp()).isEqualTo(plain.xp());
    }

    @Test
    void everyBonusOfTheAttemptIsListedInItsOrder() {
        List<ChallengeClosureBonus> bonuses = List.of(
                ChallengeClosureBonus.of(DAILY_GOAL, 100, 50),
                ChallengeClosureBonus.of(DAILY_STREAK, 40, 20),
                ChallengeClosureBonus.of(CHALLENGE_STREAK, 10, 5));

        ChallengeClosureResources resources = close(passedAttempt("250.00", 175), bonuses);

        assertThat(resources.bonuses()).extracting(ChallengeClosureBonus::type)
                .containsExactly(DAILY_GOAL, DAILY_STREAK, CHALLENGE_STREAK);
    }

    @Test
    void theBonusesNeverAddUpToMoreThanTheTotals() {
        List<ChallengeClosureBonus> bonuses = List.of(
                ChallengeClosureBonus.of(DAILY_GOAL, 100, 50),
                ChallengeClosureBonus.of(CHALLENGE_STREAK, 10, 5));

        ChallengeClosureResources resources = close(passedAttempt("160.00", 155), bonuses);

        BigDecimal bonusCoins = resources.bonuses().stream()
                .map(ChallengeClosureBonus::coins).reduce(BigDecimal.ZERO, BigDecimal::add);
        int bonusXp = resources.bonuses().stream().mapToInt(ChallengeClosureBonus::xp).sum();
        assertThat(bonusCoins).isLessThanOrEqualTo(resources.coins());
        assertThat(bonusXp).isLessThanOrEqualTo(resources.xp());
    }

    @Test
    void anAttemptWithoutBonusesSendsAnEmptyList() {
        assertThat(close(passedAttempt("50.00", 100), List.of()).bonuses()).isEmpty();
    }

    @Test
    void aMissingBreakdownSendsAnEmptyListNotNull() {
        assertThat(close(passedAttempt("50.00", 100), null).bonuses()).isNotNull().isEmpty();
    }

    @Test
    void theFourArgumentCompletionSendsNoBonuses() {
        ChallengeClosureResources resources = assembler.completed(passedAttempt("50.00", 100), null,
                challenge(false), result(AcademicResultStatus.PASSED)).payload().resources();

        assertThat(resources.bonuses()).isEmpty();
    }

    @Test
    void anLlmBonusKeepsItsExperienceAndCarriesNoCoins() {
        AttemptEntity attempt = passedAttempt("0.00", 70);
        attempt.setCategory(ChallengeCategory.LLM);

        ChallengeClosureResources resources = close(attempt, List.of(ChallengeClosureBonus.of(DAILY_GOAL, 0, 20)));

        assertThat(resources.bonuses()).singleElement().satisfies(bonus -> {
            assertThat(bonus.coins()).isEqualByComparingTo("0");
            assertThat(bonus.xp()).isEqualTo(20);
        });
    }

    @Test
    void aBonusThatGrantsNothingIsLeftOut() {
        List<ChallengeClosureBonus> bonuses = List.of(
                ChallengeClosureBonus.of(DAILY_GOAL, 0, 0),
                ChallengeClosureBonus.of(CHALLENGE_STREAK, 10, 5));

        ChallengeClosureResources resources = close(passedAttempt("60.00", 105), bonuses);

        assertThat(resources.bonuses()).extracting(ChallengeClosureBonus::type).containsExactly(CHALLENGE_STREAK);
    }

    @Test
    void aNullBonusInTheListIsLeftOut() {
        List<ChallengeClosureBonus> bonuses = new ArrayList<>(Arrays.asList(
                null, ChallengeClosureBonus.of(DAILY_STREAK, 40, 20)));

        ChallengeClosureResources resources = close(passedAttempt("90.00", 120), bonuses);

        assertThat(resources.bonuses()).extracting(ChallengeClosureBonus::type).containsExactly(DAILY_STREAK);
    }

    @Test
    void aCoinsOnlyBonusIsStillListed() {
        ChallengeClosureResources resources = close(passedAttempt("140.00", 100),
                List.of(ChallengeClosureBonus.of(DAILY_STREAK, 40, 0)));

        assertThat(resources.bonuses()).containsExactly(ChallengeClosureBonus.of(DAILY_STREAK, 40, 0));
    }

    @Test
    void anXpOnlyBonusIsStillListed() {
        ChallengeClosureResources resources = close(passedAttempt("50.00", 120),
                List.of(ChallengeClosureBonus.of(CHALLENGE_STREAK, 0, 20)));

        assertThat(resources.bonuses()).containsExactly(ChallengeClosureBonus.of(CHALLENGE_STREAK, 0, 20));
    }

    @Test
    void theIdeTutorialNeverListsBonuses() {
        ChallengeClosureResources resources = assembler.completed(passedAttempt("214.00", 251), null,
                challenge(true), result(AcademicResultStatus.PASSED),
                List.of(ChallengeClosureBonus.of(DAILY_GOAL, 114, 1))).payload().resources();

        assertThat(resources.coins()).isEqualByComparingTo("0");
        assertThat(resources.bonuses()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"ABANDONED", "EXPIRED", "CANCELLED"})
    void anAbortedAttemptNeverListsBonuses(String reason) {
        ChallengeClosureResources resources = assembler.aborted(passedAttempt("214.00", 251), null, null,
                reason, null, null, null).payload().resources();

        assertThat(resources.bonuses()).isEmpty();
    }

    @Test
    void theListSentCannotBeChangedAfterwards() {
        List<ChallengeClosureBonus> bonuses = new ArrayList<>(List.of(ChallengeClosureBonus.of(DAILY_GOAL, 114, 1)));
        ChallengeClosureResources resources = close(passedAttempt("214.00", 251), bonuses);

        bonuses.add(ChallengeClosureBonus.of(DAILY_STREAK, 40, 20));

        assertThat(resources.bonuses()).hasSize(1);
    }
}
