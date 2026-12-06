package ar.edu.utn.frc.tup.p4.shared.integration.market.client;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Tests translation of item effect names and aliases into Accounting wire codes. */
class ItemEffectTranslatorTest {

    @Test
    @DisplayName("Translates shield alias to ABSORB_FAILURE while keeping unknown codes")
    void translatesTheShieldAliasOnlyAndKeepsUnknownCodes() {
        assertThat(ItemEffectTranslator.toAccountingCodes(List.of("SHIELD", "ABSORB_FAILURE", "PROTECT_LIFE")))
                .containsExactly("ABSORB_FAILURE", "PROTECT_LIFE");
        assertThat(ItemEffectTranslator.toAccountingCodes(List.of("PROTECT_LIFE", "SHIELD", "PROTECT_LIFE")))
                .containsExactly("PROTECT_LIFE", "ABSORB_FAILURE");
        assertThat(ItemEffectTranslator.toAccountingCodes(List.of())).isEmpty();
    }

    @Test
    @DisplayName("Keeps boost aliases unchanged because Mercado publishes them as-is")
    void keepsTheBoostAliasesUnchangedBecauseMercadoPublishesThemAsIs() {
        assertThat(ItemEffectTranslator.toAccountingCodes(List.of("BOOST_XP", "BOOST_COINS")))
                .containsExactly("BOOST_XP", "BOOST_COINS");
        assertThat(ItemEffectTranslator.toAccountingCodes(
                List.of("BOOST_XP", "XP_MULTIPLIER", "BOOST_COINS", "COIN_MULTIPLIER")))
                .containsExactly("BOOST_XP", "XP_MULTIPLIER", "BOOST_COINS", "COIN_MULTIPLIER");
    }

    @Test
    @DisplayName("Translates single effect code to its canonical Accounting equivalent")
    void translatesSingleEffectCode() {
        assertThat(ItemEffectTranslator.toAccountingCode("SHIELD")).isEqualTo("ABSORB_FAILURE");
        assertThat(ItemEffectTranslator.toAccountingCode("ABSORB_FAILURE")).isEqualTo("ABSORB_FAILURE");
        assertThat(ItemEffectTranslator.toAccountingCode("BOOST_XP")).isEqualTo("BOOST_XP");
        assertThat(ItemEffectTranslator.toAccountingCode("BOOST_COINS")).isEqualTo("BOOST_COINS");
        assertThat(ItemEffectTranslator.toAccountingCode("XP_MULTIPLIER")).isEqualTo("XP_MULTIPLIER");
        assertThat(ItemEffectTranslator.toAccountingCode("COIN_MULTIPLIER")).isEqualTo("COIN_MULTIPLIER");
        assertThat(ItemEffectTranslator.toAccountingCode("UNKNOWN")).isEqualTo("UNKNOWN");
        assertThat(ItemEffectTranslator.toAccountingCode("unknown_effect")).isEqualTo("UNKNOWN_EFFECT");
        assertThat(ItemEffectTranslator.toAccountingCode("  unknown_effect  ")).isEqualTo("UNKNOWN_EFFECT");
    }

    @Test
    @DisplayName("Translates lowercase and whitespace variants to canonical uppercase codes")
    void translatesLowerCaseAndWhitespaceVariants() {
        assertThat(ItemEffectTranslator.toAccountingCode("  shield  ")).isEqualTo("ABSORB_FAILURE");
        assertThat(ItemEffectTranslator.toAccountingCode("shield")).isEqualTo("ABSORB_FAILURE");
        assertThat(ItemEffectTranslator.toAccountingCode("absorb_failure")).isEqualTo("ABSORB_FAILURE");
        assertThat(ItemEffectTranslator.toAccountingCode("  boost_xp  ")).isEqualTo("BOOST_XP");
        assertThat(ItemEffectTranslator.toAccountingCode("boost_coins")).isEqualTo("BOOST_COINS");
        assertThat(ItemEffectTranslator.toAccountingCode("xp_multiplier")).isEqualTo("XP_MULTIPLIER");
        assertThat(ItemEffectTranslator.toAccountingCode("coin_multiplier")).isEqualTo("COIN_MULTIPLIER");
    }

    @Test
    @DisplayName("Preserves null, empty and blank values without throwing exceptions")
    void preservesNullAndBlankValues() {
        assertThat(ItemEffectTranslator.toAccountingCode(null)).isNull();
        assertThat(ItemEffectTranslator.toAccountingCode("")).isEmpty();
        assertThat(ItemEffectTranslator.toAccountingCode("   ")).isEqualTo("   ");
    }

    @Test
    @DisplayName("Translates lists with mixed casing, duplicates and whitespace cleanly")
    void translatesListWithMixedCasingAndDuplicates() {
        List<String> raw = List.of("  shield  ", "ABSORB_FAILURE", "boost_xp", "  BOOST_XP  ", "custom_code");
        List<String> translated = ItemEffectTranslator.toAccountingCodes(raw);
        assertThat(translated).containsExactly("ABSORB_FAILURE", "BOOST_XP", "CUSTOM_CODE");
    }
}
