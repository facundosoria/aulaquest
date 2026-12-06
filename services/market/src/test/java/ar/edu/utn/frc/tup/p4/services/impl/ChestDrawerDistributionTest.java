package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.ChestEntity;
import ar.edu.utn.frc.tup.p4.entities.ChestRewardEntity;
import ar.edu.utn.frc.tup.p4.models.chests.ChestDrawResult;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRarity;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.stream.LongStream;

import static ar.edu.utn.frc.tup.p4.services.impl.ChestDrawFixtures.chest;
import static ar.edu.utn.frc.tup.p4.services.impl.ChestDrawFixtures.onePerRarity;
import static ar.edu.utn.frc.tup.p4.services.impl.ChestDrawFixtures.prize;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * US-12004 CA2: with a fixed seed, the frequencies of 10 000 draws respect
 * the weights within a documented tolerance, and a rarity without prizes is
 * never drawn.
 *
 * <p>Tolerance: four standard deviations of the binomial, that is
 * |observed - n p| &lt;= 4 sqrt(n p (1 - p)) with n = 10 000 and p the exact
 * probability, checked for each rarity and for each prize. A false failure
 * per check has a chance of about 6e-5. Every scenario runs with each of the
 * 20 fixed seeds 1 to 20, so passing never depends on a seed picked by hand.
 * For weights 60 / 25 / 12 / 3 the tolerances are:</p>
 *
 * <pre>
 * Rarity     p     expected  +-4 sigma
 * COMMON     0.60  6000      195
 * RARE       0.25  2500      173
 * EPIC       0.12  1200      129
 * LEGENDARY  0.03   300       68
 * </pre>
 */
@DisplayName("ChestDrawer: 10 000 seeded draws respect the weights (US-12004 CA2)")
class ChestDrawerDistributionTest {

    private static final int DRAWS = 10_000;

    static LongStream seeds() {
        return LongStream.rangeClosed(1, 20);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    void defaultWeights_should_respectEveryRarityWeight(long seed) {
        Draws draws = run(seed, chest(60, 25, 12, 3), onePerRarity());

        draws.assertRarity(ChestRarity.COMMON, 0.60);
        draws.assertRarity(ChestRarity.RARE, 0.25);
        draws.assertRarity(ChestRarity.EPIC, 0.12);
        draws.assertRarity(ChestRarity.LEGENDARY, 0.03);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    void rarityWithoutPrizes_should_neverBeDrawn(long seed) {
        List<ChestRewardEntity> prizes = List.of(prize(1L, 0, ChestRarity.COMMON), prize(2L, 1, ChestRarity.RARE),
                prize(4L, 2, ChestRarity.LEGENDARY));

        Draws draws = run(seed, chest(60, 25, 12, 3), prizes);

        assertThat(draws.rarities.getOrDefault(ChestRarity.EPIC, 0)).isZero();
        draws.assertRarity(ChestRarity.COMMON, 60.0 / 88);
        draws.assertRarity(ChestRarity.RARE, 25.0 / 88);
        draws.assertRarity(ChestRarity.LEGENDARY, 3.0 / 88);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    void severalPrizesPerRarity_should_splitTheRarityInEqualParts(long seed) {
        List<ChestRewardEntity> prizes = List.of(prize(1L, 0, ChestRarity.COMMON), prize(2L, 1, ChestRarity.COMMON),
                prize(3L, 2, ChestRarity.COMMON), prize(4L, 3, ChestRarity.RARE), prize(5L, 4, ChestRarity.RARE),
                prize(6L, 5, ChestRarity.EPIC), prize(7L, 6, ChestRarity.LEGENDARY));

        Draws draws = run(seed, chest(60, 25, 12, 3), prizes);

        for (long id = 1; id <= 3; id++) {
            draws.assertPrize(id, 0.20);
        }
        draws.assertPrize(4L, 0.125);
        draws.assertPrize(5L, 0.125);
        draws.assertPrize(6L, 0.12);
        draws.assertPrize(7L, 0.03);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    void extremeWeights_should_keepTheSmallOne(long seed) {
        List<ChestRewardEntity> prizes = List.of(prize(1L, 0, ChestRarity.COMMON),
                prize(4L, 1, ChestRarity.LEGENDARY));

        Draws draws = run(seed, chest(1, 25, 12, 999), prizes);

        draws.assertRarity(ChestRarity.COMMON, 0.001);
        draws.assertRarity(ChestRarity.LEGENDARY, 0.999);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    void weightZeroWithPrizes_should_neverBeDrawn(long seed) {
        Draws draws = run(seed, chest(0, 25, 12, 3), onePerRarity());

        assertThat(draws.rarities.getOrDefault(ChestRarity.COMMON, 0)).isZero();
        draws.assertRarity(ChestRarity.RARE, 25.0 / 40);
        draws.assertRarity(ChestRarity.EPIC, 12.0 / 40);
        draws.assertRarity(ChestRarity.LEGENDARY, 3.0 / 40);
    }

    private static Draws run(long seed, ChestEntity chest, List<ChestRewardEntity> prizes) {
        ChestDrawer drawer = new ChestDrawer(new SplittableRandom(seed)::nextInt);
        Draws draws = new Draws(seed);
        for (int draw = 0; draw < DRAWS; draw++) {
            ChestDrawResult result = drawer.draw(chest, prizes);
            draws.rarities.merge(result.rarity(), 1, Integer::sum);
            draws.prizes.merge(result.prize().getId(), 1, Integer::sum);
        }
        return draws;
    }

    private static void assertWithinFourSigma(String what, long seed, int observed, double probability) {
        double expected = DRAWS * probability;
        double tolerance = 4 * Math.sqrt(DRAWS * probability * (1 - probability));
        assertThat(Math.abs(observed - expected))
                .as("%s with seed %d: observed %d, expected %.1f, tolerance %.1f", what, seed, observed, expected,
                        tolerance)
                .isLessThanOrEqualTo(tolerance);
    }

    /** Counts of one run, per rarity and per prize id. */
    private static final class Draws {

        private final long seed;
        private final Map<ChestRarity, Integer> rarities = new EnumMap<>(ChestRarity.class);
        private final Map<Long, Integer> prizes = new HashMap<>();

        private Draws(long seed) {
            this.seed = seed;
        }

        private void assertRarity(ChestRarity rarity, double probability) {
            assertWithinFourSigma("rarity " + rarity, seed, rarities.getOrDefault(rarity, 0), probability);
        }

        private void assertPrize(long id, double probability) {
            assertWithinFourSigma("prize " + id, seed, prizes.getOrDefault(id, 0), probability);
        }
    }
}
