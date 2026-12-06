package ar.edu.utn.frc.tup.p4.attempts.service.experience;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.tup.p4.attempts.model.ExperienceBreakdown;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.ExperienceAward;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.ModifierDetails;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.Xp;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The ledger keeps the identity total = start + rows + modifier deltas. */
class ExperienceLedgerTest {

    @Test
    void aFreshLedgerAwardsItsStartingAmountWithNoExplanation() {
        ExperienceAward award = new ExperienceLedger(Xp.of(50)).award();

        assertThat(award.experience()).isEqualTo(Xp.of(50));
        assertThat(award.breakdown().total()).isEqualTo(50);
        assertThat(award.breakdown().rows()).isEmpty();
        assertThat(award.breakdown().modifiers()).isEmpty();
    }

    @Test
    void rowsAndModifierDeltasMoveTheTotalTogether() {
        ExperienceLedger ledger = new ExperienceLedger(Xp.ZERO);
        ledger.addRows(Xp.of(100), List.of(new ExperienceBreakdown.Row("base", BigDecimal.valueOf(100))));
        ledger.add(ExperienceBreakdown.RETRY_PENALTY, Xp.of(-10), ModifierDetails.NONE);
        ledger.add(ExperienceBreakdown.DAILY_GOAL, Xp.of(5), ModifierDetails.bonus(2, 1));

        ExperienceAward award = ledger.award();

        assertThat(award.experience()).isEqualTo(Xp.of(95));
        assertThat(award.breakdown().total()).isEqualTo(95);
        assertThat(award.breakdown().rows()).hasSize(1);
        assertThat(award.breakdown().modifiers()).extracting(ExperienceBreakdown.Modifier::bonusXp)
                .containsExactly(-10, 5);
    }

    @Test
    void aPenaltyModifierPublishesItsCountedFactsAndCapFlag() {
        ExperienceLedger ledger = new ExperienceLedger(Xp.of(100));
        ledger.add(ExperienceBreakdown.RETRY_PENALTY, Xp.of(-30),
                ModifierDetails.penalty(new ModifierDetails.PenaltyShare(4, 30, true)));

        ExperienceBreakdown.Modifier modifier = ledger.award().breakdown().modifiers().get(0);

        assertThat(modifier.occurrences()).isEqualTo(4);
        assertThat(modifier.penaltyPercent()).isEqualTo(30);
        assertThat(modifier.capped()).isTrue();
        assertThat(modifier.boostPercent()).isNull();
        assertThat(modifier.effect()).isNull();
    }

    @Test
    void aModifierWithoutDetailsLeavesEveryOptionalFieldEmpty() {
        ExperienceLedger ledger = new ExperienceLedger(Xp.of(10));
        ledger.add(ExperienceBreakdown.CAP, Xp.of(-2), ModifierDetails.NONE);

        ExperienceBreakdown.Modifier modifier = ledger.award().breakdown().modifiers().get(0);

        assertThat(modifier.aiUsageScore()).isNull();
        assertThat(modifier.streakLength()).isNull();
        assertThat(modifier.bonusCoins()).isNull();
        assertThat(modifier.occurrences()).isNull();
        assertThat(modifier.capped()).isNull();
    }

    @Test
    void continuingAnAwardExplainsOnlyTheNextStepsChange() {
        ExperienceBreakdown.Modifier earlier = new ExperienceBreakdown.Modifier(ExperienceBreakdown.CAP, null, null,
                null, -5);
        ExperienceAward frozen = new ExperienceAward(Xp.of(75),
                new ExperienceBreakdown(75, List.of(new ExperienceBreakdown.Row("base", BigDecimal.valueOf(80))),
                        List.of(earlier)));

        ExperienceLedger ledger = ExperienceLedger.continuing(frozen);
        ledger.add(ExperienceBreakdown.DAILY_STREAK, Xp.of(20), ModifierDetails.bonus(4, 2));
        ExperienceAward next = ledger.award();

        assertThat(next.experience()).isEqualTo(Xp.of(95));
        assertThat(next.breakdown().rows()).hasSize(1);
        assertThat(next.breakdown().modifiers()).extracting(ExperienceBreakdown.Modifier::type)
                .containsExactly(ExperienceBreakdown.CAP, ExperienceBreakdown.DAILY_STREAK);
    }

    @Test
    void continuingToleratesAnAwardWhoseBreakdownHasNoLists() {
        ExperienceAward legacy = new ExperienceAward(Xp.of(40), new ExperienceBreakdown(40, null, null));

        ExperienceAward next = ExperienceLedger.continuing(legacy).award();

        assertThat(next.experience()).isEqualTo(Xp.of(40));
        assertThat(next.breakdown().rows()).isEmpty();
        assertThat(next.breakdown().modifiers()).isEmpty();
    }

    @Test
    void anIssuedAwardIsNotAffectedByLaterLedgerWrites() {
        ExperienceLedger ledger = new ExperienceLedger(Xp.of(10));
        ExperienceAward issued = ledger.award();

        ledger.add(ExperienceBreakdown.DAILY_GOAL, Xp.of(5), ModifierDetails.NONE);

        assertThat(issued.breakdown().modifiers()).isEmpty();
        assertThat(issued.experience()).isEqualTo(Xp.of(10));
        assertThatThrownBy(() -> issued.breakdown().modifiers().add(null))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
