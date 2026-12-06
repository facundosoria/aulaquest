package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.exceptions.InvalidParameterValueException;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeErrorCode;
import ar.edu.utn.frc.tup.p4.common.exceptions.BusinessRuleViolationException;

import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Rules of the level curve (PAR-09): between 1 and 10 levels, with XP that
 * increases with each level. The PRD defines the curve of the 10 predefined
 * levels (Tabla 4) and only caps a course at 10 levels (RF-NIV-04), so fewer
 * levels are allowed. The curve cannot be empty. Roadmap (T10) reads the
 * curve only if the first level starts at 0 XP and the levels are numbered
 * 1, 2, 3... without gaps, so both are required here too.
 */
final class LevelCurveRules {

    /** Highest number of levels in the level curve (RF-NIV-04). */
    static final int MAX_LEVELS = 10;

    /** Highest XP a level may require. */
    static final long MAX_LEVEL_XP = 1_000_000L;

    /** XP the first level must require, as Roadmap reads the curve. */
    static final long FIRST_LEVEL_XP = 0L;

    /** Parameter map key for parameter key. */
    private static final String KEY_PARAM = "key";

    /** Constants and static rules only: it must not be instantiated. */
    private LevelCurveRules() {
    }

    /**
     * Requires a list or map of 1 to 10 levels whose XP increases
     * strictly from one level to the next.
     *
     * @param key parameter key
     * @param value new value
     */
    static void validate(String key, Object value) {
        List<Long> xpInOrder;
        if (value instanceof List<?> list) {
            requireNotEmpty(key, list.isEmpty());
            xpInOrder = xpInListOrder(key, list);
        } else if (value instanceof Map<?, ?> map) {
            requireNotEmpty(key, map.isEmpty());
            xpInOrder = xpInNumberOrder(key, map);
        } else {
            throw new InvalidParameterValueException(
                    ValueRulesSupport.LEVEL_CURVE + key + ") format must be an array or map of levels");
        }
        if (xpInOrder.size() > MAX_LEVELS) {
            throw new BusinessRuleViolationException(
                    BackofficeErrorCode.BACKOFFICE_PARAMETER_LEVEL_CURVE_INVALID,
                    Map.of(KEY_PARAM, key, "max", MAX_LEVELS),
                    ValueRulesSupport.LEVEL_CURVE + key + ") allows at most " + MAX_LEVELS + " levels");
        }
        requireStrictlyIncreasing(key, xpInOrder);
        requireFirstLevelAtZero(key, xpInOrder);
    }

    /**
     * Reads the XP of each level of a list, in the list order.
     *
     * @param key parameter key
     * @param list the levels as sent
     * @return the XP of each level, in order
     */
    private static List<Long> xpInListOrder(String key, List<?> list) {
        List<Long> xp = new ArrayList<>();
        for (Object level : list) {
            Object raw = level instanceof Map<?, ?> levelObject
                    ? levelObject.get(LevelCurveKeys.LEVEL_XP_FIELD) : level;
            if (raw == null) {
                throw new InvalidParameterValueException(ValueRulesSupport.LEVEL_CURVE + key
                        + ") each level must be a number or an object with "
                        + LevelCurveKeys.LEVEL_XP_FIELD);
            }
            xp.add(XpValueRules.requireWholeXp(key, raw, MAX_LEVEL_XP));
        }
        return xp;
    }

    /**
     * Reads the XP of each level of a map, sorted by level number.
     *
     * @param key parameter key
     * @param map the levels as sent, keys like level_1 or level2
     * @return the XP of each level, sorted by level number
     */
    private static List<Long> xpInNumberOrder(String key, Map<?, ?> map) {
        List<Map.Entry<Integer, Object>> levels = new ArrayList<>();
        Set<Integer> seenNumbers = new HashSet<>();
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            int number = levelNumber(key, entry.getKey());
            if (!seenNumbers.add(number)) {
                throw new BusinessRuleViolationException(
                        BackofficeErrorCode.BACKOFFICE_PARAMETER_LEVEL_CURVE_INVALID,
                        Map.of(KEY_PARAM, key),
                        ValueRulesSupport.LEVEL_CURVE + key + ") has two levels with the same number");
            }
            levels.add(new AbstractMap.SimpleEntry<>(number, entry.getValue()));
        }
        levels.sort(Comparator.comparingInt(Map.Entry::getKey));
        requireConsecutiveNumbers(key, levels);
        List<Long> xp = new ArrayList<>();
        for (Map.Entry<Integer, Object> level : levels) {
            xp.add(XpValueRules.requireWholeXp(key, level.getValue(), MAX_LEVEL_XP));
        }
        return xp;
    }

    /**
     * Reads the number at the end of a level key.
     *
     * @param key parameter key
     * @param levelKey the key as sent
     * @return the level number
     */
    private static int levelNumber(String key, Object levelKey) {
        Integer number = LevelCurveKeys.levelNumberOrNull(levelKey);
        if (number == null) {
            throw new InvalidParameterValueException(ValueRulesSupport.LEVEL_CURVE + key
                    + ") level key " + levelKey + " must end with the level number, e.g. level_1");
        }
        return number;
    }

    /**
     * Requires the XP of each level to be greater than the one before.
     *
     * @param key parameter key
     * @param xpInOrder the XP of each level, in order
     */
    private static void requireStrictlyIncreasing(String key, List<Long> xpInOrder) {
        for (int i = 1; i < xpInOrder.size(); i++) {
            if (xpInOrder.get(i) <= xpInOrder.get(i - 1)) {
                throw new BusinessRuleViolationException(
                        BackofficeErrorCode.BACKOFFICE_PARAMETER_LEVEL_CURVE_INVALID,
                        Map.of(KEY_PARAM, key),
                        ValueRulesSupport.LEVEL_CURVE + key
                        + ") XP must increase strictly from one level to the next");
            }
        }
    }

    /**
     * Requires the first level to start at 0 XP, as Roadmap reads the curve.
     *
     * @param key parameter key
     * @param xpInOrder the XP of each level, in order
     */
    private static void requireFirstLevelAtZero(String key, List<Long> xpInOrder) {
        if (xpInOrder.get(0) != FIRST_LEVEL_XP) {
            throw new BusinessRuleViolationException(
                    BackofficeErrorCode.BACKOFFICE_PARAMETER_LEVEL_CURVE_INVALID,
                    Map.of(KEY_PARAM, key),
                    ValueRulesSupport.LEVEL_CURVE + key + ") first level must start at 0 XP");
        }
    }

    /**
     * Requires the level numbers of a map to be 1, 2, 3... without gaps.
     *
     * @param key parameter key
     * @param levels the levels sorted by number
     */
    private static void requireConsecutiveNumbers(String key, List<Map.Entry<Integer, Object>> levels) {
        for (int i = 0; i < levels.size(); i++) {
            if (levels.get(i).getKey() != i + 1) {
                throw new BusinessRuleViolationException(
                        BackofficeErrorCode.BACKOFFICE_PARAMETER_LEVEL_CURVE_INVALID,
                        Map.of(KEY_PARAM, key),
                        ValueRulesSupport.LEVEL_CURVE + key + ") levels must be numbered 1, 2, 3... without gaps");
            }
        }
    }

    /**
     * Requires a level curve that is not empty.
     *
     * @param key parameter key
     * @param empty whether the list or map has no levels
     */
    private static void requireNotEmpty(String key, boolean empty) {
        if (empty) {
            throw new InvalidParameterValueException(ValueRulesSupport.LEVEL_CURVE + key + ") cannot be empty");
        }
    }
}
