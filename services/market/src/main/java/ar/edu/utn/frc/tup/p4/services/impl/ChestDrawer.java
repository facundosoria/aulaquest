package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.ChestEntity;
import ar.edu.utn.frc.tup.p4.entities.ChestRewardEntity;
import ar.edu.utn.frc.tup.p4.models.chests.ChestDrawResult;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRarity;
import ar.edu.utn.frc.tup.p4.services.ChestDrawRandomSource;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Draws the prize of a chest (US #12004, Task #12017; DEC-032, DEC-035):
 * first a rarity by its weight among the rarities with prizes, then a prize
 * of that rarity in equal parts. It uses the exact weights through
 * {@link ChestDrawWeights}, the rule behind the probabilities shown, never
 * the rounded percentages (DEC-044).
 *
 * <p>A prize is drawn with probability weight of its rarity / sum of the
 * weights of the rarities with prizes / prizes of its rarity. It reads no
 * repository: the caller passes the chest and its non-deleted prizes.</p>
 */
@Component
@RequiredArgsConstructor
public class ChestDrawer {

    /** Logger of the draws, without student data. */
    private static final Logger LOGGER = LoggerFactory.getLogger(ChestDrawer.class);

    /** Secure server random source. */
    private final ChestDrawRandomSource random;

    /**
     * Draws one prize of a chest. Rolls once for the rarity, walking the
     * rarities with prizes in {@link ChestRarity} order, and once for the
     * prize within it, in the order received.
     *
     * @param chest chest with weights
     * @param prizes non-deleted prizes in display order (position, id)
     * @return the drawn prize and its rarity
     * @throws IllegalArgumentException when a prize is deleted
     * @throws IllegalStateException when a prize has no rarity, the
     *                               weights add up beyond one roll, or the
     *                               source rolls outside its bound
     * @throws ar.edu.utn.frc.tup.p4.exceptions.ChestInvalidParametersException
     *         when no rarity with prizes has weight
     */
    public ChestDrawResult draw(ChestEntity chest, List<ChestRewardEntity> prizes) {
        rejectDeleted(prizes);
        ChestDrawWeights weights = ChestDrawWeights.of(chest, prizes);
        ChestRarity rarity = rarityOf(weights, roll(boundOf(chest, weights)));
        List<ChestRewardEntity> candidates = weights.prizesOf(rarity);
        ChestRewardEntity prize = candidates.get(roll(candidates.size()));
        LOGGER.debug("Chest {} drew rarity {} and prize {}", chest.getId(), rarity, prize.getId());
        return new ChestDrawResult(prize, rarity);
    }

    /**
     * Rejects deleted prizes, so the draw never sees a list other than the
     * one the probabilities were computed on.
     *
     * @param prizes prizes to check
     * @throws IllegalArgumentException when a prize is deleted
     */
    private static void rejectDeleted(List<ChestRewardEntity> prizes) {
        for (ChestRewardEntity prize : prizes) {
            if (Boolean.TRUE.equals(prize.getDeleted())) {
                throw new IllegalArgumentException("A deleted prize cannot be drawn (position "
                        + prize.getPosition() + ")");
            }
        }
    }

    /**
     * Returns the draw weight as the bound of one roll. The API caps each
     * weight at 1000, but the database only requires 0 or more, so a sum
     * above {@link Integer#MAX_VALUE} is rejected instead of overflowing.
     *
     * @param chest drawn chest, for the message
     * @param weights shared rule of the chest
     * @return the draw weight as an int
     * @throws IllegalStateException when the sum does not fit one roll
     */
    private static int boundOf(ChestEntity chest, ChestDrawWeights weights) {
        long drawWeight = weights.drawWeight();
        if (drawWeight > Integer.MAX_VALUE) {
            throw new IllegalStateException("The draw weight " + drawWeight + " of chest " + chest.getId()
                    + " does not fit a single roll");
        }
        return (int) drawWeight;
    }

    /**
     * Finds the rarity of a roll: the first rarity with prizes whose
     * accumulated weight is strictly above it. A rarity with weight 0 adds
     * an empty interval, so it is never drawn.
     *
     * @param weights shared rule of the chest
     * @param value roll from 0 to the draw weight, exclusive
     * @return the drawn rarity
     */
    private static ChestRarity rarityOf(ChestDrawWeights weights, int value) {
        long accumulated = 0;
        for (ChestRarity rarity : weights.counts().keySet()) {
            accumulated += weights.weightOf(rarity);
            if (value < accumulated) {
                return rarity;
            }
        }
        throw new IllegalStateException("The rarity roll left the draw weight");
    }

    /**
     * Asks the source for a value and checks it is inside the bound.
     *
     * @param bound number of values, greater than zero
     * @return a value from 0 to {@code bound}, exclusive
     * @throws IllegalStateException when the source leaves the bound
     */
    private int roll(int bound) {
        int value = random.nextInt(bound);
        if (value < 0 || value >= bound) {
            throw new IllegalStateException("The chest draw rolled a value outside its bound");
        }
        return value;
    }
}
