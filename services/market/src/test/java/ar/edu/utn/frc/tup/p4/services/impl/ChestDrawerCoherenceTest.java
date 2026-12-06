package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.ChestEntity;
import ar.edu.utn.frc.tup.p4.entities.ChestRewardEntity;
import ar.edu.utn.frc.tup.p4.exceptions.ChestInvalidParametersException;
import ar.edu.utn.frc.tup.p4.models.chests.ChestDrawResult;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRarity;
import ar.edu.utn.frc.tup.p4.services.impl.ChestDrawFixtures.ScriptedSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static ar.edu.utn.frc.tup.p4.services.impl.ChestDrawFixtures.chest;
import static ar.edu.utn.frc.tup.p4.services.impl.ChestDrawFixtures.prize;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The draw and the probabilities shown come from one rule (US-12004 T02,
 * spec chest-rules). Instead of sampling, each test walks every possible
 * pair of rolls (rarity roll {@code u}, prize roll {@code k}): each pair has
 * probability 1 / (drawWeight × prizes of the drawn rarity), so the hits per
 * prize give the exact distribution of the draw.
 */
@DisplayName("ChestDrawer and ChestEvaluator share the exact probabilities (US-12004 T02)")
class ChestDrawerCoherenceTest {

    private final ChestEvaluator evaluator = new ChestEvaluator();

    @Test
    void sharedPrizes_should_giveTheSameFractionAsTheEvaluator() {
        List<ChestRewardEntity> prizes = List.of(prize(1L, 0, ChestRarity.COMMON), prize(2L, 1, ChestRarity.COMMON),
                prize(3L, 2, ChestRarity.COMMON), prize(4L, 3, ChestRarity.RARE));

        assertCoherent(chest(60, 25, 12, 3), prizes);
    }

    @Test
    void weightsAboveTheApiCap_should_stillBeShown_likeInDevelop() {
        List<ChestRewardEntity> prizes = List.of(prize(1L, 0, ChestRarity.COMMON), prize(2L, 1, ChestRarity.RARE));

        assertThat(evaluator.evaluate(chest(1_500_000_000, 1_000_000_000, 0, 0), prizes).probabilities())
                .containsExactly(new java.math.BigDecimal("60.00"), new java.math.BigDecimal("40.00"));
    }

    @Test
    void generatedChests_should_drawExactlyWhatTheEvaluatorShows() {
        Random random = new Random(12017L);
        int checked = 0;
        for (int index = 0; index < 200; index++) {
            boolean large = index % 10 == 0;
            int maxWeight = large ? 1000 : 100;
            int maxPrizes = large ? 4 : 12;
            ChestEntity chest = chest(random.nextInt(maxWeight + 1), random.nextInt(maxWeight + 1),
                    random.nextInt(maxWeight + 1), random.nextInt(maxWeight + 1));
            List<ChestRewardEntity> prizes = new ArrayList<>();
            int size = 1 + random.nextInt(maxPrizes);
            for (int position = 0; position < size; position++) {
                ChestRarity rarity = ChestRarity.values()[random.nextInt(ChestRarity.values().length)];
                prizes.add(prize(position + 1L, position, rarity));
            }
            if (drawable(chest, prizes)) {
                assertCoherent(chest, prizes);
                checked++;
            }
        }
        assertThat(checked).isGreaterThan(150);
    }

    private boolean drawable(ChestEntity chest, List<ChestRewardEntity> prizes) {
        try {
            evaluator.evaluate(chest, prizes);
            return true;
        } catch (ChestInvalidParametersException nothingToDraw) {
            assertThatThrownBy(() -> new ChestDrawer(bound -> 0).draw(chest, prizes))
                    .isInstanceOf(ChestInvalidParametersException.class);
            return false;
        }
    }

    /**
     * Walks every pair of rolls and checks, for each prize, that the draw
     * hits it {@code weight of its rarity} times out of
     * {@code drawWeight × prizes of its rarity}, and that those exact
     * fractions round to what the evaluator shows.
     */
    private void assertCoherent(ChestEntity chest, List<ChestRewardEntity> prizes) {
        ChestDrawWeights weights = ChestDrawWeights.of(chest, prizes);
        long[] hits = new long[prizes.size()];
        long[] denominators = new long[prizes.size()];
        for (int rarityRoll = 0; rarityRoll < weights.drawWeight(); rarityRoll++) {
            ChestRarity rarity = draw(chest, prizes, rarityRoll, 0).rarity();
            int count = weights.counts().get(rarity);
            for (int prizeRoll = 0; prizeRoll < count; prizeRoll++) {
                int index = prizes.indexOf(draw(chest, prizes, rarityRoll, prizeRoll).prize());
                hits[index]++;
                denominators[index] = (long) weights.drawWeight() * count;
            }
        }
        long[] numerators = new long[prizes.size()];
        for (int index = 0; index < prizes.size(); index++) {
            ChestRarity rarity = prizes.get(index).getRarity();
            assertThat(hits[index]).as("hits of prize %d", index).isEqualTo(weights.weightOf(rarity));
            numerators[index] = hits[index] * ChestProbabilityRounding.WHOLE;
            if (denominators[index] == 0) {
                denominators[index] = (long) weights.drawWeight() * weights.counts().get(rarity);
            }
        }
        assertThat(ChestProbabilityRounding.round(numerators, denominators))
                .isEqualTo(evaluator.evaluate(chest, prizes).probabilities());
    }

    private static ChestDrawResult draw(ChestEntity chest, List<ChestRewardEntity> prizes, int rarityRoll,
                                        int prizeRoll) {
        return new ChestDrawer(ScriptedSource.rolls(rarityRoll, prizeRoll)).draw(chest, prizes);
    }
}
