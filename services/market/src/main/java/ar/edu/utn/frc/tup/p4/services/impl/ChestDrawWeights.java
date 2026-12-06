package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.common.FieldErrorApi;
import ar.edu.utn.frc.tup.p4.entities.ChestEntity;
import ar.edu.utn.frc.tup.p4.entities.ChestRewardEntity;
import ar.edu.utn.frc.tup.p4.exceptions.ChestInvalidParametersException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRarity;

import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * The rule shared by the probabilities shown and the draw (US-12004 T02 /
 * Task #12017; DEC-032, DEC-044): only the rarities with prizes take part,
 * each with its weight, and a chest where none of them has weight cannot be
 * drawn. {@link ChestEvaluator} and {@link ChestDrawer} both read it here.
 */
final class ChestDrawWeights {

    /** Chest whose weights are read. */
    private final ChestEntity chest;

    /** Prizes of each rarity with prizes, in enum order and as received. */
    private final Map<ChestRarity, List<ChestRewardEntity>> prizes;

    /** Prizes per rarity with prizes, in enum order. */
    private final Map<ChestRarity, Integer> countsByRarity;

    /**
     * Sum of the weights of the rarities with prizes, as a long: the
     * database only requires weights of 0 or more.
     */
    private final long totalWeight;

    /**
     * Keeps the grouped prizes of a chest.
     *
     * @param source chest with weights
     * @param grouped prizes grouped by rarity
     * @param prizeCounts prizes per rarity
     * @param weight sum of the weights of the rarities with prizes
     */
    private ChestDrawWeights(ChestEntity source, Map<ChestRarity, List<ChestRewardEntity>> grouped,
                             Map<ChestRarity, Integer> prizeCounts, long weight) {
        this.chest = source;
        this.prizes = grouped;
        this.countsByRarity = prizeCounts;
        this.totalWeight = weight;
    }

    /**
     * Groups the prizes of a chest by rarity and adds the weights of the
     * rarities that have prizes.
     *
     * @param chest chest with weights
     * @param prizes non-deleted prizes in display order
     * @return the shared rule for this chest
     * @throws IllegalStateException when a prize has no rarity yet
     * @throws ChestInvalidParametersException when no rarity with prizes has weight
     */
    static ChestDrawWeights of(ChestEntity chest, List<ChestRewardEntity> prizes) {
        for (ChestRewardEntity prize : prizes) {
            if (prize.getRarity() == null) {
                throw new IllegalStateException("Every prize needs its rarity before evaluation; "
                        + "apply the suggested rarity first (position " + prize.getPosition() + ")");
            }
        }
        Map<ChestRarity, List<ChestRewardEntity>> grouped = prizes.stream().collect(Collectors.groupingBy(
                ChestRewardEntity::getRarity, () -> new EnumMap<>(ChestRarity.class), Collectors.toUnmodifiableList()));
        Map<ChestRarity, Integer> counts = new EnumMap<>(ChestRarity.class);
        long weight = 0L;
        for (Map.Entry<ChestRarity, List<ChestRewardEntity>> entry : grouped.entrySet()) {
            counts.put(entry.getKey(), entry.getValue().size());
            weight += weightOf(chest, entry.getKey());
        }
        if (weight == 0) {
            throw new ChestInvalidParametersException(List.of(FieldErrorApi.of(ChestRules.FIELD_WEIGHTS,
                    ChestRules.MSG_NOTHING_TO_DRAW, MarketErrorCode.VALIDATION_INVALID_VALUE)));
        }
        return new ChestDrawWeights(chest, Collections.unmodifiableMap(grouped),
                Collections.unmodifiableMap(counts), weight);
    }

    /**
     * Returns the weight of a rarity in a chest.
     *
     * @param chest chest with weights
     * @param rarity rarity to read
     * @return its weight
     */
    static int weightOf(ChestEntity chest, ChestRarity rarity) {
        return switch (rarity) {
            case COMMON -> chest.getWeightCommon();
            case RARE -> chest.getWeightRare();
            case EPIC -> chest.getWeightEpic();
            case LEGENDARY -> chest.getWeightLegendary();
        };
    }

    /**
     * Returns the weight of a rarity in this chest, with or without prizes.
     *
     * @param rarity rarity to read
     * @return its weight
     */
    int weightOf(ChestRarity rarity) {
        return weightOf(chest, rarity);
    }

    /**
     * Returns the sum of the weights of the rarities with prizes.
     *
     * @return the draw weight, above zero
     */
    long drawWeight() {
        return totalWeight;
    }

    /**
     * Returns the prizes per rarity, only for the rarities with prizes.
     *
     * @return unmodifiable counts in enum order
     */
    Map<ChestRarity, Integer> counts() {
        return countsByRarity;
    }

    /**
     * Returns the prizes of a rarity in the order received.
     *
     * @param rarity rarity to read
     * @return unmodifiable prizes, empty when it has none
     */
    List<ChestRewardEntity> prizesOf(ChestRarity rarity) {
        return prizes.getOrDefault(rarity, List.of());
    }
}
