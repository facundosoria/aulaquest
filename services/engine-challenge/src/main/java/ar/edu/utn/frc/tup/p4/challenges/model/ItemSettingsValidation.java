package ar.edu.utn.frc.tup.p4.challenges.model;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AllowedItemEffect;
import ar.edu.utn.frc.tup.p4.shared.error.ValidationException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Validations for challenge item settings and allowed effects (G09-HU43).
 * Stateless utility class for write-time validations.
 */
final class ItemSettingsValidation {

    /** Prefix of every settings field in a validation error. */
    private static final String PREFIX = "settings.";
    /** Settings wire property name for allowed item effects. */
    private static final String EFFECTS_FIELD = "allowedItemEffects";
    /** Settings wire property name for items allowed flag depends-on path. */
    private static final String ITEMS_ALLOWED_PATH = "settings.items_allowed";
    /** Maximum number of allowed item effects per challenge. */
    private static final int MAX_EFFECTS = AllowedItemEffect.values().length;

    private ItemSettingsValidation() {
    }

    /**
     * Validates item settings consistency against requested items allowed flag.
     *
     * @param settings normalized challenge settings
     * @param requestedItemsAllowed items allowed flag as requested in body
     */
    static void checkItems(ChallengeSettings settings, Boolean requestedItemsAllowed) {
        if (Boolean.FALSE.equals(requestedItemsAllowed) && !settings.allowedItemEffects().isEmpty()) {
            throw SettingsValidation.requires(
                    EFFECTS_FIELD, settings.allowedItemEffects(), "requires settings.items_allowed",
                    ITEMS_ALLOWED_PATH);
        }
        if (!settings.itemsAllowed() && settings.maxItemsPerAttempt() != null) {
            throw SettingsValidation.requires(
                    "maxItemsPerAttempt", settings.maxItemsPerAttempt(),
                    "requires settings.items_allowed", ITEMS_ALLOWED_PATH);
        }
    }

    /**
     * Validates and parses raw effect names from the settings payload.
     *
     * @param values raw list of effect names
     * @return the verified list of effect names
     */
    static List<String> effects(List<String> values) {
        if (values == null) {
            return List.of();
        }
        if (values.size() > MAX_EFFECTS) {
            throw ValidationException.tooLong(PREFIX + EFFECTS_FIELD + " must list at most " + MAX_EFFECTS
                    + " effects", PREFIX + EFFECTS_FIELD, values, MAX_EFFECTS);
        }
        Set<String> seen = new HashSet<>();
        for (String effect : values) {
            if (effect == null) {
                throw SettingsValidation.required(EFFECTS_FIELD, "must not be null");
            }
            SettingsValidation.parse(AllowedItemEffect.class, EFFECTS_FIELD, effect);
            String canonical = AllowedItemEffect.canonicalAliasOf(effect);
            if (!seen.add(canonical)) {
                String path = PREFIX + EFFECTS_FIELD;
                throw ValidationException.invalidValue(
                        path + " contains duplicate effect " + effect, path, effect);
            }
        }
        return values;
    }
}
