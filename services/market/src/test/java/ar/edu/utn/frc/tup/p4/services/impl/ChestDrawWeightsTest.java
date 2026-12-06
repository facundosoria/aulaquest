package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.common.FieldErrorApi;
import ar.edu.utn.frc.tup.p4.entities.ChestRewardEntity;
import ar.edu.utn.frc.tup.p4.exceptions.ChestInvalidParametersException;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRarity;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static ar.edu.utn.frc.tup.p4.services.impl.ChestDrawFixtures.chest;
import static ar.edu.utn.frc.tup.p4.services.impl.ChestDrawFixtures.onePerRarity;
import static ar.edu.utn.frc.tup.p4.services.impl.ChestDrawFixtures.prize;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.entry;
import static org.assertj.core.api.Assertions.tuple;

@DisplayName("ChestDrawWeights: the rule shared by the probabilities and the draw (US-12004 T02)")
class ChestDrawWeightsTest {

    @Test
    void defaultWeights_onePerRarity_should_addEveryWeight() {
        ChestDrawWeights weights = ChestDrawWeights.of(chest(60, 25, 12, 3), onePerRarity());

        assertThat(weights.drawWeight()).isEqualTo(100);
        assertThat(weights.counts()).containsExactly(
                entry(ChestRarity.COMMON, 1),
                entry(ChestRarity.RARE, 1),
                entry(ChestRarity.EPIC, 1),
                entry(ChestRarity.LEGENDARY, 1));
    }

    @Test
    void rarityWithWeightAndNoPrizes_should_notCount() {
        ChestDrawWeights weights = ChestDrawWeights.of(chest(60, 25, 12, 3), List.of(
                prize(1L, 0, ChestRarity.LEGENDARY), prize(2L, 1, ChestRarity.COMMON)));

        assertThat(weights.drawWeight()).isEqualTo(63);
        assertThat(weights.counts().keySet()).containsExactly(ChestRarity.COMMON, ChestRarity.LEGENDARY);
        assertThat(weights.prizesOf(ChestRarity.EPIC)).isEmpty();
    }

    @Test
    void weightOf_should_readEveryRarity_evenWithoutPrizes() {
        ChestDrawWeights weights = ChestDrawWeights.of(chest(60, 25, 12, 3), List.of(prize(1L, 0, ChestRarity.COMMON)));

        assertThat(weights.weightOf(ChestRarity.COMMON)).isEqualTo(60);
        assertThat(weights.weightOf(ChestRarity.RARE)).isEqualTo(25);
        assertThat(weights.weightOf(ChestRarity.EPIC)).isEqualTo(12);
        assertThat(weights.weightOf(ChestRarity.LEGENDARY)).isEqualTo(3);
        assertThat(ChestDrawWeights.weightOf(chest(1, 2, 3, 4), ChestRarity.LEGENDARY)).isEqualTo(4);
    }

    @Test
    void prizesOf_should_keepTheOrderReceived_and_beImmutable() {
        ChestRewardEntity first = prize(5L, 4, ChestRarity.COMMON);
        ChestRewardEntity second = prize(2L, 0, ChestRarity.COMMON);
        ChestRewardEntity rare = prize(3L, 1, ChestRarity.RARE);
        ChestDrawWeights weights = ChestDrawWeights.of(chest(60, 25, 12, 3), List.of(first, rare, second));

        assertThat(weights.prizesOf(ChestRarity.COMMON)).containsExactly(first, second);
        assertThat(weights.counts()).containsEntry(ChestRarity.COMMON, 2);
        assertThatThrownBy(() -> weights.prizesOf(ChestRarity.COMMON).clear())
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> weights.counts().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void rarityWithPrizesAndWeightZero_should_countPrizes_but_addNoWeight() {
        ChestDrawWeights weights = ChestDrawWeights.of(chest(0, 25, 12, 3), List.of(
                prize(1L, 0, ChestRarity.COMMON), prize(2L, 1, ChestRarity.RARE)));

        assertThat(weights.drawWeight()).isEqualTo(25);
        assertThat(weights.counts()).containsEntry(ChestRarity.COMMON, 1);
    }

    @Test
    void weightsAboveTheApiCap_should_addUpWithoutOverflow() {
        ChestDrawWeights weights = ChestDrawWeights.of(chest(Integer.MAX_VALUE, Integer.MAX_VALUE, 0, 0), List.of(
                prize(1L, 0, ChestRarity.COMMON), prize(2L, 1, ChestRarity.RARE)));

        assertThat(weights.drawWeight()).isEqualTo(2L * Integer.MAX_VALUE);
    }

    @Test
    void emptyList_should_throwNothingToDraw() {
        assertNothingToDraw(List.of());
    }

    @Test
    void onlyRaritiesWithWeightZero_should_throwNothingToDraw() {
        assertNothingToDraw(List.of(prize(1L, 0, ChestRarity.COMMON), prize(2L, 1, ChestRarity.COMMON)));
    }

    @Test
    void prizeWithoutRarity_should_throwIllegalState() {
        ChestRewardEntity noRarity = prize(1L, 3, ChestRarity.COMMON);
        noRarity.setRarity(null);

        assertThatThrownBy(() -> ChestDrawWeights.of(chest(60, 25, 12, 3), List.of(noRarity)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("position 3");
    }

    private static void assertNothingToDraw(List<ChestRewardEntity> prizes) {
        assertThatThrownBy(() -> ChestDrawWeights.of(chest(0, 25, 12, 3), prizes))
                .isInstanceOf(ChestInvalidParametersException.class)
                .satisfies(error -> assertThat(((ChestInvalidParametersException) error).getErrors())
                        .extracting(FieldErrorApi::getField, FieldErrorApi::getMessage)
                        .containsExactly(tuple(ChestRules.FIELD_WEIGHTS,
                                ChestRules.MSG_NOTHING_TO_DRAW)));
    }
}
