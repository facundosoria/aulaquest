package ar.edu.utn.frc.tup.p4.models;

import java.text.NumberFormat;
import java.util.Locale;

/**
 * Name of a coins prize of a chest (DEC-031), which has no offer to copy a
 * name from: the amount with a thousands separator and the noun, as the
 * Spanish messages of the chest ({@code 1 moneda}, {@code 1.500 monedas}).
 * The responses also carry the amount, so the frontend can translate it.
 */
public final class ChestCoinPrizeName {

    /** Locale of the Spanish messages of the market. */
    private static final Locale SPANISH = Locale.forLanguageTag("es-AR");

    /**
     * Prevents instantiation of this helper.
     */
    private ChestCoinPrizeName() {
    }

    /**
     * Returns the name of a coins prize.
     *
     * @param amount coins of the prize, at least 1
     * @return the amount and the noun, in singular for one coin
     */
    public static String of(int amount) {
        String number = NumberFormat.getIntegerInstance(SPANISH).format(amount);
        return number + (amount == 1 ? " moneda" : " monedas");
    }
}
