package ar.edu.utn.frc.tup.p4.shared.domain.enums;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

/** Unit tests for AllowedItemEffect accounting codes, aliases, and lookups. */
class AllowedItemEffectTest {

    @Test
    void keepsAliasesAndWireCodesUnderTheSameAccountingCode() {
        assertThat(AllowedItemEffect.SHIELD.accountingCode()).isEqualTo("ABSORB_FAILURE");
        assertThat(AllowedItemEffect.ABSORB_FAILURE.accountingCode()).isEqualTo("ABSORB_FAILURE");
    }

    @Test
    void keepsBoostAliasesUnchangedBecauseMercadoPublishesThemAsIs() {
        assertThat(AllowedItemEffect.BOOST_XP.accountingCode()).isEqualTo("BOOST_XP");
        assertThat(AllowedItemEffect.BOOST_COINS.accountingCode()).isEqualTo("BOOST_COINS");
        assertThat(AllowedItemEffect.XP_MULTIPLIER.accountingCode()).isEqualTo("XP_MULTIPLIER");
        assertThat(AllowedItemEffect.COIN_MULTIPLIER.accountingCode()).isEqualTo("COIN_MULTIPLIER");
    }

    @ParameterizedTest
    @CsvSource({
            "SHIELD, SHIELD",
            "ABSORB_FAILURE, ABSORB_FAILURE",
            "shield, SHIELD",
            "absorb_failure, ABSORB_FAILURE",
            "BOOST_XP, BOOST_XP",
            "XP_MULTIPLIER, XP_MULTIPLIER",
            "boost_xp, BOOST_XP",
            "xp_multiplier, XP_MULTIPLIER",
            "BOOST_COINS, BOOST_COINS",
            "COIN_MULTIPLIER, COIN_MULTIPLIER",
            "boost_coins, BOOST_COINS",
            "coin_multiplier, COIN_MULTIPLIER"
    })
    @DisplayName("Finds enum constant regardless of case or alias variant")
    void findsEnumConstantCaseInsensitively(String input, AllowedItemEffect expected) {
        Optional<AllowedItemEffect> found = AllowedItemEffect.find(input);

        assertThat(found).contains(expected);
    }

    @Test
    @DisplayName("Finds enum constant with surrounding whitespace")
    void findsEnumConstantWithWhitespace() {
        assertThat(AllowedItemEffect.find("  SHIELD  ")).contains(AllowedItemEffect.SHIELD);
        assertThat(AllowedItemEffect.find("\tBOOST_XP\n")).contains(AllowedItemEffect.BOOST_XP);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   ", "\t", "\n", "NON_EXISTENT_EFFECT", "POTION"})
    @DisplayName("Returns empty optional for invalid, unknown, or blank names")
    void returnsEmptyForInvalidOrUnknownNames(String input) {
        assertThat(AllowedItemEffect.find(input)).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({
            "ABSORB_FAILURE, SHIELD",
            "SHIELD, SHIELD",
            "absorb_failure, SHIELD",
            "shield, SHIELD",
            "XP_MULTIPLIER, BOOST_XP",
            "BOOST_XP, BOOST_XP",
            "xp_multiplier, BOOST_XP",
            "boost_xp, BOOST_XP",
            "COIN_MULTIPLIER, BOOST_COINS",
            "BOOST_COINS, BOOST_COINS",
            "coin_multiplier, BOOST_COINS",
            "boost_coins, BOOST_COINS"
    })
    @DisplayName("Resolves canonical authoring alias for known names and aliases")
    void canonicalAliasOfResolvesStandardNames(String input, String expected) {
        assertThat(AllowedItemEffect.canonicalAliasOf(input)).isEqualTo(expected);
    }

    @Test
    @DisplayName("CanonicalAliasOf returns trimmed original for unknown effects")
    void canonicalAliasOfReturnsTrimmedOriginalWhenUnknown() {
        assertThat(AllowedItemEffect.canonicalAliasOf("CUSTOM_EFFECT")).isEqualTo("CUSTOM_EFFECT");
        assertThat(AllowedItemEffect.canonicalAliasOf("  MY_POTION  ")).isEqualTo("MY_POTION");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    @DisplayName("CanonicalAliasOf preserves null and blank inputs")
    void canonicalAliasOfPreservesNullAndBlank(String input) {
        assertThat(AllowedItemEffect.canonicalAliasOf(input)).isEqualTo(input);
    }
}
