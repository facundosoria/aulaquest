package ar.edu.utn.frc.tup.p4.shared.integration.market.client;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AllowedItemEffect;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Translates authored item-effect names into the codes Accounting stores on
 * the item. Only the shield alias needs it: Mercado publishes it as
 * {@code ABSORB_FAILURE}, while the boost aliases already match.
 */
final class ItemEffectTranslator {

    /** Configured name to Accounting code, keyed by the enum constant name. */
    private static final Map<String, String> ACCOUNTING_CODES = Arrays.stream(AllowedItemEffect.values())
            .collect(Collectors.toUnmodifiableMap(Enum::name, AllowedItemEffect::accountingCode));

    private ItemEffectTranslator() {
    }

    /**
     * Translates configured effect names into Accounting wire codes.
     *
     * @param effects configured effect names in any vocabulary
     * @return the wire codes without duplicates, in first-seen order
     */
    static List<String> toAccountingCodes(List<String> effects) {
        Set<String> codes = new LinkedHashSet<>();
        for (String effect : effects) {
            codes.add(toAccountingCode(effect));
        }
        return List.copyOf(codes);
    }

    /**
     * Translates one effect name into its canonical Accounting wire code,
     * trimming and uppercasing so case variants match the enum constants.
     *
     * @param effect configured or received effect name
     * @return canonical code, or the normalized uppercase code when unknown
     */
    static String toAccountingCode(String effect) {
        if (effect == null || effect.isBlank()) {
            return effect;
        }
        String normalized = effect.trim().toUpperCase(Locale.ROOT);
        return ACCOUNTING_CODES.getOrDefault(normalized, normalized);
    }
}
