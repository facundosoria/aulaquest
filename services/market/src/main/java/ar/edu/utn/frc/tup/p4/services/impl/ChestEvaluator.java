package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.chests.ChestWarningDto;
import ar.edu.utn.frc.tup.p4.entities.ChestEntity;
import ar.edu.utn.frc.tup.p4.entities.ChestRewardEntity;
import ar.edu.utn.frc.tup.p4.models.chests.ChestEvaluation;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRarity;
import ar.edu.utn.frc.tup.p4.models.enums.ChestWarningCode;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import lombok.NoArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Computes the probability of each chest prize and the warnings that never
 * block (US-12002 CA4, DEC-031, DEC-032).
 *
 * <p>The draw (Task #12017, {@link ChestDrawer}) follows the same rule
 * through {@link ChestDrawWeights}: a rarity with weight and no prizes takes
 * no part in it.</p>
 */
@Component
@NoArgsConstructor
public class ChestEvaluator {

    /** Warning for a prize worth more than the chest. */
    public static final String MSG_WORTH_MORE = "El premio vale más que el cofre.";

    /** Warning for a life prize. */
    public static final String MSG_LIFE_AT_CAP = "Un alumno con el tope de vidas pierde este premio.";

    /** Warning for a rarity with weight and no prizes. */
    public static final String MSG_EMPTY_RARITY =
            "La rareza %s tiene peso pero no tiene premios: no participa del sorteo.";

    /** Warning for a prize in a rarity with weight 0. */
    public static final String MSG_CANNOT_BE_DRAWN =
            "Este premio está en la rareza %s, que tiene peso 0: nunca sale en el sorteo.";

    /** Warning for an average return above the price. */
    public static final String MSG_AVERAGE_RETURN = "En promedio el cofre devuelve más de lo que cuesta.";

    /**
     * Computes the probability of each prize and the warnings of a chest whose
     * prizes already carry their copied value and their rarity.
     *
     * <p>Probability = weight of the prize rarity / sum of the weights of the
     * rarities that have prizes / prizes of that rarity, as a percentage
     * with 2 decimals. The set is rounded by largest remainder, so it adds up
     * to exactly 100.00; equal remainders follow list order. A prize that can
     * be drawn is never shown below 0.01 (taken from the most probable
     * prize), so 0.00 always means it cannot be drawn. The values are for
     * display only: the draw uses the exact weights, never these.</p>
     *
     * @param chest chest with price and weights
     * @param prizes non-deleted prizes in display order
     * @return probabilities aligned with {@code prizes} and the warnings
     * @throws ar.edu.utn.frc.tup.p4.exceptions.ChestInvalidParametersException
     *         when no rarity with prizes has weight
     * @throws IllegalStateException when a prize has no rarity yet
     */
    public ChestEvaluation evaluate(ChestEntity chest, List<ChestRewardEntity> prizes) {
        ChestDrawWeights draw = ChestDrawWeights.of(chest, prizes);
        Map<ChestRarity, Integer> counts = draw.counts();
        Map<ChestRarity, Long> sums = new EnumMap<>(ChestRarity.class);
        for (ChestRewardEntity prize : prizes) {
            sums.merge(prize.getRarity(), valueOf(prize), Long::sum);
        }
        long drawWeight = draw.drawWeight();
        long[] numerators = new long[prizes.size()];
        long[] denominators = new long[prizes.size()];
        for (int index = 0; index < prizes.size(); index++) {
            ChestRarity rarity = prizes.get(index).getRarity();
            numerators[index] = ChestDrawWeights.weightOf(chest, rarity) * ChestProbabilityRounding.WHOLE;
            denominators[index] = drawWeight * counts.get(rarity);
        }
        List<BigDecimal> probabilities = ChestProbabilityRounding.round(numerators, denominators);
        return new ChestEvaluation(probabilities, warnings(chest, prizes, counts, sums, drawWeight));
    }

    /**
     * Builds the warnings in contract order: prize worth more than the chest,
     * life prize, prize that cannot be drawn, rarity with weight and no prizes,
     * average return above price.
     *
     * @param chest evaluated chest
     * @param prizes prizes in display order
     * @param counts prizes per rarity
     * @param sums sum of prize values per rarity
     * @param drawWeight sum of the weights of the rarities with prizes
     * @return warnings that never block
     */
    private static List<ChestWarningDto> warnings(ChestEntity chest, List<ChestRewardEntity> prizes,
                                                  Map<ChestRarity, Integer> counts, Map<ChestRarity, Long> sums,
                                                  long drawWeight) {
        List<ChestWarningDto> warnings = prizeWarnings(chest, prizes);
        for (ChestRarity rarity : ChestRarity.values()) {
            if (ChestDrawWeights.weightOf(chest, rarity) > 0 && !counts.containsKey(rarity)) {
                warnings.add(new ChestWarningDto(ChestWarningCode.EMPTY_RARITY_WITH_WEIGHT,
                        String.format(MSG_EMPTY_RARITY, labelOf(rarity)), null, rarity));
            }
        }
        if (averageReturnAbovePrice(chest, counts, sums, drawWeight)) {
            warnings.add(new ChestWarningDto(ChestWarningCode.AVERAGE_RETURN_ABOVE_PRICE, MSG_AVERAGE_RETURN, null,
                    null));
        }
        return warnings;
    }

    /**
     * Builds the warnings about single prizes: worth more than the chest,
     * life prize, and prize that cannot be drawn, each group in prize order.
     *
     * @param chest evaluated chest
     * @param prizes prizes in display order
     * @return prize warnings
     */
    private static List<ChestWarningDto> prizeWarnings(ChestEntity chest, List<ChestRewardEntity> prizes) {
        List<ChestWarningDto> warnings = new ArrayList<>();
        int price = chest.getCoinPrice();
        for (ChestRewardEntity prize : prizes) {
            if (valueOf(prize) > price) {
                warnings.add(new ChestWarningDto(ChestWarningCode.PRIZE_WORTH_MORE_THAN_CHEST, MSG_WORTH_MORE,
                        prize.getPosition(), null));
            }
        }
        for (ChestRewardEntity prize : prizes) {
            if (prize.getItemSnapshot() != null && prize.getItemSnapshot().getItemType() == ItemType.LIFE) {
                warnings.add(new ChestWarningDto(ChestWarningCode.LIFE_PRIZE_AT_CAP, MSG_LIFE_AT_CAP,
                        prize.getPosition(), null));
            }
        }
        for (ChestRewardEntity prize : prizes) {
            if (ChestDrawWeights.weightOf(chest, prize.getRarity()) == 0) {
                warnings.add(new ChestWarningDto(ChestWarningCode.PRIZE_CANNOT_BE_DRAWN,
                        String.format(MSG_CANNOT_BE_DRAWN, labelOf(prize.getRarity())), prize.getPosition(),
                        prize.getRarity()));
            }
        }
        return warnings;
    }

    /**
     * Compares the exact expected value of the draw with the price, without
     * division: with {@code M} the least common multiple of the prize counts,
     * {@code sum(weight * valueSum * M / count) > price * drawWeight * M}.
     *
     * @param chest evaluated chest
     * @param counts prizes per rarity
     * @param sums sum of prize values per rarity
     * @param drawWeight sum of the weights of the rarities with prizes
     * @return whether the chest returns more than it costs on average
     */
    private static boolean averageReturnAbovePrice(ChestEntity chest, Map<ChestRarity, Integer> counts,
                                                   Map<ChestRarity, Long> sums, long drawWeight) {
        BigInteger multiple = BigInteger.ONE;
        for (int count : counts.values()) {
            BigInteger value = BigInteger.valueOf(count);
            multiple = multiple.divide(multiple.gcd(value)).multiply(value);
        }
        BigInteger expected = BigInteger.ZERO;
        for (Map.Entry<ChestRarity, Integer> entry : counts.entrySet()) {
            expected = expected.add(BigInteger.valueOf(ChestDrawWeights.weightOf(chest, entry.getKey()))
                    .multiply(BigInteger.valueOf(sums.get(entry.getKey())))
                    .multiply(multiple.divide(BigInteger.valueOf(entry.getValue()))));
        }
        BigInteger price = BigInteger.valueOf(chest.getCoinPrice()).multiply(BigInteger.valueOf(drawWeight))
                .multiply(multiple);
        return expected.compareTo(price) > 0;
    }

    /**
     * Returns the copied value of a prize; only phase-2 kinds can lack it.
     *
     * @param prize evaluated prize
     * @return value in coins, 0 when absent
     */
    private static long valueOf(ChestRewardEntity prize) {
        return prize.getItemValue() == null ? 0L : prize.getItemValue();
    }

    /**
     * Returns the Spanish name of a rarity for the warning messages.
     *
     * @param rarity rarity to name
     * @return its name as the professor sees it
     */
    private static String labelOf(ChestRarity rarity) {
        return switch (rarity) {
            case COMMON -> "Común";
            case RARE -> "Rara";
            case EPIC -> "Épica";
            case LEGENDARY -> "Legendaria";
        };
    }
}
