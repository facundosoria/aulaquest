package ar.edu.utn.frc.tup.p4.attempts.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Reward math takes its factor from the frozen Accounting response. */
class ReservedItemSnapshotTest {
    @Test
    void appliesTheSuppliedXpFactorAndRoundsHalfUp() {
        var item = new ReservedItemSnapshot(UUID.randomUUID(), "BOOST_XP", new BigDecimal("1.25"));
        assertThat(item.applyExperience(82)).isEqualTo(103);
        assertThat(item.applyCoins(new BigDecimal("10.00"))).isEqualByComparingTo("10.00");
    }

    @Test
    void appliesTheSuppliedCoinFactorWithoutLosingDecimals() {
        var item = new ReservedItemSnapshot(UUID.randomUUID(), "BOOST_COINS", new BigDecimal("2.75"));
        assertThat(item.applyCoins(new BigDecimal("10.01"))).isEqualByComparingTo("27.5275");
        assertThat(item.applyExperience(82)).isEqualTo(82);
    }

    @Test
    void shieldAndUnknownEffectsDoNotNeedARewardFactor() {
        var shield = new ReservedItemSnapshot(UUID.randomUUID(), "ABSORB_FAILURE", null);
        var unknown = new ReservedItemSnapshot(UUID.randomUUID(), "UNRECOGNIZED", null);
        assertThat(shield.applyExperience(82)).isEqualTo(82);
        assertThat(unknown.applyCoins(new BigDecimal("10.01"))).isEqualByComparingTo("10.01");
    }
}
