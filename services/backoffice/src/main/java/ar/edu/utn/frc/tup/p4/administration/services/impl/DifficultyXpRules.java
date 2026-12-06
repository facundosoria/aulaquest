package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.exceptions.InvalidParameterValueException;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeErrorCode;
import ar.edu.utn.frc.tup.p4.common.exceptions.BusinessRuleViolationException;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Rules of the difficulty XP parameters (PAR-01, PAR-02): a map of
 * difficulty name to the XP it grants. The base difficulties are required
 * and their XP must grow; any other difficulty only needs its own XP.
 */
final class DifficultyXpRules {

    /** Highest number of difficulties of a PAR-01 or PAR-02 value. */
    static final int MAX_DIFFICULTIES = 10;

    /** Highest XP a single difficulty may grant. */
    static final long MAX_DIFFICULTY_XP = 10_000L;

    /** Name: a letter, then letters, digits or underscores (32 max). */
    private static final Pattern DIFFICULTY_NAME = Pattern.compile("[A-Za-z][A-Za-z0-9_]{0,31}");

    /** Parameter map key for parameter key. */
    private static final String KEY_PARAM = "key";

    /** Constants and static rules only: it must not be instantiated. */
    private DifficultyXpRules() {
    }

    /**
     * Requires valid names, whole and different XP within the limits, the
     * base difficulties of the parameter and their XP in growing order.
     *
     * @param key parameter key
     * @param value new value
     */
    static void validate(String key, Object value) {
        Map<?, ?> map = XpValueRules.requireNonEmptyMap(key, value);
        if (map.size() > MAX_DIFFICULTIES) {
            throw new BusinessRuleViolationException(
                    BackofficeErrorCode.BACKOFFICE_PARAMETER_DIFFICULTIES_INVALID,
                    Map.of(KEY_PARAM, key, "max", MAX_DIFFICULTIES),
                    "Value structure for " + key + " allows at most " + MAX_DIFFICULTIES + " difficulties");
        }
        Set<Long> seenXp = new HashSet<>();
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (!(entry.getKey() instanceof String name) || !DIFFICULTY_NAME.matcher(name).matches()) {
                throw new InvalidParameterValueException("Difficulty name " + entry.getKey() + " for " + key
                        + " must start with a letter and use only letters, digits or underscores (32 max)");
            }
            long xp = XpValueRules.requireWholeXp(key, entry.getValue(), MAX_DIFFICULTY_XP);
            if (!seenXp.add(xp)) {
                throw new BusinessRuleViolationException(
                        BackofficeErrorCode.BACKOFFICE_PARAMETER_XP_NOT_INCREASING,
                        Map.of(KEY_PARAM, key),
                        "XP values for " + key + " must be different for each difficulty");
            }
        }
        requireBaseDifficulties(key, map);
        requireGrowingBaseXp(key, map);
    }

    /**
     * Requires the base difficulties of the parameter to be present.
     *
     * @param key parameter key
     * @param map the difficulties as sent
     */
    private static void requireBaseDifficulties(String key, Map<?, ?> map) {
        List<String> base = baseDifficulties(key);
        if (!map.keySet().containsAll(base)) {
            throw new BusinessRuleViolationException(
                    BackofficeErrorCode.BACKOFFICE_PARAMETER_DIFFICULTIES_INVALID,
                    Map.of(KEY_PARAM, key, "required", base),
                    "Value structure for " + key
                    + " must keep the difficulties " + String.join(", ", base));
        }
    }

    /**
     * Requires each base difficulty to grant more XP than the one before.
     *
     * @param key parameter key
     * @param map the difficulties, already checked to be numeric
     */
    private static void requireGrowingBaseXp(String key, Map<?, ?> map) {
        List<String> base = baseDifficulties(key);
        for (int i = 1; i < base.size(); i++) {
            long previous = ((Number) map.get(base.get(i - 1))).longValue();
            long current = ((Number) map.get(base.get(i))).longValue();
            if (current <= previous) {
                throw new BusinessRuleViolationException(
                        BackofficeErrorCode.BACKOFFICE_PARAMETER_XP_NOT_INCREASING,
                        Map.of(KEY_PARAM, key),
                        "XP values for " + key
                        + " must increase from " + String.join(" to ", base));
            }
        }
    }

    /**
     * Gives the base difficulties of a parameter, from the easiest.
     *
     * @param key parameter key
     * @return easy, medium, hard for PAR-01; low, medium, high for PAR-02
     */
    private static List<String> baseDifficulties(String key) {
        return "PAR-02".equals(key) ? List.of("low", "medium", "high") : List.of("easy", "medium", "hard");
    }
}
