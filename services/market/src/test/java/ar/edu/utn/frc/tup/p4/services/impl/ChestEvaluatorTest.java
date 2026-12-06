package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.chests.ChestWarningDto;
import ar.edu.utn.frc.tup.p4.dtos.common.FieldErrorApi;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.ChestEntity;
import ar.edu.utn.frc.tup.p4.entities.ChestRewardEntity;
import ar.edu.utn.frc.tup.p4.exceptions.ChestInvalidParametersException;
import ar.edu.utn.frc.tup.p4.models.chests.ChestEvaluation;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRarity;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRewardKind;
import ar.edu.utn.frc.tup.p4.models.enums.ChestWarningCode;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("ChestEvaluator: probabilities over rarities with prizes and warnings that never block (US-12002 T03)")
class ChestEvaluatorTest {

    private final ChestEvaluator evaluator = new ChestEvaluator();

    @Test
    void defaultWeights_oneRewardPerRarity_should_giveTheWeights() {
        ChestEvaluation result = evaluator.evaluate(chest(100, 60, 25, 12, 3), List.of(
                reward(0, ChestRarity.COMMON, 10), reward(1, ChestRarity.RARE, 10),
                reward(2, ChestRarity.EPIC, 10), reward(3, ChestRarity.LEGENDARY, 10)));

        assertThat(result.probabilities()).containsExactly(pct("60.00"), pct("25.00"), pct("12.00"), pct("3.00"));
        assertThat(result.warnings()).isEmpty();
    }

    @Test
    void rewards_should_shareTheirRarity_and_ignoreEmptyRarities() {
        ChestEvaluation result = evaluator.evaluate(chest(100, 60, 25, 12, 3), List.of(
                reward(0, ChestRarity.COMMON, 10), reward(1, ChestRarity.COMMON, 10),
                reward(2, ChestRarity.COMMON, 10), reward(3, ChestRarity.RARE, 10)));

        assertThat(result.probabilities())
                .containsExactly(pct("23.53"), pct("23.53"), pct("23.53"), pct("29.41"));
        assertThat(result.probabilities().stream().reduce(BigDecimal.ZERO, BigDecimal::add))
                .isEqualByComparingTo("100.00");
        assertThat(result.warnings()).extracting(ChestWarningDto::code).containsExactly(
                ChestWarningCode.EMPTY_RARITY_WITH_WEIGHT, ChestWarningCode.EMPTY_RARITY_WITH_WEIGHT);
        assertThat(result.warnings()).extracting(ChestWarningDto::prizePosition).containsOnlyNulls();
    }

    @Test
    void singleRarity_should_splitEvenly() {
        ChestEvaluation result = evaluator.evaluate(chest(100, 60, 25, 12, 3), List.of(
                reward(0, ChestRarity.EPIC, 10), reward(1, ChestRarity.EPIC, 10), reward(2, ChestRarity.EPIC, 10)));

        assertThat(result.probabilities()).containsExactly(pct("33.34"), pct("33.33"), pct("33.33"));
    }

    @Test
    void leftoverHundredth_should_goToTheFirstInTheList() {
        ChestEvaluation result = evaluator.evaluate(chest(100, 1, 1, 1, 0), List.of(
                reward(0, ChestRarity.COMMON, 10), reward(1, ChestRarity.RARE, 10), reward(2, ChestRarity.EPIC, 10)));

        assertThat(result.probabilities()).containsExactly(pct("33.34"), pct("33.33"), pct("33.33"));
    }

    @Test
    void prizesOfOneRarity_should_differByAtMostOneHundredth_and_addUpToOneHundred() {
        List<ChestRewardEntity> rewards = new ArrayList<>();
        for (int position = 0; position < 7; position++) {
            rewards.add(reward(position, ChestRarity.COMMON, 10));
        }

        ChestEvaluation result = evaluator.evaluate(chest(100, 60, 25, 12, 3), rewards);

        assertThat(result.probabilities()).containsExactly(pct("14.29"), pct("14.29"), pct("14.29"), pct("14.29"),
                pct("14.28"), pct("14.28"), pct("14.28"));
        assertThat(sum(result)).isEqualByComparingTo("100.00");
    }

    @Test
    void equalRemaindersAcrossRarities_should_followListOrder() {
        ChestEvaluation result = evaluator.evaluate(chest(100, 1, 1, 0, 0), List.of(
                reward(0, ChestRarity.COMMON, 10), reward(1, ChestRarity.COMMON, 10), reward(2, ChestRarity.COMMON, 10),
                reward(3, ChestRarity.RARE, 10), reward(4, ChestRarity.RARE, 10), reward(5, ChestRarity.RARE, 10)));

        assertThat(result.probabilities()).containsExactly(pct("16.67"), pct("16.67"), pct("16.67"), pct("16.67"),
                pct("16.66"), pct("16.66"));
    }

    @Test
    void floorHundredths_should_comeFromTheCurrentMostProbablePrize() {
        List<ChestRewardEntity> rewards = new ArrayList<>();
        rewards.add(reward(0, ChestRarity.COMMON, 10));
        rewards.add(reward(1, ChestRarity.RARE, 10));
        for (int position = 2; position < 100; position++) {
            rewards.add(reward(position, ChestRarity.LEGENDARY, 10));
        }

        ChestEvaluation result = evaluator.evaluate(chest(100, 1000, 1000, 0, 1), rewards);

        assertThat(result.probabilities().subList(0, 2)).containsExactly(pct("49.51"), pct("49.51"));
        assertThat(result.probabilities().subList(2, 100)).allSatisfy(p -> assertThat(p).isEqualTo(pct("0.01")));
        assertThat(sum(result)).isEqualByComparingTo("100.00");
    }

    @Test
    void floor_should_neverShowAMoreProbablePrizeBelowALessProbableOne() {
        List<ChestRewardEntity> rewards = new ArrayList<>();
        rewards.add(reward(0, ChestRarity.COMMON, 10));
        rewards.add(reward(1, ChestRarity.RARE, 10));
        for (int position = 2; position < 99; position++) {
            rewards.add(reward(position, ChestRarity.LEGENDARY, 10));
        }

        ChestEvaluation result = evaluator.evaluate(chest(100, 1000, 999, 0, 1), rewards);

        assertThat(result.probabilities().subList(0, 2)).containsExactly(pct("49.52"), pct("49.51"));
        assertThat(sum(result)).isEqualByComparingTo("100.00");
    }

    @Test
    void floor_should_neverEmptyTheMostProbablePrize_atTheMaximumOfPrizes() {
        List<ChestRewardEntity> rewards = new ArrayList<>();
        rewards.add(reward(0, ChestRarity.COMMON, 10));
        for (int position = 1; position < 100; position++) {
            rewards.add(reward(position, ChestRarity.LEGENDARY, 10));
        }

        ChestEvaluation result = evaluator.evaluate(chest(100, 1000, 0, 0, 1), rewards);

        assertThat(result.probabilities().get(0)).isEqualTo(pct("99.01"));
        assertThat(result.probabilities().subList(1, 100)).allSatisfy(p -> assertThat(p).isEqualTo(pct("0.01")));
        assertThat(sum(result)).isEqualByComparingTo("100.00");
    }

    @Test
    void randomChests_should_addUpToOneHundred_and_stayCloseToTheExactValue() {
        Random random = new Random(12013L);
        int evaluated = 0;
        for (int round = 0; round < 3000; round++) {
            int[] extremes = {0, 1, 2, 3, 999, 1000};
            int[] weights = new int[4];
            for (int rarity = 0; rarity < 4; rarity++) {
                weights[rarity] = round % 2 == 0 ? extremes[random.nextInt(extremes.length)] : random.nextInt(1001);
            }
            List<ChestRewardEntity> rewards = new ArrayList<>();
            int size = round % 3 == 0 ? 97 + random.nextInt(4) : 1 + random.nextInt(100);
            for (int position = 0; position < size; position++) {
                rewards.add(reward(position, ChestRarity.values()[random.nextInt(4)], 10));
            }
            ChestEntity chest = chest(100, weights[0], weights[1], weights[2], weights[3]);
            long drawWeight = rewards.stream().map(ChestRewardEntity::getRarity).distinct()
                    .mapToLong(rarity -> weights[rarity.ordinal()]).sum();
            if (drawWeight == 0) {
                continue;
            }

            ChestEvaluation result = evaluator.evaluate(chest, rewards);

            evaluated++;
            assertThat(sum(result)).isEqualByComparingTo("100.00");
            long[] counts = new long[4];
            rewards.forEach(r -> counts[r.getRarity().ordinal()]++);
            int inversions = 0;
            for (int index = 0; index < size; index++) {
                ChestRarity rarity = rewards.get(index).getRarity();
                long count = counts[rarity.ordinal()];
                BigDecimal shown = result.probabilities().get(index);
                BigDecimal exact = BigDecimal.valueOf(weights[rarity.ordinal()] * 100L)
                        .divide(BigDecimal.valueOf(drawWeight * count), 10, RoundingMode.HALF_EVEN);
                assertThat(shown.scale()).isEqualTo(2);
                if (weights[rarity.ordinal()] == 0) {
                    assertThat(shown).isEqualTo(pct("0.00"));
                } else {
                    assertThat(shown).isGreaterThanOrEqualTo(pct("0.01"));
                }
                assertThat(shown.subtract(exact).abs()).isLessThanOrEqualTo(BigDecimal.ONE);
                for (int other = 0; other < size; other++) {
                    int otherRarity = rewards.get(other).getRarity().ordinal();
                    boolean moreProbable = (long) weights[rarity.ordinal()] * counts[otherRarity]
                            > (long) weights[otherRarity] * count;
                    if (moreProbable && shown.compareTo(result.probabilities().get(other)) < 0) {
                        inversions++;
                    }
                }
            }
            assertThat(inversions).as("a more probable prize shown below a less probable one").isZero();
        }
        assertThat(evaluated).isGreaterThan(2500);
    }

    @Test
    void noRarityWithRewardsHasWeight_should_beRejected() {
        assertThatThrownBy(() -> evaluator.evaluate(chest(100, 0, 25, 12, 3),
                List.of(reward(0, ChestRarity.COMMON, 10))))
                .isInstanceOf(ChestInvalidParametersException.class)
                .satisfies(ex -> assertThat(((ChestInvalidParametersException) ex).getErrors())
                        .extracting(FieldErrorApi::getField).containsExactly("rarity_weights"));
    }

    @Test
    void onlyStrictlyMoreValuableRewards_should_warn() {
        ChestEvaluation result = evaluator.evaluate(chest(100, 50, 50, 0, 0), List.of(
                reward(0, ChestRarity.COMMON, 100), reward(1, ChestRarity.RARE, 101)));

        assertThat(result.warnings()).filteredOn(w -> w.code() == ChestWarningCode.PRIZE_WORTH_MORE_THAN_CHEST)
                .extracting(ChestWarningDto::prizePosition).containsExactly(1);
    }

    @Test
    void eachLifeReward_should_warnAtItsPosition() {
        ChestEvaluation result = evaluator.evaluate(chest(100, 100, 0, 0, 0), List.of(
                life(0, 10), reward(1, ChestRarity.COMMON, 10), life(2, 10)));

        assertThat(result.warnings()).extracting(ChestWarningDto::code)
                .containsExactly(ChestWarningCode.LIFE_PRIZE_AT_CAP, ChestWarningCode.LIFE_PRIZE_AT_CAP);
        assertThat(result.warnings()).extracting(ChestWarningDto::prizePosition).containsExactly(0, 2);
    }

    @Test
    void averageReturnAbovePrice_should_warn_and_exactlyThePrice_should_not() {
        ChestEvaluation above = evaluator.evaluate(chest(100, 50, 50, 0, 0), List.of(
                reward(0, ChestRarity.COMMON, 80), reward(1, ChestRarity.RARE, 130)));
        ChestEvaluation equal = evaluator.evaluate(chest(100, 50, 50, 0, 0), List.of(
                reward(0, ChestRarity.COMMON, 80), reward(1, ChestRarity.RARE, 120)));

        assertThat(above.warnings()).extracting(ChestWarningDto::code)
                .contains(ChestWarningCode.AVERAGE_RETURN_ABOVE_PRICE);
        assertThat(equal.warnings()).extracting(ChestWarningDto::code)
                .doesNotContain(ChestWarningCode.AVERAGE_RETURN_ABOVE_PRICE);
    }

    @Test
    void averageReturn_should_beExact_withRepeatingDecimals() {
        List<ChestRewardEntity> exactlyPrice = List.of(reward(0, ChestRarity.COMMON, 100),
                reward(1, ChestRarity.COMMON, 100), reward(2, ChestRarity.COMMON, 100), reward(3, ChestRarity.RARE, 100));
        List<ChestRewardEntity> aboveByOne = List.of(reward(0, ChestRarity.COMMON, 101),
                reward(1, ChestRarity.COMMON, 100), reward(2, ChestRarity.COMMON, 100), reward(3, ChestRarity.RARE, 100));

        assertThat(evaluator.evaluate(chest(100, 60, 25, 0, 0), exactlyPrice).warnings()).isEmpty();
        assertThat(evaluator.evaluate(chest(100, 60, 25, 0, 0), aboveByOne).warnings()).extracting(ChestWarningDto::code)
                .containsExactly(ChestWarningCode.PRIZE_WORTH_MORE_THAN_CHEST, ChestWarningCode.AVERAGE_RETURN_ABOVE_PRICE);
    }

    @Test
    void warnings_should_followTheContractOrder() {
        ChestEvaluation result = evaluator.evaluate(chest(100, 60, 25, 12, 3),
                List.of(life(0, 150), reward(1, ChestRarity.RARE, 50)));

        assertThat(result.warnings()).extracting(ChestWarningDto::code).containsExactly(
                ChestWarningCode.PRIZE_WORTH_MORE_THAN_CHEST, ChestWarningCode.LIFE_PRIZE_AT_CAP,
                ChestWarningCode.EMPTY_RARITY_WITH_WEIGHT, ChestWarningCode.EMPTY_RARITY_WITH_WEIGHT,
                ChestWarningCode.AVERAGE_RETURN_ABOVE_PRICE);
        assertThat(result.warnings()).extracting(ChestWarningDto::prizePosition)
                .containsExactly(0, 0, null, null, null);
        assertThat(result.warnings()).allSatisfy(w -> assertThat(w.message()).isNotBlank());
    }

    @Test
    void repeatedOffer_should_notWarn() {
        ChestRewardEntity first = reward(0, ChestRarity.COMMON, 10);
        ChestRewardEntity second = reward(1, ChestRarity.COMMON, 10);
        second.setSourceOfferId(first.getSourceOfferId());

        ChestEvaluation result = evaluator.evaluate(chest(100, 60, 25, 12, 3), List.of(first, second));

        assertThat(result.warnings()).hasSize(3).extracting(ChestWarningDto::code)
                .containsOnly(ChestWarningCode.EMPTY_RARITY_WITH_WEIGHT);
    }

    @Test
    void evaluation_should_beImmutable() {
        ChestEvaluation result = evaluator.evaluate(chest(100, 100, 0, 0, 0), new ArrayList<>(List.of(
                reward(0, ChestRarity.COMMON, 10))));

        assertThatThrownBy(() -> result.probabilities().add(BigDecimal.ONE))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> result.warnings().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void rewardWithoutCopyOrValue_should_countAsZero_withoutLifeWarning() {
        ChestRewardEntity phaseTwo = ChestRewardEntity.builder().chestId(1L).position(0)
                .rarity(ChestRarity.COMMON).rewardKind(ChestRewardKind.COINS).build();

        ChestEvaluation result = evaluator.evaluate(chest(100, 100, 0, 0, 0), List.of(phaseTwo));

        assertThat(result.probabilities()).containsExactly(pct("100.00"));
        assertThat(result.warnings()).isEmpty();
    }

    @Test
    void rewardInZeroWeightRarity_should_warnThatItCannotBeDrawn() {
        ChestEvaluation result = evaluator.evaluate(chest(100, 100, 0, 0, 0), List.of(
                reward(0, ChestRarity.COMMON, 10), reward(1, ChestRarity.RARE, 10)));

        assertThat(result.probabilities()).containsExactly(pct("100.00"), pct("0.00"));
        assertThat(result.warnings()).singleElement().satisfies(warning -> {
            assertThat(warning.code()).isEqualTo(ChestWarningCode.PRIZE_CANNOT_BE_DRAWN);
            assertThat(warning.prizePosition()).isEqualTo(1);
            assertThat(warning.rarity()).isEqualTo(ChestRarity.RARE);
            assertThat(warning.message()).contains("Rara");
        });
    }

    @Test
    void tinyPositiveProbability_should_showAtLeastOneHundredth() {
        List<ChestRewardEntity> rewards = new ArrayList<>();
        rewards.add(reward(0, ChestRarity.COMMON, 10));
        for (int position = 1; position <= 50; position++) {
            rewards.add(reward(position, ChestRarity.LEGENDARY, 10));
        }

        ChestEvaluation result = evaluator.evaluate(chest(100, 1000, 0, 0, 1), rewards);

        assertThat(result.probabilities().get(0)).isEqualTo(pct("99.50"));
        assertThat(result.probabilities().subList(1, 51)).allSatisfy(p -> assertThat(p).isEqualTo(pct("0.01")));
        assertThat(sum(result)).isEqualByComparingTo("100.00");
    }

    @Test
    void emptyRarityWarnings_should_identifyTheirRarity() {
        ChestEvaluation result = evaluator.evaluate(chest(100, 60, 25, 12, 3), List.of(reward(0, ChestRarity.COMMON, 10)));

        assertThat(result.warnings()).extracting(ChestWarningDto::rarity)
                .containsExactly(ChestRarity.RARE, ChestRarity.EPIC, ChestRarity.LEGENDARY);
        assertThat(result.warnings()).extracting(ChestWarningDto::message)
                .satisfiesExactly(m -> assertThat(m).contains("Rara"), m -> assertThat(m).contains("Épica"),
                        m -> assertThat(m).contains("Legendaria"));
    }

    @Test
    void prizeWarnings_should_comeBeforeChestWarnings_withEveryCode() {
        ChestEvaluation result = evaluator.evaluate(chest(100, 100, 0, 0, 10),
                List.of(life(0, 150), reward(1, ChestRarity.RARE, 10)));

        assertThat(result.warnings()).extracting(ChestWarningDto::code).containsExactly(
                ChestWarningCode.PRIZE_WORTH_MORE_THAN_CHEST, ChestWarningCode.LIFE_PRIZE_AT_CAP,
                ChestWarningCode.PRIZE_CANNOT_BE_DRAWN, ChestWarningCode.EMPTY_RARITY_WITH_WEIGHT,
                ChestWarningCode.AVERAGE_RETURN_ABOVE_PRICE);
        assertThat(result.warnings()).extracting(ChestWarningDto::prizePosition).containsExactly(0, 0, 1, null, null);
        assertThat(result.warnings()).extracting(ChestWarningDto::rarity)
                .containsExactly(null, null, ChestRarity.RARE, ChestRarity.LEGENDARY, null);
    }

    @Test
    void rewardWithoutRarity_should_failFast_withAClearMessage() {
        ChestRewardEntity withoutRarity = reward(0, ChestRarity.COMMON, 10);
        withoutRarity.setRarity(null);

        assertThatThrownBy(() -> evaluator.evaluate(chest(100, 100, 0, 0, 0), List.of(withoutRarity)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("rarity");
    }

    private static BigDecimal pct(String value) {
        return new BigDecimal(value);
    }

    private static BigDecimal sum(ChestEvaluation evaluation) {
        return evaluation.probabilities().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static ChestEntity chest(int price, int common, int rare, int epic, int legendary) {
        return ChestEntity.builder().courseId("cohort-a").createdBy("professor-a").name("Cofre").coinPrice(price)
                .weightCommon(common).weightRare(rare).weightEpic(epic).weightLegendary(legendary).build();
    }

    private static ChestRewardEntity reward(int position, ChestRarity rarity, int value) {
        return ChestRewardEntity.builder().chestId(1L).position(position).rarity(rarity)
                .sourceOfferId(100L + position).itemValue(value)
                .itemSnapshot(AuctionItemSnapshot.builder().itemType(ItemType.SHIELD).itemName("Escudo").charges(1).build())
                .build();
    }

    private static ChestRewardEntity life(int position, int value) {
        return ChestRewardEntity.builder().chestId(1L).position(position).rarity(ChestRarity.COMMON)
                .sourceOfferId(200L + position).itemValue(value)
                .itemSnapshot(AuctionItemSnapshot.builder().itemType(ItemType.LIFE).itemName("Vida").livesGranted(1).build())
                .build();
    }
}
