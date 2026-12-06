package ar.edu.utn.frc.tup.p4.models;

import java.text.NumberFormat;
import java.util.Locale;

/**
 * Name of an XP prize of a chest (DEC-031), which has no offer to copy a name
 * from: the amount with a thousands separator and the unit, as the Spanish
 * messages of the chest ({@code 150 XP}, {@code 1.500 XP}). The responses also
 * carry the amount, so the frontend can translate it.
 */
public final class ChestXpPrizeName {

    /** Locale of the Spanish messages of the market. */
    private static final Locale SPANISH = Locale.forLanguageTag("es-AR");

    /**
     * Prevents instantiation of this helper.
     */
    private ChestXpPrizeName() {
    }

    /**
     * Returns the name of an XP prize.
     *
     * @param amount XP of the prize, at least 1
     * @return the amount and the unit
     */
    public static String of(int amount) {
        return NumberFormat.getIntegerInstance(SPANISH).format(amount) + " XP";
    }
}
