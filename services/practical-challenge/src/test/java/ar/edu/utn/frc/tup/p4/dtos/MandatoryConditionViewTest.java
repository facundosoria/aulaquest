package ar.edu.utn.frc.tup.p4.dtos;

import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MandatoryConditionViewTest {

    private static PracticalChallengeEntity challenge(String typeId) {
        return PracticalChallengeEntity.builder().id("challenge-1")
                .challengeType(ChallengeTypeEntity.builder().id(typeId).build()).build();
    }

    @Test
    void aBugFixingChallengeCarriesTheRuleVersionPinnedToTheAttempt() {
        assertThat(MandatoryConditionView.of(challenge("java-bug-fixing-v1"), 1))
                .isEqualTo(new MandatoryConditionView("BUG_FIXING", 1));
    }

    @Test
    void anAttemptUnderTheHistoricalRuleHasNoVersion() {
        assertThat(MandatoryConditionView.of(challenge("java-bug-fixing-v1"), null))
                .isEqualTo(new MandatoryConditionView("BUG_FIXING", null));
    }

    @Test
    void aRefactoringChallengeHasNoVersionedRule() {
        assertThat(MandatoryConditionView.of(challenge("java-refactoring-v1"), 1))
                .isEqualTo(new MandatoryConditionView("REFACTORING", null));
    }

    @Test
    void everyOtherTypeAndAnUnknownChallengeHaveNoMandatoryCondition() {
        assertThat(MandatoryConditionView.of(challenge("java-algorithms-auto-tests-v1"), 1)).isNull();
        assertThat(MandatoryConditionView.of(PracticalChallengeEntity.builder().id("x").build(), 1)).isNull();
        assertThat(MandatoryConditionView.of(null, 1)).isNull();
    }

    @Test
    void itSerializesInSnakeCaseAndOmitsWhatIsAbsent() throws Exception {
        var mapper = new ObjectMapper();

        assertThat(mapper.writeValueAsString(new MandatoryConditionView("BUG_FIXING", 1)))
                .isEqualTo("{\"kind\":\"BUG_FIXING\",\"rule_version\":1}");
        assertThat(mapper.writeValueAsString(new MandatoryConditionView("REFACTORING", null)))
                .isEqualTo("{\"kind\":\"REFACTORING\"}");
    }
}
