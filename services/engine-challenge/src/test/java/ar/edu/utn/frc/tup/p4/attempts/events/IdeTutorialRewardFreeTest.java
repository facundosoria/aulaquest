package ar.edu.utn.frc.tup.p4.attempts.events;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptRewardRules;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.events.ChallengeClosureResources;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** El tutorial del IDE nunca lleva monedas, XP ni vidas en su evento de cierre, pase lo que pase con el intento. */
class IdeTutorialRewardFreeTest {
    private final AttemptClosureEventAssembler assembler = new AttemptClosureEventAssembler(
            new AttemptRewardRules(), Clock.systemUTC());

    private static AttemptEntity attemptWithStoredRewards() {
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .effectiveRetries(0).id(UUID.randomUUID()).studentId(UUID.randomUUID())
                .category(ChallengeCategory.NORMAL).lifeHoldId("hold-1")
                .completedAt(LocalDateTime.of(2026, 11, 20, 10, 0)).build();
        attempt.setCoins(new BigDecimal("50.00"));
        attempt.setExperience(300);
        return attempt;
    }

    private static ChallengeEntity challenge(boolean tutorial) {
        return ChallengeEntity.builder().id(UUID.randomUUID()).ideTutorial(tutorial).build();
    }

    private ChallengeClosureResources closeWith(ChallengeEntity challenge, AcademicResultStatus verdict) {
        AttemptResultEntity result = AttemptResultEntity.builder().status(verdict).score(new BigDecimal("100")).build();
        return assembler.completed(attemptWithStoredRewards(), null, challenge, result).payload().resources();
    }

    @ParameterizedTest
    @EnumSource(value = AcademicResultStatus.class, names = {"PASSED", "FAILED"})
    void aTutorialNeverCarriesCoinsExperienceOrLives(AcademicResultStatus verdict) {
        ChallengeClosureResources resources = closeWith(challenge(true), verdict);

        assertThat(resources.coins()).isEqualByComparingTo("0");
        assertThat(resources.xp()).isZero();
        assertThat(resources.addLive()).isFalse();
        assertThat(resources.subtractLive()).isFalse();
    }

    @Test
    void theClosureEventTellsRoadmapItIsTheTutorialAndOnlyThen() {
        AttemptResultEntity result = AttemptResultEntity.builder()
                .status(AcademicResultStatus.PASSED).score(new BigDecimal("100")).build();

        assertThat(assembler.completed(attemptWithStoredRewards(), null, challenge(true), result)
                .payload().ideTutorial()).isTrue();
        assertThat(assembler.completed(attemptWithStoredRewards(), null, challenge(false), result)
                .payload().ideTutorial()).isNull();
        assertThat(assembler.completed(attemptWithStoredRewards(), null, null, result)
                .payload().ideTutorial()).isNull();
    }

    @Test
    void aNormalChallengeKeepsTheValuesStoredInTheAttempt() {
        ChallengeClosureResources resources = closeWith(challenge(false), AcademicResultStatus.PASSED);

        assertThat(resources.coins()).isEqualByComparingTo("50.00");
        assertThat(resources.xp()).isEqualTo(300);
    }

    @Test
    void aFailedNormalChallengeStillCostsTheLifeItHolds() {
        ChallengeClosureResources resources = closeWith(challenge(false), AcademicResultStatus.FAILED);

        assertThat(resources.subtractLive()).isTrue();
    }

    @Test
    void aMissingChallengeBehavesAsANormalOne() {
        ChallengeClosureResources resources = closeWith(null, AcademicResultStatus.PASSED);

        assertThat(resources.xp()).isEqualTo(300);
    }
}
