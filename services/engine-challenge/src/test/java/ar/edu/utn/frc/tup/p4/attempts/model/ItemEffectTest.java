package ar.edu.utn.frc.tup.p4.attempts.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

/** Item effect classification, independent of Accounting reward factors. */
class ItemEffectTest {

    @Test
    void fromStringParsesCaseInsensitivelyWithFallback() {
        assertThat(ItemEffect.fromString("boost_xp")).isEqualTo(ItemEffect.BOOST_XP);
        assertThat(ItemEffect.fromString("boost_coins")).isEqualTo(ItemEffect.BOOST_COINS);
        assertThat(ItemEffect.fromString("absorb_failure")).isEqualTo(ItemEffect.ABSORB_FAILURE);
        assertThat(ItemEffect.fromString("none")).isEqualTo(ItemEffect.NONE);

        assertThat(ItemEffect.fromString("INVALID_EFFECT")).isEqualTo(ItemEffect.NONE);
        assertThat(ItemEffect.fromString("   ")).isEqualTo(ItemEffect.NONE);
        assertThat(ItemEffect.fromString(null)).isEqualTo(ItemEffect.NONE);
    }

    @Test
    void onlyTheAccountingCodesAreRecognized() {
        assertThat(ItemEffect.fromString("XP_MULTIPLIER")).isEqualTo(ItemEffect.NONE);
        assertThat(ItemEffect.fromString("COIN_MULTIPLIER")).isEqualTo(ItemEffect.NONE);
    }

    @Test
    void fromCommaSeparatedParsesListSafely() {
        List<ItemEffect> effects = ItemEffect.fromCommaSeparated("BOOST_XP, COIN_MULTIPLIER, ABSORB_FAILURE, UNKNOWN");
        assertThat(effects).containsExactly(
                ItemEffect.BOOST_XP,
                ItemEffect.NONE,
                ItemEffect.ABSORB_FAILURE,
                ItemEffect.NONE
        );

        assertThat(ItemEffect.fromCommaSeparated(null)).isEmpty();
        assertThat(ItemEffect.fromCommaSeparated("")).isEmpty();
        assertThat(ItemEffect.fromCommaSeparated("   ")).isEmpty();
    }

    @Test
    void identifiesCoinMultipliersCorrectly() {
        assertThat(ItemEffect.BOOST_COINS.isCoinMultiplier()).isTrue();
        assertThat(ItemEffect.BOOST_XP.isCoinMultiplier()).isFalse();
        assertThat(ItemEffect.ABSORB_FAILURE.isCoinMultiplier()).isFalse();
        assertThat(ItemEffect.NONE.isCoinMultiplier()).isFalse();
    }

    @Test
    void identifiesExperienceMultipliersCorrectly() {
        assertThat(ItemEffect.BOOST_XP.isExperienceMultiplier()).isTrue();
        assertThat(ItemEffect.BOOST_COINS.isExperienceMultiplier()).isFalse();
        assertThat(ItemEffect.ABSORB_FAILURE.isExperienceMultiplier()).isFalse();
        assertThat(ItemEffect.NONE.isExperienceMultiplier()).isFalse();
    }
}
