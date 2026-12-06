package ar.edu.utn.frc.tup.p4.administration.services.impl;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Keys and fields of the level curve (PAR-09). */
final class LevelCurveKeys {

    /** Field that holds the XP of a level given as an object. */
    static final String LEVEL_XP_FIELD = "xpRequerida";

    /** Most digits a level number may have. */
    private static final int MAX_LEVEL_DIGITS = 6;

    /** Trailing digits of a level key, e.g. the 2 of level_2. */
    private static final Pattern LEVEL_NUMBER = Pattern.compile("^.*?(\\d+)$");

    /** Constants and static helpers only: it must not be instantiated. */
    private LevelCurveKeys() {
    }

    /**
     * Reads the number at the end of a level key without failing.
     *
     * @param levelKey the key as sent
     * @return the level number, or null when there is none or it is too long
     */
    static Integer levelNumberOrNull(Object levelKey) {
        if (!(levelKey instanceof String text)) {
            return null;
        }
        Matcher matcher = LEVEL_NUMBER.matcher(text);
        if (!matcher.matches() || matcher.group(1).length() > MAX_LEVEL_DIGITS) {
            return null;
        }
        return Integer.valueOf(matcher.group(1));
    }
}
