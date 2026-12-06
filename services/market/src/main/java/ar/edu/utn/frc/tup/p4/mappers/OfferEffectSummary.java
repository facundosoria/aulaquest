package ar.edu.utn.frc.tup.p4.mappers;

import ar.edu.utn.frc.tup.p4.dtos.storefront.OfferConfigurationDto;
import ar.edu.utn.frc.tup.p4.models.enums.BoostMode;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;

import java.math.BigDecimal;

/** Formats a user-facing summary from the resolved item configuration. */
final class OfferEffectSummary {

    /** Default TTL minutes when an old item has no saved duration. */
    private static final int DEFAULT_TTL_MINUTES = 60;

    private OfferEffectSummary() {
    }

    /**
     * Creates the summary shown with an item configuration.
     *
     * @param itemType item type
     * @param config resolved configuration
     * @return human-readable effect summary
     */
    static String format(ItemType itemType, OfferConfigurationDto config) {
        if (itemType == null) {
            return "";
        }
        return switch (itemType) {
            case SHIELD -> {
                int charges = config.getCharges() != null ? config.getCharges() : 1;
                String scope = applicabilityLabel(config.getApplicableChallenges());
                yield String.format("Absorbe hasta %s (%s)", count(charges, "fallo", "fallos"), scope);
            }
            case BOOST_XP -> String.format("Multiplica XP x%s (%s)", formatMultiplier(config.getMultiplier()),
                    boostSummary(config));
            case BOOST_COINS -> String.format("Multiplica Monedas x%s (%s)",
                    formatMultiplier(config.getMultiplier()), boostSummary(config));
            case LIFE -> {
                int lives = config.getLivesGranted() != null ? config.getLivesGranted() : 1;
                yield String.format("Restaura +%s para desafíos", count(lives, "vida", "vidas"));
            }
            case AI_CREDITS -> {
                int credits = config.getCreditsQuantity() != null ? config.getCreditsQuantity() : 0;
                yield String.format("%s de IA", count(credits, "crédito", "créditos"));
            }
            case ROBOT_SKIN -> "Skin cosmética del robot";
        };
    }

    /**
     * Boost mode, plus the scope only when it is limited (a boost for every
     * challenge keeps its previous text).
     *
     * @param config resolved configuration
     * @return text inside the boost summary's parentheses
     */
    private static String boostSummary(OfferConfigurationDto config) {
        ChallengeApplicability scope = config.getApplicableChallenges();
        if (scope == null || scope == ChallengeApplicability.ALL) {
            return boostModeSummary(config);
        }
        return boostModeSummary(config) + " · " + applicabilityLabel(scope);
    }

    private static String boostModeSummary(OfferConfigurationDto config) {
        if (config.getBoostMode() == BoostMode.TTL) {
            int duration = config.getDurationMinutes() != null ? config.getDurationMinutes() : DEFAULT_TTL_MINUTES;
            return String.format("Duración: %d min", duration);
        }
        if (config.getBoostMode() == BoostMode.PER_EXAM) {
            int attempts = config.getAttempts() != null ? config.getAttempts() : 1;
            return String.format("Válido por %s", count(attempts, "intento", "intentos"));
        }
        return "Efecto estándar";
    }

    private static String count(int quantity, String singular, String plural) {
        return quantity + " " + (quantity == 1 ? singular : plural);
    }

    private static String formatMultiplier(BigDecimal multiplier) {
        if (multiplier == null) {
            return "1";
        }
        return multiplier.stripTrailingZeros().toPlainString().replace('.', ',');
    }

    private static String applicabilityLabel(ChallengeApplicability applicability) {
        if (applicability == null) {
            return "Todos los desafíos";
        }
        return switch (applicability) {
            case ALL -> "Todos los desafíos";
            case THEORETICAL_ONLY -> "Solo quizzes teóricos";
            case PRACTICAL_ONLY -> "Solo ejercicios prácticos";
        };
    }
}
